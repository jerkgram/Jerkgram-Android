package org.telegram.ui.jerkgram.winter;

import android.graphics.Bitmap;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.RLottieNative;

import java.io.IOException;
import java.util.Locale;

// JG: At most one frame in flight. All native operations, including retirement,
// run on the same queue. Only the UI thread swaps the front and back buffers.
final class WinterPlayer {
    static final int ENTRY = 0, IDLE = 1, AMBIENT = 2, TAP = 5, HIDE = 8, RESTORE = 9;

    static final class Layout {
        final float anchorX, anchorY, side;
        final RectF hit, motion;
        final String[] names = new String[10];
        final int[] frames = new int[10], fps = new int[10];
        final Bitmap poster;

        Layout(WinterPolicy.Art art, int size) throws JSONException, IOException {
            if (catalog == null) catalog = new JSONObject(WinterAssets.read("catalog.json"));
            String key = art.name().toLowerCase(Locale.ROOT);
            JSONObject geometry = catalog.getJSONObject("geometry").getJSONObject(key);
            JSONArray anchor = geometry.getJSONArray("anchor");
            anchorX = (float) anchor.getDouble(0);
            anchorY = (float) anchor.getDouble(1);
            side = (float) geometry.getDouble("sideAt120");
            hit = rect(geometry.getJSONArray("hitAt120"));
            motion = rect(geometry.getJSONArray("motion"));
            JSONArray clips = geometry.getJSONArray("clipsInSourceOrder");
            for (int i = 0; i < names.length; i++) {
                names[i] = clips.getString(i);
                JSONObject clip = catalog.getJSONObject("clips").getJSONObject(names[i]);
                frames[i] = clip.getInt("out") - clip.getInt("in");
                fps[i] = clip.getInt("fps");
                if (frames[i] <= 0 || fps[i] <= 0 || !key.equals(clip.getString("art"))) {
                    throw new IOException("Invalid winter clip " + names[i]);
                }
            }
            poster = WinterAssets.bitmap(names[ENTRY].replace("-Entry.tgs", "-Poster.png"), size);
        }

        private static RectF rect(JSONArray values) throws JSONException {
            float x = (float) values.getDouble(0), y = (float) values.getDouble(1);
            return new RectF(x, y, x + (float) values.getDouble(2), y + (float) values.getDouble(3));
        }
    }

    private static JSONObject catalog;
    private final WinterDecoration owner;
    private final int size;
    private volatile boolean closed;
    private boolean pending;
    private Bitmap spare;
    private RLottieNative decoder;
    private int loaded = -1;
    Layout layout;

    WinterPlayer(WinterDecoration owner, int size) {
        this.owner = owner;
        this.size = size;
    }

    void open(WinterPolicy.Art art) {
        Utilities.themeQueue.postRunnable(() -> {
            if (closed) return;
            try {
                Layout metadata = new Layout(art, size);
                AndroidUtilities.runOnUIThread(() -> {
                    if (closed) return;
                    layout = metadata;
                    owner.ready();
                });
            } catch (Exception | OutOfMemoryError error) {
                FileLog.e(error);
            }
        });
    }

    void request(int sequence, int clip, int frame) {
        if (closed || pending) return;
        pending = true;
        Bitmap target = spare;
        spare = null;
        Utilities.themeQueue.postRunnable(() -> {
            if (closed) return;
            Bitmap result = null;
            try {
                if (loaded != clip) {
                    unload();
                    decoder = RLottieNative.createFromRawJson(WinterAssets.read(layout.names[clip]));
                    if (decoder == null || decoder.getFrameCount() < layout.frames[clip]) {
                        throw new IOException("Cannot decode " + layout.names[clip]);
                    }
                    loaded = clip;
                }
                Bitmap buffer = target != null ? target : Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                if (decoder.getFrame(frame, buffer, true) < 0) throw new IOException("Winter frame " + frame);
                result = buffer;
                if (layout.frames[clip] == 1) unload();
            } catch (Exception | LinkageError | OutOfMemoryError error) {
                unload();
                FileLog.e(error);
            }
            Bitmap rendered = result;
            AndroidUtilities.runOnUIThread(() -> {
                if (closed) return;
                pending = false;
                spare = owner.deliver(sequence, clip, frame, rendered);
            });
        });
    }

    void idle() {
        Utilities.themeQueue.postRunnable(this::unload);
    }

    void close() {
        closed = true;
        spare = null;
        idle();
    }

    private void unload() {
        if (decoder != null) decoder.recycle();
        decoder = null;
        loaded = -1;
    }
}
