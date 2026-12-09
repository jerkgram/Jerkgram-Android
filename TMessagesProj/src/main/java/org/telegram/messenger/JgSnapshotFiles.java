package org.telegram.messenger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

// JG: same-size SQLite files can contain new transactions. Always copy and publish atomically.
public final class JgSnapshotFiles {
    public static void copy(File source, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Snapshot destination directory unavailable");
        }
        File temp = new File(destination.getAbsolutePath() + ".part");
        long expected = source.length();
        long copied = 0;
        try {
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    copied += count;
                }
                out.getFD().sync();
            }
            if (copied != expected || source.length() != expected) {
                throw new IOException("Snapshot source changed while copying");
            }
            // Android/Linux rename replaces an existing file without first deleting the good copy.
            if (!temp.renameTo(destination)) {
                throw new IOException("Snapshot publication failed");
            }
        } finally {
            temp.delete();
        }
    }

    private JgSnapshotFiles() {
    }
}
