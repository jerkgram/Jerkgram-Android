package org.telegram.messenger;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.util.ArrayList;
import java.util.UUID;

// JG: bounded, event-driven authorised download -> verified private original, shared by actions.
public final class JgProtectedResources implements NotificationCenter.NotificationCenterDelegate {
    public interface Callback { void run(File file, int error); }
    static final DispatchQueue QUEUE = new DispatchQueue("jg-protected-files");
    private static final JgProtectedResources[] instances = new JgProtectedResources[UserConfig.MAX_ACCOUNT_COUNT];
    private final int account;
    private final ArrayList<Job> jobs = new ArrayList<>(); // UI only, <=32 including staging
    private boolean observing;
    private static final class Job {
        MessageObject object; Object parent; TLObject resource; TLRPC.PhotoSize photo;
        String name, setting; long bytes, user; Callback callback; Runnable timeout;
        boolean copying, finished;
    }
    private JgProtectedResources(int a) { account = a; }
    private static JgProtectedResources get(int a) {
        if (instances[a] == null) instances[a] = new JgProtectedResources(a);
        return instances[a];
    }
    public static void acquire(MessageObject object, String setting, Callback callback) {
        if (object == null || object.messageOwner == null) { callback.run(null, R.string.JgProtectedUnavailable); return; }
        get(object.currentAccount).start(object, object, setting, callback);
    }
    // JG: preserve the story parent so FileRefController refreshes via stories.getStoriesByID.
    public static void acquireStory(MessageObject object, org.telegram.tgnet.tl.TL_stories.StoryItem story, Callback callback) {
        if (object == null || story == null || story.dialogId == 0) {
            callback.run(null, R.string.JgProtectedUnavailable); return;
        }
        get(object.currentAccount).start(object, story, JgStoryArchive.ACCESS, callback);
    }
    // JG: cancel only this archive consumer; shared Telegram downloads may have other users.
    public static void cancelStory(int account, long peer, int id) {
        JgProtectedResources owner=instances[account]; if(owner==null)return;
        for(Job job:new ArrayList<>(owner.jobs)) {
            if(JgStoryArchive.ACCESS.equals(job.setting)&&job.object.getDialogId()==peer&&job.object.getId()==id)
                owner.finish(job,null,R.string.JgProtectedUnavailable);
        }
    }
    static TLRPC.PhotoSize largest(TLRPC.Message message) {
        TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (media == null || media.photo == null) return null;
        TLRPC.PhotoSize best = null;
        for (TLRPC.PhotoSize size : media.photo.sizes) {
            if (size == null || size.location == null || size instanceof TLRPC.TL_photoStrippedSize
                    || size instanceof TLRPC.TL_photoPathSize || size instanceof TLRPC.TL_photoSizeEmpty) continue;
            if (best == null || (long) size.w * size.h > (long) best.w * best.h) best = size;
        }
        return best;
    }
    static long expected(TLRPC.Message message) {
        TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (media == null) return 0;
        if (media.document != null) return media.document.size;
        TLRPC.PhotoSize size = largest(message);
        if (size instanceof TLRPC.TL_photoSizeProgressive) {
            long n = 0; for (int v : ((TLRPC.TL_photoSizeProgressive) size).sizes) n = Math.max(n, v); return n;
        }
        return size == null ? 0 : Math.max(0, size.size);
    }
    // Background only. Never consult the globally selected account's file-path DB.
    static File complete(int account, TLRPC.Message message) {
        TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (media == null) return null;
        TLObject object = media.document != null ? media.document : largest(message);
        if (object == null) return null;
        long bytes = expected(message);
        ArrayList<File> paths = new ArrayList<>();
        File mapped = JgGhostPaths.mapped(account, object); if (mapped != null) paths.add(mapped);
        String name = FileLoader.getAttachFileName(object);
        for (int dir : new int[]{FileLoader.MEDIA_DIR_CACHE, FileLoader.MEDIA_DIR_IMAGE,
                FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT}) {
            paths.add(new File(FileLoader.getDirectory(dir), name));
        }
        if (message.attachPath != null && !message.attachPath.isEmpty()) paths.add(new File(message.attachPath));
        for (File file : paths) {
            if (file.getName().endsWith(".part") || file.getName().endsWith(".temp")) continue;
            File encrypted = new File(file.getPath() + ".enc");
            for (File f : new File[]{file, encrypted}) {
                long length = f.length();
                if (f.isFile() && length > 0 && (bytes <= 0 || length == bytes)) return f;
            }
        }
        return null;
    }
    private void start(MessageObject object, Object parent, String setting, Callback callback) {
        if (jobs.size() >= 32 || !JgProtectedContent.canAcquire(object, setting)) {
            callback.run(null, R.string.JgProtectedUnavailable); return;
        }
        TLRPC.MessageMedia media = MessageObject.getMedia(object.messageOwner);
        if (media == null) { callback.run(null, R.string.JgProtectedUnavailable); return; }
        Job j = new Job(); j.object = object; j.parent = parent; j.setting = setting; j.callback = callback;
        j.user = UserConfig.getInstance(account).getClientUserId(); j.bytes = expected(object.messageOwner);
        j.photo = largest(object.messageOwner);
        j.resource = media.document != null ? media.document : j.photo;
        if (j.resource == null || j.user == 0) { callback.run(null, R.string.JgProtectedUnavailable); return; }
        j.name = FileLoader.getAttachFileName(j.resource); jobs.add(j);
        JgLog.force("JG protected acquire a" + account + " mid=" + object.getId()
                + " feature=" + setting + " kind=" + (j.resource instanceof TLRPC.Document ? "document" : "photo")
                + " bytes=" + j.bytes);
        j.timeout = () -> finish(j, null, R.string.JgProtectedUnavailable);
        AndroidUtilities.runOnUIThread(j.timeout, 180_000);
        QUEUE.postRunnable(() -> {
            File file = complete(account, object.messageOwner);
            AndroidUtilities.runOnUIThread(() -> {
                if (j.finished) return;
                if (file != null) stage(j, file); else download(j);
            });
        });
    }
    private void download(Job j) {
        if (!current(j)) { finish(j, null, R.string.JgProtectedUnavailable); return; }
        if (!observing) {
            observing = true;
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.fileLoadFailed);
        }
        FileLoader loader = FileLoader.getInstance(account);
        int cache = j.object.shouldEncryptPhotoOrVideo() ? 2 : 0;
        if (j.resource instanceof TLRPC.Document) loader.loadFile((TLRPC.Document) j.resource, j.parent, FileLoader.PRIORITY_HIGH, cache);
        else loader.loadFile(ImageLocation.getForPhoto(j.photo, j.object.messageOwner.media.photo), j.parent,
                "jpg", FileLoader.PRIORITY_HIGH, cache);
    }
    private boolean current(Job j) {
        return !j.finished && j.user == UserConfig.getInstance(account).getClientUserId()
                && JgProtectedContent.canAcquire(j.object, j.setting);
    }
    private void stage(Job j, File original) {
        if (j.copying) return;
        if (!current(j)) { finish(j,null,R.string.JgProtectedUnavailable); return; }
        j.copying = true;
        QUEUE.postRunnable(() -> {
            File target = null;
            try {
                String filename = j.resource instanceof TLRPC.Document
                        ? FileLoader.getDocumentFileName((TLRPC.Document) j.resource) : "photo.jpg";
                filename = JgProtectedFiles.name(filename, j.resource instanceof TLRPC.Document ? "media.bin" : "photo.jpg");
                File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "jg_protected/a" + account
                        + "/u" + j.user + "/staging/" + UUID.randomUUID());
                target = new File(dir, filename);
                JgProtectedFiles.copy(original, target, j.bytes);
            } catch (Exception ignored) { if (target != null) target.delete(); target = null; }
            File result = target;
            AndroidUtilities.runOnUIThread(() -> finish(j, result, R.string.JgProtectedUnavailable));
        });
    }
    private void finish(Job j, File file, int error) {
        if (j.finished) { if (file != null) QUEUE.postRunnable(file::delete); return; }
        boolean valid = current(j); j.finished = true;
        AndroidUtilities.cancelRunOnUIThread(j.timeout); jobs.remove(j);
        if (jobs.isEmpty() && observing) {
            observing = false;
            NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.fileLoadFailed);
        }
        if (!valid && file != null) { File stale = file; QUEUE.postRunnable(stale::delete); file = null; }
        JgLog.force("JG protected result a" + account + " mid=" + j.object.getId()
                + " feature=" + j.setting + " result=" + (file != null ? "OK" : "FAILED")
                + (error == 0 ? "" : " error=" + error));
        j.callback.run(file, file == null ? error : 0);
    }
    @Override public void didReceivedNotification(int id, int account, Object... args) {
        String name = (String) args[0];
        for (Job j : new ArrayList<>(jobs)) {
            if (!j.name.equals(name) || j.copying) continue;
            if (id == NotificationCenter.fileLoadFailed) finish(j, null, R.string.JgProtectedUnavailable);
            else if (args.length > 1 && args[1] instanceof File) stage(j, (File) args[1]);
            else QUEUE.postRunnable(() -> {
                File file = complete(account, j.object.messageOwner);
                AndroidUtilities.runOnUIThread(() -> {
                    if (file == null) finish(j, null, R.string.JgProtectedUnavailable); else stage(j, file);
                });
            });
        }
    }
}
