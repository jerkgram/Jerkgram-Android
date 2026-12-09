import org.telegram.messenger.JgSnapshotFiles;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

// JG: run against the actual pure-Java copier; no Android device/SQLite runtime claim.
public final class JgSnapshotFilesTest {
    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("jg-copy-test-");
        try {
            File source = directory.resolve("source.db").toFile();
            File destination = directory.resolve("nested/backup.db").toFile();
            byte[] first = new byte[100_000];
            Arrays.fill(first, (byte) 1);
            Files.write(source.toPath(), first);
            JgSnapshotFiles.copy(source, destination);
            check(Arrays.equals(first, Files.readAllBytes(destination.toPath())), "complete multi-buffer copy and parent creation");

            byte[] second = new byte[first.length];
            Arrays.fill(second, (byte) 2);
            Files.write(source.toPath(), second);
            JgSnapshotFiles.copy(source, destination);
            check(Arrays.equals(second, Files.readAllBytes(destination.toPath())), "same-size changed database must refresh backup");

            try {
                JgSnapshotFiles.copy(directory.resolve("missing.db").toFile(), destination);
                throw new AssertionError("missing source must fail");
            } catch (IOException expected) {
                check(Arrays.equals(second, Files.readAllBytes(destination.toPath())), "failed copy preserves previous backup");
                check(!new File(destination + ".part").exists(), "failed copy removes temporary file");
            }

            File blocked = directory.resolve("blocked").toFile();
            check(blocked.mkdir(), "create blocked destination");
            File sentinel = new File(blocked, "sentinel");
            Files.write(sentinel.toPath(), new byte[]{9});
            try {
                JgSnapshotFiles.copy(source, blocked);
                throw new AssertionError("directory destination must fail publication");
            } catch (IOException expected) {
                check(sentinel.isFile(), "failed rename must preserve destination");
                check(!new File(blocked + ".part").exists(), "failed publication removes temporary file");
            }
            System.out.println("PASS: complete copy, missing parent, same-size refresh, missing-source preservation, failed-publication preservation, temp cleanup");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }
}
