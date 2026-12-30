package pl.padport.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class SaveManagerTest {
    private static final class Memory implements SaveManager.Store {
        final Map<String, byte[]> files = new HashMap<>();
        @Override public byte[] read(String path) { return files.get(path); }
        @Override public void write(String path, byte[] data) { files.put(path, data); }
        @Override public void delete(String path) { files.remove(path); }
        @Override public Collection<String> list() { return files.keySet(); }
    }

    private static SaveManager.Slot slot(int id, String title) { return new SaveManager.Slot(id, title, "01:02:03", 1700000000L + id); }

    @Test public void deleteRemovesOneSlotAndKeepsTheRest() throws IOException {
        Memory store = new Memory();
        store.write("file1.rpgsave", "one".getBytes(StandardCharsets.UTF_8));
        store.write("file2.rpgsave", "two".getBytes(StandardCharsets.UTF_8));
        store.write("global.rpgsave", "index".getBytes(StandardCharsets.UTF_8));
        List<SaveManager.Slot> remaining = new ArrayList<>(List.of(slot(1, "A")));
        SaveManager.Plan plan = SaveManager.deleteSlot(store, true, slot(2, "B"), remaining);
        assertEquals(2, plan.backup.size());
        assertArrayEquals("two".getBytes(StandardCharsets.UTF_8), plan.backup.get("file2.rpgsave"));
        SaveManager.apply(store, plan);
        assertNull(store.read("file2.rpgsave"));
        assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), store.read("file1.rpgsave"));
        JSONArray index = new JSONArray(new String(store.read("global.rpgsave"), StandardCharsets.UTF_8));
        assertTrue(index.isNull(0));
        assertEquals("A", index.getJSONObject(1).getString("title"));
        assertTrue(index.isNull(2));
    }

    @Test public void replaceTouchesOnlyTheChosenSlot() throws IOException {
        Memory store = new Memory();
        store.write("file1.rpgsave", "one".getBytes(StandardCharsets.UTF_8));
        store.write("file3.rpgsave", "three".getBytes(StandardCharsets.UTF_8));
        SaveManager.Plan plan = SaveManager.replaceSlot(store, true, slot(3, "C"),
            "new".getBytes(StandardCharsets.UTF_8), List.of(slot(1, "A"), slot(3, "C")));
        SaveManager.apply(store, plan);
        assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), store.read("file1.rpgsave"));
        assertArrayEquals("new".getBytes(StandardCharsets.UTF_8), store.read("file3.rpgsave"));
        assertEquals("three", new String(plan.backup.get("file3.rpgsave"), StandardCharsets.UTF_8));
    }

    @Test public void rebuildFromScratchFillsGapsWithNull() {
        JSONArray index = new JSONArray(new String(SaveManager.rebuildIndex(List.of(slot(1, "A"), slot(3, "C")), true),
            StandardCharsets.UTF_8));
        assertEquals(4, index.length());
        assertTrue(index.isNull(0));
        assertTrue(index.isNull(2));
        assertEquals("RPGMV", index.getJSONObject(3).getString("globalId"));
        assertEquals("01:02:03", index.getJSONObject(3).getString("playtime"));
    }

    @Test public void emptySlotListGivesAnEmptyArray() {
        assertEquals("[]", new String(SaveManager.rebuildIndex(List.of(), true), StandardCharsets.UTF_8));
    }

    @Test public void titlesAreEscaped() {
        String json = new String(SaveManager.rebuildIndex(List.of(slot(1, "He said \"hi\"\\n")), true), StandardCharsets.UTF_8);
        assertEquals("He said \"hi\"\\n", new JSONArray(json).getJSONObject(1).getString("title"));
    }

    @Test public void planIsEmptyWhenNothingChanges() {
        SaveManager.Plan plan = new SaveManager.Plan();
        assertTrue(plan.isEmpty());
        assertFalse(plan.writes.containsKey("file1.rpgsave"));
    }
}
