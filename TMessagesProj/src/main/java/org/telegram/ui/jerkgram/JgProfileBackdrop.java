package org.telegram.ui.jerkgram;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.FileLoader;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import me.vkryl.core.reference.ReferenceList;

// JG: one peer-avatar backdrop, never a screenshot of the glass/cards themselves (no feedback loop).
public final class JgProfileBackdrop extends View implements NotificationCenter.NotificationCenterDelegate {
    private final Theme.ResourcesProvider resourcesProvider;
    private final Paint tint = new Paint();
    private final Rect oldBounds = new Rect();
    private Drawable wallpaper;
    private int surface, recordedWidth, recordedHeight;
    private boolean dark, blur;
    // JG: native decoder invalidations identify new video frames. A cached source must
    // be recorded again for those frames, not only when the image first finishes loading.
    private final ImageReceiver avatar = new ImageReceiver(this) {
        @Override public void invalidate() {
            imageDirty = true;
            if (avatar != null && !canAnimate()) JgProfileBackdrop.this.stopAnimation();
            super.invalidate();
        }
    };
    private TLObject peer;
    private String avatarKey, photoKey;
    private boolean fullRequested, playbackAllowed;
    private int observedAccount = -1;
    private int avatarAccount = -1, followAccount = -1;
    private boolean imageDirty = true;
    // JG: only attached surfaces participate in runtime appearance updates.
    private static final ReferenceList<JgProfileBackdrop> attachedBackdrops = new ReferenceList<>();
    private BaseFragment owner;
    private boolean attached, visible = true;
    private final Utilities.Callback<Boolean> powerSaverListener = ignored -> updateAnimation();
    private final ReferenceList<View> glassViews = new ReferenceList<>();
    private final ReferenceList<BlurredBackgroundDrawable> glassDrawables = new ReferenceList<>();
    private final GlassSourceRenderNode node;
    private final GlassSource fallback = new GlassSource() {
        @Override public void draw(Canvas canvas, float left, float top, float right, float bottom) {
            canvas.save();
            canvas.clipRect(left, top, right, bottom);
            drawWallpaper(canvas);
            canvas.restore();
        }
    };

    public JgProfileBackdrop(Context context, Theme.ResourcesProvider provider) {
        super(context);
        resourcesProvider = provider;
        node = Build.VERSION.SDK_INT >= 31 ? new GlassSourceRenderNode(fallback) : null;
        avatar.setAspectFit(false);
        // JG: retain the still cover while the native decoder prepares its first frame.
        avatar.setCrossfadeAlpha((byte) 1);
        avatar.setCrossfadeWithOldImage(true);
        avatar.setCrossfadeDuration(280);
        avatar.setAllowStartAnimation(false);
        avatar.setAllowStartLottieAnimation(false);
        avatar.setAutoRepeat(1);
        avatar.setAutoRepeatCount(0); // Native unlimited video-avatar looping.
        avatar.setUseSharedAnimationQueue(true);
        avatar.setDelegate((receiver, set, thumb, cached) -> {
            imageDirty = true;
            invalidate();
        });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setOwner(BaseFragment fragment) { owner = fragment; }

    public static void refreshAnimationSettings(int account) {
        for (JgProfileBackdrop backdrop : attachedBackdrops) {
            if (backdrop.avatarAccount == account) {
                backdrop.bindAvatar();
                backdrop.updateAnimation();
                backdrop.imageDirty = true; backdrop.invalidate();
            }
        }
    }

    public void setAccount(int account) {
        followAccount = account;
        setPeer(account, UserConfig.getInstance(account).getCurrentUser());
    }

    public void setPeer(int account, TLObject nextPeer) {
        ImageLocation location = ImageLocation.getForUserOrChat(account, nextPeer, ImageLocation.TYPE_BIG);
        String key = location == null ? null : location.getKey(nextPeer, null, false);
        if (avatarAccount != account || !android.text.TextUtils.equals(photoKey, key)) {
            fullRequested = false;
            avatar.setCrossfadeWithOldImage(false);
        }
        peer = nextPeer;
        photoKey = key;
        avatarAccount = account;
        avatar.setCurrentAccount(account);
        if (attached) observeAccount(account);
        bindAvatar();
        updateAnimation();
    }

    // JG: resolve the authorized full Photo, including personal/fallback photos and chats.
    // TYPE_VIDEO_BIG on getForUserOrChat does not support chat videos and gates user
    // previews by Premium, so use the same Photo/VideoSize path as the native viewer.
    private TLRPC.Photo videoPhoto() {
        MessagesController controller = MessagesController.getInstance(avatarAccount);
        if (peer instanceof TLRPC.User) {
            TLRPC.User user = (TLRPC.User) peer;
            if (user.photo == null) return null;
            TLRPC.UserFull full = controller.getUserFull(user.id);
            if (full != null) {
                if (user.photo.personal && isVideoPhoto(full.personal_photo, user.photo.photo_id)) return full.personal_photo;
                if (isVideoPhoto(full.profile_photo, user.photo.photo_id)) return full.profile_photo;
                if (isVideoPhoto(full.fallback_photo, user.photo.photo_id)) return full.fallback_photo;
            }
            TLRPC.Photo gallery = galleryVideo(controller, user.id, user.photo.photo_id);
            if (gallery != null) return gallery;
            if (user.photo.has_video && !fullRequested && owner != null) {
                fullRequested = true;
                controller.loadFullUser(user, owner.getClassGuid(), false);
            }
        } else if (peer instanceof TLRPC.Chat) {
            TLRPC.Chat chat = (TLRPC.Chat) peer;
            if (chat.photo == null) return null;
            TLRPC.ChatFull full = controller.getChatFull(chat.id);
            if (full != null && isVideoPhoto(full.chat_photo, chat.photo.photo_id)) return full.chat_photo;
            TLRPC.Photo gallery = galleryVideo(controller, -chat.id, chat.photo.photo_id);
            if (gallery != null) return gallery;
            if (chat.photo.has_video && !fullRequested && owner != null) {
                fullRequested = true;
                controller.loadFullChat(chat.id, owner.getClassGuid(), false);
            }
        }
        return null;
    }

    private static boolean isVideoPhoto(TLRPC.Photo photo, long id) {
        return photo != null && photo.id == id && FileLoader.getClosestVideoSizeWithSize(photo.video_sizes, 1000) != null;
    }

    // JG: the gallery can have the complete current avatar before UserFull/ChatFull.
    // Inspect its first/current photo only; never scan or load avatar history for a backdrop.
    private static TLRPC.Photo galleryVideo(MessagesController controller, long dialogId, long photoId) {
        MessagesController.DialogPhotos gallery = controller.getDialogPhotos(dialogId);
        if (gallery.photos.isEmpty()) return null;
        TLRPC.Photo photo = gallery.photos.get(0);
        return isVideoPhoto(photo, photoId) ? photo : null;
    }

    private void bindAvatar() {
        if (avatarAccount < 0) return;
        ImageLocation photo = ImageLocation.getForUserOrChat(avatarAccount, peer, ImageLocation.TYPE_BIG);
        ImageLocation video = null;
        TLRPC.Photo fullPhoto = canAnimate() ? videoPhoto() : null;
        if (fullPhoto != null) {
            // JG: use the actual avatar video, as ProfileGalleryView does, rather than its small preview.
            TLRPC.VideoSize size = FileLoader.getClosestVideoSizeWithSize(fullPhoto.video_sizes, 1000);
            if (size != null) video = ImageLocation.getForPhoto(size, fullPhoto);
        }
        String key = avatarAccount + ":" + photoKey + ":" + (video == null ? "" : video.getKey(fullPhoto, null, false));
        if (android.text.TextUtils.equals(avatarKey, key)) return;
        avatarKey = key;
        avatar.setAllowStartAnimation(canAnimate());
        // JG: ImageLoader parses underscore-separated filters as numeric dimensions.
        // Keep the native avatar streaming filter; isolate decoder ownership through
        // the receiver's cache-key prefix, never by inventing a decoder filter.
        // Static covers must keep a null prefix (there is no media key to prefix).
        avatar.setUniqKeyPrefix(video == null ? null : "jgbackdrop_" + avatarAccount + "_"
                + (owner != null ? owner.getClassGuid() : 0) + "_");
        avatar.setImage(video, "avatar", photo, "160_160_b", null, null, null, 0, null,
                fullPhoto != null ? fullPhoto : peer, 0);
        avatar.setCrossfadeWithOldImage(true);
        imageDirty = true;
        invalidate();
    }

    private void observeAccount(int account) {
        if (observedAccount == account) return;
        if (observedAccount >= 0) {
            NotificationCenter.getInstance(observedAccount).removeObserver(this, NotificationCenter.userInfoDidLoad);
            NotificationCenter.getInstance(observedAccount).removeObserver(this, NotificationCenter.chatInfoDidLoad);
        }
        observedAccount = account;
        if (account >= 0) {
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.userInfoDidLoad);
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.chatInfoDidLoad);
        }
    }

    public BlurredBackgroundDrawableViewFactory factory(ViewPositionWatcher watcher, ViewGroup root) {
        BlurredBackgroundDrawableViewFactory factory = new BlurredBackgroundDrawableViewFactory(
                watcher, root, node != null ? node : fallback);
        factory.setLiquidGlassEffectAllowed(LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS));
        factory.setLinkedViewsRef(glassViews);
        factory.setLinkedDrawablesRef(glassDrawables);
        return factory;
    }

    private void updateSource() {
        Drawable next = Theme.getCachedWallpaperNonBlocking(); // Cached only: no disk/decode in draw.
        int color = Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider);
        boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        boolean useBlur = SharedConfig.chatBlurEnabled();
        int width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        boolean presentationChanged = wallpaper != next || surface != color || dark != isDark || blur != useBlur
                || recordedWidth != width || recordedHeight != height;
        boolean blurChanged = blur != useBlur || recordedWidth == 0;
        if (!imageDirty && !presentationChanged) return;
        imageDirty = false;
        wallpaper = next; surface = color; dark = isDark; blur = useBlur;
        recordedWidth = width; recordedHeight = height;
        if (node != null) {
            if (blurChanged) {
                // JG: a blurred wallpaper needs neither a full-screen texture nor a full-size lens.
                node.setRecordingDownsample(useBlur ? 4 : 1);
                node.setBlur(useBlur ? AndroidUtilities.dpf2(40) : 0);
            }
            Canvas recording = node.beginRecording(width, height);
            try {
                drawWallpaper(recording);
            } finally {
                node.endRecording();
            }
            if (presentationChanged) node.invalidateDisplayListForDrawables();
        }
        // Video frames replace the shared source only; the material/effects stay cached.
        if (presentationChanged) {
            for (BlurredBackgroundDrawable drawable : glassDrawables) drawable.updateColors();
        }
        for (View view : glassViews) view.invalidate();
    }

    private void drawWallpaper(Canvas canvas) {
        canvas.drawColor(surface);
        if (!JgAppearance.enabled()) return;
        if (wallpaper != null) {
            oldBounds.set(wallpaper.getBounds());
            int iw = wallpaper.getIntrinsicWidth(), ih = wallpaper.getIntrinsicHeight();
            float scale = iw > 0 && ih > 0 ? Math.max(recordedWidth / (float) iw, recordedHeight / (float) ih) : 1;
            int width = iw > 0 ? Math.round(iw * scale) : recordedWidth;
            int height = ih > 0 ? Math.round(ih * scale) : recordedHeight;
            int x = (recordedWidth - width) / 2, y = (recordedHeight - height) / 2;
            wallpaper.setBounds(x, y, x + width, y + height);
            // A theme wash keeps text legible even with a very bright wallpaper in dark mode.
            int layer = canvas.saveLayerAlpha(0, 0, recordedWidth, recordedHeight, 144);
            wallpaper.draw(canvas);
            canvas.restoreToCount(layer);
            wallpaper.setBounds(oldBounds);
        }
        // JG: draw even during loading: ImageReceiver keeps crossfadeImage/cover
        // until animation.hasBitmap(). hasNotThumb() misses that retained cover.
        avatar.setImageCoords(0, 0, recordedWidth, recordedHeight);
        avatar.draw(canvas);
        // JG: a light theme needs a light wash even over a very dark avatar.
        tint.setColor(dark ? surface : android.graphics.Color.WHITE);
        tint.setAlpha(dark ? 88 : 196);
        canvas.drawRect(0, 0, recordedWidth, recordedHeight, tint);
        // JG: account-local decorative wash, never a server Premium badge.
        int localTint = org.telegram.messenger.JgLocalPremium.backdropTint(avatarAccount);
        if (localTint != 0) canvas.drawColor(localTint);
    }

    @Override protected void onDraw(Canvas canvas) {
        updateAnimation();
        updateSource();
        if (node != null) node.draw(canvas, 0, 0, getWidth(), getHeight());
        else fallback.draw(canvas, 0, 0, getWidth(), getHeight());
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        attachedBackdrops.add(this);
        LiteMode.addOnPowerSaverAppliedListener(powerSaverListener);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.jgAppearanceChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper);
        if (followAccount >= 0) setPeer(followAccount, UserConfig.getInstance(followAccount).getCurrentUser());
        observeAccount(avatarAccount);
        avatar.onAttachedToWindow();
        updateAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        attachedBackdrops.remove(this);
        LiteMode.removeOnPowerSaverAppliedListener(powerSaverListener);
        stopAnimation();
        observeAccount(-1);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.jgAppearanceChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
        avatar.onDetachedFromWindow();
        // JG: back-stack fragments can retain the View; release the GPU display list now.
        if (node != null) node.discardDisplayList();
        imageDirty = true;
        super.onDetachedFromWindow();
    }

    // JG: playback is driven exclusively by the native avatar decoder, with no
    // artificial pan/zoom, animator or timer. Invisible/paused surfaces stop decoding.
    private boolean canAnimate() {
        return JgAppearance.enabled() && attached && visible && getWindowVisibility() == VISIBLE && isShown()
                && owner != null && !owner.isPaused() && avatarAccount >= 0
                && JgSettingsStore.account(avatarAccount).getBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND, true)
                // JG: this explicit media preference is independent of UI animation scale
                // and chat video autoplay. A cached full Photo can contain video even when
                // the abbreviated peer.photo.has_video flag is stale.
                && !LiteMode.isPowerSaverApplied();
    }

    private void updateAnimation() {
        boolean allowed = canAnimate();
        if (playbackAllowed == allowed) return;
        playbackAllowed = allowed;
        avatar.setAllowStartAnimation(allowed);
        avatar.setAllowStartLottieAnimation(allowed);
        if (allowed) {
            bindAvatar();
            avatar.startAnimation();
        } else {
            avatar.stopAnimation();
        }
    }

    private void stopAnimation() {
        playbackAllowed = false;
        avatar.setAllowStartAnimation(false);
        avatar.setAllowStartLottieAnimation(false);
        avatar.stopAnimation();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateAnimation();
    }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        updateAnimation();
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.jgAppearanceChanged) updateAnimation();
        if (id == NotificationCenter.userInfoDidLoad) {
            if (account != avatarAccount || !(peer instanceof TLRPC.User) || args.length == 0
                    || !Long.valueOf(((TLRPC.User) peer).id).equals(args[0])) return;
            bindAvatar();
        } else if (id == NotificationCenter.chatInfoDidLoad) {
            if (account != avatarAccount || !(peer instanceof TLRPC.Chat) || args.length == 0
                    || !(args[0] instanceof TLRPC.ChatFull)
                    || ((TLRPC.ChatFull) args[0]).id != ((TLRPC.Chat) peer).id) return;
            bindAvatar();
        }
        imageDirty = true;
        invalidate();
    }
}
