package org.telegram.messenger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import org.telegram.messenger.secretmedia.EncryptedFileInputStream;

// JG: background-only streaming original copy; publish only a verified, synced complete file.
final class JgProtectedFiles {
    static void copy(File source, File target, long expected) throws Exception {
        long length = source.length();
        if (!source.isFile() || length <= 0 || expected > 0 && expected != length)
            throw new IOException("Incomplete resource");
        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("No private storage");
        if (parent.getUsableSpace() < length) throw new IOException("Insufficient private storage");
        File part = new File(target.getPath() + ".part");
        File key = new File(FileLoader.getInternalCacheDir(), source.getName() + ".key");
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            long count = 0;
            try (InputStream in = source.getName().endsWith(".enc")
                    ? new EncryptedFileInputStream(source, key) : new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(part)) {
                int n;
                while ((n = in.read(buffer, 0, buffer.length)) != -1) {
                    if (n == 0) continue;
                    out.write(buffer, 0, n); hash.update(buffer, 0, n); count += n;
                }
                out.getFD().sync();
            }
            if (count != length || source.length() != length || part.length() != length)
                throw new IOException("Resource changed while copying");
            MessageDigest check = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(part)) {
                int n; while ((n = in.read(buffer)) != -1) check.update(buffer, 0, n);
            }
            if (!Arrays.equals(hash.digest(), check.digest()) || !part.renameTo(target))
                throw new IOException("Atomic resource publication failed");
        } finally { part.delete(); }
    }
    static String name(String name, String fallback) {
        if (name == null || name.isEmpty()) return fallback;
        name = new File(name).getName().replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        return name.isEmpty() || name.equals(".") || name.equals("..") ? fallback
                : name.substring(Math.max(0, name.length() - 120));
    }
    private JgProtectedFiles() {}
}
