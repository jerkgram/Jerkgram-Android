package org.telegram.messenger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;

// JG: upload staging must never move the retained deleted original. No codecs or bitmap encoding.
final class JgMediaReplyFiles {
    static void copy(File source, File target) throws Exception {
        File part = new File(target.getPath() + ".part");
        try {
            MessageDigest read = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            long count = 0;
            try (FileInputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(part)) {
                long expected = in.getChannel().size();
                if (expected <= 0) throw new IOException("Empty original");
                int n;
                while ((n = in.read(buffer)) != -1) { out.write(buffer, 0, n); read.update(buffer, 0, n); count += n; }
                out.getFD().sync();
                if (count != expected || in.getChannel().size() != expected || part.length() != expected)
                    throw new IOException("Original changed");
            }
            MessageDigest written = MessageDigest.getInstance("SHA-256");
            try (FileInputStream in = new FileInputStream(part)) {
                int n; while ((n = in.read(buffer)) != -1) written.update(buffer, 0, n);
            }
            if (!Arrays.equals(read.digest(), written.digest()) || !part.renameTo(target))
                throw new IOException("Upload copy verification failed");
        } finally { part.delete(); }
    }

    private JgMediaReplyFiles() {}
}
