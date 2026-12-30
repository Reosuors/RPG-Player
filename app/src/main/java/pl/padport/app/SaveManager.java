package pl.padport.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Slot-level save operations: list what is there, delete one chosen slot, replace one chosen slot,
 * and rebuild the index from the slots that remain. Pure Java with no Android types so the rules can
 * be tested directly; the caller supplies the storage and the slot metadata it has already read.
 *
 * <p>Rules this class exists to keep: every change is backed up first, only the chosen slot is
 * touched, and the index is rebuilt from the slots that survive so a delete can never leave the list
 * pointing at a file that is gone.
 */
final class SaveManager {
    private SaveManager() {}

    /** Byte storage for one game's save folder. Paths are folder-relative names. */
    interface Store {
        byte[] read(String path) throws IOException;
        void write(String path, byte[] data) throws IOException;
        void delete(String path) throws IOException;
        Collection<String> list() throws IOException;
    }

    /** One save slot as the caller has already read it. */
    record Slot(int id, String title, String playtime, long timestamp) {}

    /** The exact writes, deletes and pre-change copies a caller must apply in order. */
    static final class Plan {
        final Map<String, byte[]> backup = new LinkedHashMap<>();
        final Map<String, byte[]> writes = new LinkedHashMap<>();
        final Set<String> deletes = new LinkedHashSet<>();

        boolean isEmpty() { return writes.isEmpty() && deletes.isEmpty(); }
    }

    static String slotName(int id, boolean mv) { return (mv ? "file" : "file") + id + (mv ? ".rpgsave" : ".rmmzsave"); }

    static String indexName(boolean mv) { return mv ? "global.rpgsave" : "global.rmmzsave"; }

    /** Deletes one slot and rewrites the index from {@code remaining}. Nothing else is touched. */
    static Plan deleteSlot(Store store, boolean mv, Slot slot, List<Slot> remaining) throws IOException {
        Plan plan = new Plan();
        copy(store, plan, slotName(slot.id(), mv));
        copy(store, plan, indexName(mv));
        plan.deletes.add(slotName(slot.id(), mv));
        plan.writes.put(indexName(mv), rebuildIndex(remaining, mv));
        return plan;
    }

    /** Replaces one slot's payload, keeping every other slot and the index consistent with it. */
    static Plan replaceSlot(Store store, boolean mv, Slot slot, byte[] payload, List<Slot> after) throws IOException {
        Plan plan = new Plan();
        copy(store, plan, slotName(slot.id(), mv));
        copy(store, plan, indexName(mv));
        plan.writes.put(slotName(slot.id(), mv), payload);
        plan.writes.put(indexName(mv), rebuildIndex(after, mv));
        return plan;
    }

    /** Applies a plan. Backup bytes stay with the caller, which must persist them before calling. */
    static void apply(Store store, Plan plan) throws IOException {
        for (String path : plan.deletes) store.delete(path);
        for (Map.Entry<String, byte[]> entry : plan.writes.entrySet()) store.write(entry.getKey(), entry.getValue());
    }

    /**
     * MV and MZ index: a JSON array whose position is the slot id. Slot 0 is unused, so the array
     * always starts with null and every missing id stays null.
     */
    static byte[] rebuildIndex(List<Slot> slots, boolean mv) {
        if (slots.isEmpty()) return "[]".getBytes(StandardCharsets.UTF_8);
        int max = 0;
        for (Slot slot : slots) max = Math.max(max, slot.id());
        List<Slot> ordered = new ArrayList<>(slots);
        ordered.sort((a, b) -> Integer.compare(a.id(), b.id()));
        StringBuilder json = new StringBuilder("[");
        int next = 0;
        for (int id = 0; id <= max; id++) {
            Slot slot = next < ordered.size() && ordered.get(next).id() == id ? ordered.get(next++) : null;
            if (id > 0) json.append(',');
            if (slot == null) { json.append("null"); continue; }
            json.append("{\"globalId\":\"").append(mv ? "RPGMV" : "RPGMZ").append("\",")
                .append("\"title\":").append(quote(slot.title())).append(',')
                .append("\"playtime\":").append(quote(slot.playtime())).append(',')
                .append("\"timestamp\":").append(Math.max(0L, slot.timestamp())).append(',')
                .append("\"characters\":[],\"faces\":[]}");
        }
        json.append(']');
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void copy(Store store, Plan plan, String path) throws IOException {
        byte[] current = store.read(path);
        if (current != null) plan.backup.put(path, current);
    }

    static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"' -> out.append("\\\"");
                    case '\\' -> out.append("\\\\");
                    case '\n' -> out.append("\\n");
                    case '\r' -> out.append("\\r");
                    case '\t' -> out.append("\\t");
                    default -> {
                        if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                        else out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
