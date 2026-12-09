package org.telegram.messenger;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** JG: bounded model extraction and PCM conversion, shared with host tests. */
public final class JgSpeechFiles {
    public static short[] mono(ByteBuffer pcm, int channels) throws IOException {
        if (channels < 1 || channels > 8 || pcm.remaining() % (channels * 2) != 0) throw new IOException("PCM format");
        pcm.order(ByteOrder.LITTLE_ENDIAN);
        short[] result = new short[pcm.remaining() / (channels * 2)];
        for (int i = 0; i < result.length; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) sum += pcm.getShort();
            result[i] = (short) (sum / channels);
        }
        return result;
    }

    public static void extract(InputStream input, File directory, String root) throws IOException {
        String canonical = directory.getCanonicalPath() + File.separator;
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[32768];
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 2000) throw new IOException("Model entry limit");
                String name = entry.getName();
                if (!name.startsWith(root + "/")) throw new IOException("Model root");
                String relative = name.substring(root.length() + 1);
                if (relative.isEmpty()) continue;
                File out = new File(directory, relative);
                if (!out.getCanonicalPath().startsWith(canonical)) throw new IOException("Model path");
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Model directory");
                } else {
                    File parent = out.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Model directory");
                    try (OutputStream stream = new FileOutputStream(out)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            total += read;
                            if (total > 512L * 1024 * 1024) throw new IOException("Model size limit");
                            stream.write(buffer, 0, read);
                        }
                    }
                }
            }
        }
        if (!new File(directory, "am/final.mdl").isFile() || !new File(directory, "conf/model.conf").isFile())
            throw new IOException("Incomplete model");
    }

    public static void delete(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        if (file.exists() && !file.delete()) throw new IOException("Cannot remove model");
    }
    private JgSpeechFiles() {}
}
