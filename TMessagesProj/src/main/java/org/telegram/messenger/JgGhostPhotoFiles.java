package org.telegram.messenger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

// JG: byte-preserving photo copy. An unlinked source path must not invalidate its open file.
public final class JgGhostPhotoFiles {
    public static void copy(File source, File destination) throws IOException {
        if (source.equals(destination)) return;
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Snapshot destination directory unavailable");
        }
        File temp = new File(destination.getAbsolutePath() + ".part");
        try {
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(temp)) {
                long expected = in.getChannel().size();
                if (expected <= 0) throw new IOException("Snapshot source empty");
                long copied = 0;
                byte[] buffer = new byte[16384];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    copied += count;
                }
                out.getFD().sync();
                // Check the opened inode, not the pathname Telegram can unlink during deletion.
                if (copied != expected || in.getChannel().size() != expected || temp.length() != expected) {
                    throw new IOException("Snapshot source changed while copying");
                }
            }
            if (!temp.renameTo(destination)) throw new IOException("Snapshot publication failed");
        } finally {
            temp.delete();
        }
    }

    private JgGhostPhotoFiles() {}
}
