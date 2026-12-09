package org.telegram.messenger;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.util.UUID;

// JG: background-only export of a validated archive original, never an arbitrary private file.
final class JgProtectedExport {
    static Uri save(ContentResolver resolver, int account, long user, File source, int type, String filename, String mime) throws Exception {
        File canonical=source.getCanonicalFile();
        File root=new File(ApplicationLoader.applicationContext.getFilesDir(),"jg_protected/a"+account+"/u"+user).getCanonicalFile();
        String relative=root.toPath().relativize(canonical.toPath()).toString();
        if(!canonical.toPath().startsWith(root.toPath()) ||
                !(relative.startsWith("staging/")||relative.startsWith("retained/")) ||
                canonical.getName().endsWith(".db") || canonical.getName().endsWith(".part") ||
                !canonical.isFile()||canonical.length()==0 || user!=UserConfig.getInstance(account).getClientUserId())
            throw new IOException("Invalid protected original");
        String name = UUID.randomUUID()+"_"+JgProtectedFiles.name(filename,canonical.getName());
        String directory = type==1 ? Environment.DIRECTORY_MOVIES : type==0 ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS;
        if (Build.VERSION.SDK_INT < 29) {
            File target = new File(new File(Environment.getExternalStoragePublicDirectory(directory), "Jerkgram"), name);
            try {
                JgProtectedFiles.copy(canonical, target, canonical.length());
                AndroidUtilities.addMediaToGallery(target);
                return Uri.fromFile(target);
            } catch (Exception e) { target.delete(); throw e; }
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime==null?"application/octet-stream":mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory + "/Jerkgram");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = type==2 ? MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) : type==1 ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("Cannot create gallery entry");
        boolean published = false;
        try {
            long length = canonical.length(), count = 0;
            try (InputStream in = new FileInputStream(canonical); OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Cannot open gallery output");
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) { out.write(buffer, 0, n); count += n; }
            }
            if (count != length || canonical.length() != length) throw new IOException("Archive changed during export");
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("Cannot publish gallery entry");
            published = true;
            return uri;
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
    }
    private JgProtectedExport() {}
}
