package org.telegram.messenger;

import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** UI actions complete only after the native download pipeline produced a full private original. */
public final class JgProtectedActions {
    public static void saveRetained(JgRetainedMedia.Entry entry) {
        if (entry == null || entry.user != UserConfig.getInstance(entry.account).getClientUserId()
                || !JgProtectedContent.preserveEphemeral(entry.account)) {
            unavailable(); return;
        }
        File file = new File(entry.path);
        if (!file.isFile() || file.length() == 0) { unavailable(); return; }
        MessageObject object = entry.object();
        TLRPC.Document document = object.getDocument();
        int type = object.isVideo() || object.isRoundVideo() ? 1 : object.isPhoto() ? 0 : 2;
        String name = document == null ? file.getName() : FileLoader.getDocumentFileName(document);
        String mime = document == null ? "image/jpeg" : document.mime_type;
        export(entry.account, file, type, name, mime, uri -> {
            if (uri == null) unavailable();
            else Toast.makeText(ApplicationLoader.applicationContext,
                    LocaleController.getString(type == 0 ? R.string.PhotoSavedHint
                            : type == 1 ? R.string.VideoSavedHint : R.string.FileSavedHintLinked),
                    Toast.LENGTH_SHORT).show();
        });
    }

    public static void save(MessageObject object) {
        acquire(object, JgSettingsStore.Keys.PROTECTED_SAVE, file -> {
            TLRPC.Document document = object.getDocument();
            int type = object.isVideo() || object.isRoundVideo() ? 1 : object.isPhoto() ? 0 : 2;
            String name = document == null ? file.getName() : FileLoader.getDocumentFileName(document);
            String mime = document == null ? (type == 0 ? "image/jpeg" : "video/mp4") : document.mime_type;
            export(object.currentAccount, file, type, name, mime, uri -> {
                if (uri == null) {
                    unavailable();
                } else {
                    int stringId = type == 0 ? R.string.PhotoSavedHint
                            : type == 1 ? R.string.VideoSavedHint : R.string.FileSavedHintLinked;
                    Toast.makeText(ApplicationLoader.applicationContext,
                            LocaleController.getString(stringId), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    // JG: protected albums arrive here as a group, so save every original resource.
    public static void save(MessageObject.GroupedMessages group) {
        if (group == null || group.messages == null || group.messages.isEmpty()) { unavailable(); return; }
        for (MessageObject object : group.messages) save(object);
    }

    public static void share(MessageObject object) {
        acquire(object, JgSettingsStore.Keys.PROTECTED_SHARE, file -> {
            try {
                TLRPC.Document document = object.getDocument();
                String mime = document == null ? (object.isPhoto() ? "image/jpeg" : "video/mp4") : document.mime_type;
                Uri uri = FileProvider.getUriForFile(ApplicationLoader.applicationContext,
                        ApplicationLoader.getApplicationId() + ".provider", file);
                Intent intent = new Intent(Intent.ACTION_SEND).setType(mime == null ? "application/octet-stream" : mime)
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ApplicationLoader.applicationContext.startActivity(Intent.createChooser(intent,
                        LocaleController.getString(R.string.ShareFile)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { unavailable(); }
        });
    }

    // JG: keep a protected album together in Android's multi-file share flow.
    public static void share(MessageObject.GroupedMessages group) {
        if (group == null || group.messages == null || group.messages.isEmpty()) { unavailable(); return; }
        if (group.messages.size() == 1) { share(group.messages.get(0)); return; }
        ArrayList<MessageObject> objects = new ArrayList<>(group.messages);
        acquireMany(objects, JgSettingsStore.Keys.PROTECTED_SHARE, files -> {
            try {
                ArrayList<Uri> uris = new ArrayList<>(files.size());
                boolean allPhotos = true;
                for (int i = 0; i < files.size(); i++) {
                    File file = files.get(i);
                    Uri uri = FileProvider.getUriForFile(ApplicationLoader.applicationContext,
                            ApplicationLoader.getApplicationId() + ".provider", file);
                    uris.add(uri);
                    allPhotos &= objects.get(i).isPhoto();
                }
                Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE)
                        .setType(allPhotos ? "image/*" : "*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ApplicationLoader.applicationContext.startActivity(Intent.createChooser(intent,
                        LocaleController.getString(R.string.ShareFile)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { unavailable(); }
        });
    }

    public static boolean saveStory(int account, TL_stories.StoryItem item) {
        if (!JgProtectedContent.story(account, item)) return false;
        TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = item.id;
        message.date = item.date;
        message.dialog_id = item.dialogId;
        message.message = item.caption == null ? "" : item.caption;
        message.entities = item.entities;
        message.media = item.media;
        message.noforwards = item.noforwards;
        MessageObject object = new MessageObject(account, message, false, false);
        JgProtectedResources.acquire(object, JgSettingsStore.Keys.PROTECTED_STORIES, (file, error) -> {
            if (file == null) { unavailable(); return; }
            TLRPC.Document document = object.getDocument();
            boolean video = document != null && MessageObject.isVideoDocument(document);
            String name = document == null ? file.getName() : FileLoader.getDocumentFileName(document);
            String mime = document == null ? "image/jpeg" : document.mime_type;
            export(account, file, video ? 1 : 0,
                    name, mime, uri -> { if (uri == null) unavailable(); });
        });
        return true;
    }

    // JG: private originals need a scoped writer; generic Telegram saveFile rejects them.
    private static void export(int account,File file,int type,String name,String mime,Utilities.Callback<Uri> callback) {
        long user=UserConfig.getInstance(account).getClientUserId();
        JgProtectedResources.QUEUE.postRunnable(()->{
            Uri uri=null;
            try{uri=JgProtectedExport.save(ApplicationLoader.applicationContext.getContentResolver(),account,user,file,type,name,mime);}
            catch(Exception error){FileLog.e(error);}
            final Uri result=uri;
            AndroidUtilities.runOnUIThread(()->{if(user==UserConfig.getInstance(account).getClientUserId())callback.run(result);});
        });
    }
    private interface FileCallback { void run(File file); }
    private interface FilesCallback { void run(ArrayList<File> files); }
    private static void acquire(MessageObject object, String key, FileCallback callback) {
        if (!JgProtectedContent.allow(object, key)) { unavailable(); return; }
        JgProtectedResources.acquire(object, key, (file, error) -> {
            if (file == null) unavailable(); else callback.run(file);
        });
    }

    private static void acquireMany(List<MessageObject> objects, String key, FilesCallback callback) {
        if (objects.isEmpty()) { unavailable(); return; }
        for (MessageObject object : objects) {
            if (!JgProtectedContent.allow(object, key)) { unavailable(); return; }
        }
        final File[] results = new File[objects.size()];
        final int[] remaining = {objects.size()};
        final boolean[] failed = {false};
        for (int i = 0; i < objects.size(); i++) {
            final int index = i;
            MessageObject object = objects.get(i);
            JgProtectedResources.acquire(object, key, (file, error) -> {
                if (failed[0]) return;
                if (file == null) {
                    failed[0] = true;
                    unavailable();
                    return;
                }
                results[index] = file;
                if (--remaining[0] == 0) {
                    ArrayList<File> files = new ArrayList<>(results.length);
                    for (File result : results) files.add(result);
                    callback.run(files);
                }
            });
        }
    }
    private static void unavailable() {
        Toast.makeText(ApplicationLoader.applicationContext,
                LocaleController.getString(R.string.JgProtectedUnavailable), Toast.LENGTH_LONG).show();
    }
    private JgProtectedActions() {}
}
