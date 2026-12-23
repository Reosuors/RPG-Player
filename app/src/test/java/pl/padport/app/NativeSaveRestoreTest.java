package pl.padport.app;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class NativeSaveRestoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static byte[] archive(String... names) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(result)) {
            for (String name : names) {
                out.putNextEntry(new ZipEntry(name));
                out.write(new byte[]{7, 18, 23});
                out.closeEntry();
            }
        }
        return result.toByteArray();
    }
    private int restore(File base, byte[] data, Set<String> originals) throws IOException {
        return NativeSaveRestore.apply(new ByteArrayInputStream(data), base,
                new File(base, "saves"), new File(base, "game"), originals);
    }
    @Test public void legacyZipRestoresExactlyAndIsIdempotent() throws IOException {
        File base = tmp.newFolder();
        byte[] data = archive("saves/Save01.lsd", "game/generated/slot1.rvdata2");
        assertEquals(2, restore(base, data, Set.of()));
        for (String path : List.of("saves/Save01.lsd", "game/generated/slot1.rvdata2")) {
            assertArrayEquals(new byte[]{7, 18, 23}, Files.readAllBytes(new File(base, path).toPath()));
        }
        assertEquals(0, restore(base, data, Set.of()));
    }
    @Test public void lateConflictLeavesEveryDestinationFileAlone() throws IOException {
        File base = tmp.newFolder();
        File existing = new File(base, "game/Save1.rxdata");
        Files.createDirectories(existing.getParentFile().toPath());
        Files.write(existing.toPath(), new byte[]{91});
        byte[] data = archive("saves/Save2.rxdata", "game/Save1.rxdata");
        assertThrows(NativeSaveRestore.Conflict.class, () -> restore(base, data, Set.of()));
        assertArrayEquals(new byte[]{91}, Files.readAllBytes(existing.toPath()));
        assertFalse(new File(base, "saves/Save2.rxdata").exists());
    }
    @Test public void originalGameFileIsNeverATarget() throws IOException {
        File base = tmp.newFolder();
        byte[] data = archive("saves/Save2.rxdata", "game/Game.ini");
        assertThrows(NativeSaveRestore.Conflict.class, () -> restore(base, data, Set.of("Game.ini")));
        assertFalse(new File(base, "saves/Save2.rxdata").exists());
    }
}
