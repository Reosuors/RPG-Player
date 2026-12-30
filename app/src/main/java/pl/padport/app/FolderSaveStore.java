package pl.padport.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The save folder of one MV/MZ game, seen as plain files the save manager can list, back up,
 * delete from and write to. Only documents directly inside a save directory are reachable.
 */
final class FolderSaveStore implements SaveManager.Store {
    private static final int MAX_FILE = 512 * 1024;
    private final ContentResolver store;
    private final Uri tree;
    private final String dirId;
    private final Map<String, String> documents = new LinkedHashMap<>();

    FolderSaveStore(Context context, Uri tree, String dirId) {
        this.store = context.getContentResolver();
        this.tree = tree;
        this.dirId = dirId;
    }

    /** Finds the save directory of the tree, or null when the game has none yet. */
    static String saveDir(Context context, Uri tree, String rootDocumentId, String prefix) throws IOException {
        ContentResolver store = context.getContentResolver();
        String parent = rootDocumentId;
        if (!prefix.isEmpty()) {
            String name = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
            for (String part : name.split("/")) {
                if (part.isEmpty()) continue;
                parent = child(store, tree, parent, part);
                if (parent == null) return null;
            }
        }
        // The game may keep its saves beside the game folder or inside www/. Prefer a folder that
        // really contains slot files, so the save manager lists the saves the game actually loads.
        String first = null;
        for (String name : new String[]{"save", "saves", ".save", ".saves"}) {
            String found = child(store, tree, parent, name);
            if (found == null) continue;
            if (first == null) first = found;
            if (hasSlotFile(store, tree, found)) return found;
        }
        if (prefix.isEmpty()) {
            String www = child(store, tree, parent, "www");
            if (www != null) for (String name : new String[]{"save", "saves", ".save", ".saves"}) {
                String found = child(store, tree, www, name);
                if (found == null) continue;
                if (hasSlotFile(store, tree, found)) return found;
                if (first == null) first = found;
            }
        }
        if (first != null) return first;
        // A game that has never been saved has no save folder yet; make one so the manager can
        // put the shipped saves back in it.
        try {
            Uri created = DocumentsContract.createDocument(store,
                DocumentsContract.buildDocumentUriUsingTree(tree, parent),
                DocumentsContract.Document.MIME_TYPE_DIR, "save");
            return created == null ? null : DocumentsContract.getDocumentId(created);
        } catch (Exception ignored) {
            return null;
        }
    }



    /**
     * Folders that hold a set of saves this game can be restored from, best first: the copies that
     * shipped with the game (.saves, .save), then a played folder other than the one in use.
     * The folder in use is never a candidate: restoring from it would wipe the saves it holds.
     */
    static java.util.List<String> originalDirs(Context context, Uri tree, String rootDocumentId, String prefix, String inUse) throws IOException {
        ContentResolver store = context.getContentResolver();
        java.util.List<String> found = new ArrayList<>();
        String parent = rootDocumentId;
        if (!prefix.isEmpty()) {
            String name = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
            for (String part : name.split("/")) {
                if (part.isEmpty()) continue;
                parent = child(store, tree, parent, part);
                if (parent == null) return found;
            }
        }
        String[] names = {".saves", ".save", "save", "saves"};
        for (String name : names) {
            String dir = child(store, tree, parent, name);
            if (dir != null && !dir.equals(inUse) && hasSlotFile(store, tree, dir)) found.add(dir);
        }
        if (prefix.isEmpty()) {
            String www = child(store, tree, parent, "www");
            if (www != null) for (String name : names) {
                String dir = child(store, tree, www, name);
                if (dir != null && !dir.equals(inUse) && hasSlotFile(store, tree, dir)) found.add(dir);
            }
        }
        return found;
    }

    /**
     * Every folder in the game's own tree that holds a set of saves, best first: the usual save
     * folder names first, then the folder with the most files. The folder in use is never included.
     */
    static java.util.List<String> originalDirsDeep(Context context, Uri tree, String rootDocumentId, String prefix, String inUse) throws IOException {
        ContentResolver store = context.getContentResolver();
        String root = rootDocumentId;
        if (!prefix.isEmpty()) {
            String name = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
            for (String part : name.split("/")) {
                if (part.isEmpty()) continue;
                root = child(store, tree, root, part);
                if (root == null) return new ArrayList<>();
            }
        }
        java.util.List<String> found = new ArrayList<>();
        java.util.List<int[]> counts = new ArrayList<>();
        walk(store, tree, root, 0, inUse, found, counts, new int[]{0});
        java.util.List<Integer> order = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) order.add(i);
        order.sort((a, b) -> {
            boolean na = isSaveName(found.get(a)), nb = isSaveName(found.get(b));
            if (na != nb) return na ? -1 : 1;
            return Integer.compare(counts.get(b)[0], counts.get(a)[0]);
        });
        java.util.List<String> sorted = new ArrayList<>();
        for (int i : order) sorted.add(found.get(i));
        return sorted;
    }

    private static boolean isSaveName(String dirId) {
        if (dirId == null) return false;
        String name = dirId.substring(dirId.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
        return name.equals("save") || name.equals("saves") || name.equals(".save") || name.equals(".saves");
    }

    private static void walk(ContentResolver store, Uri tree, String dir, int depth, String inUse,
                             java.util.List<String> found, java.util.List<int[]> counts, int[] visited) throws IOException {
        if (dir == null || depth > 4 || visited[0] > 300) return;
        visited[0]++;
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE};
        java.util.List<String> dirs = new ArrayList<>();
        int slots = 0;
        try (Cursor cursor = store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir), columns, null, null, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String id = cursor.getString(0), name = cursor.getString(1), mime = cursor.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    dirs.add(id);
                } else if (name != null) {
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (lower.endsWith(".rpgsave") || lower.endsWith(".rmmzsave")) slots++;
                }
            }
        }
        if (slots > 0 && !dir.equals(inUse)) {
            found.add(dir);
            counts.add(new int[]{slots});
        }
        for (String child : dirs) walk(store, tree, child, depth + 1, inUse, found, counts, visited);
    }
    /** True when this folder holds at least one save slot file of either engine. */
    private static boolean hasSlotFile(ContentResolver store, Uri tree, String dir) throws IOException {
        String[] columns = {DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor cursor = store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir), columns, null, null, null)) {
            if (cursor == null) return false;
            while (cursor.moveToNext()) {
                String name = cursor.getString(0);
                if (name == null || DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(1))) continue;
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (lower.endsWith(".rpgsave") || lower.endsWith(".rmmzsave")) return true;
            }
        }
        return false;
    }
    private static String child(ContentResolver store, Uri tree, String parent, String name) throws IOException {
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE};
        String found = null;
        try (Cursor cursor = store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), columns, null, null, null)) {
            if (cursor == null) return null;
            while (cursor.moveToNext()) {
                if (!name.equalsIgnoreCase(cursor.getString(1))) continue;
                if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) continue;
                if (found != null) throw new IOException("Ambiguous save directory");
                found = cursor.getString(0);
            }
        }
        return found;
    }

    /** Reloads the file names this store can reach. */
    void refresh() throws IOException {
        documents.clear();
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor cursor = store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), columns, null, null, null)) {
            if (cursor == null) throw new IOException("Unreadable save directory");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name == null || DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) continue;
                documents.put(name, cursor.getString(0));
            }
        }
    }

    /** The folder this store manages. */
    String dirId() { return dirId; }

    @Override public Collection<String> list() { return new ArrayList<>(documents.keySet()); }

    @Override public byte[] read(String path) throws IOException {
        String id = documents.get(path);
        if (id == null) return null;
        Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        try (InputStream in = store.openInputStream(file)) {
            if (in == null) throw new IOException("Unreadable save");
            return GameSource.readBounded(in, MAX_FILE);
        }
    }

    @Override public void write(String path, byte[] data) throws IOException {
        if (data == null || data.length > MAX_FILE) throw new IOException("Invalid save size");
        String id = documents.get(path);
        Uri file;
        if (id == null) {
            Uri createdUri = DocumentsContract.createDocument(store, DocumentsContract.buildDocumentUriUsingTree(tree, dirId),
                "application/octet-stream", path);
            String created = DocumentsContract.getDocumentId(createdUri);
            documents.put(path, created);
            file = DocumentsContract.buildDocumentUriUsingTree(tree, created);
        } else {
            file = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        }
        try (OutputStream out = store.openOutputStream(file, "wt")) {
            if (out == null) throw new IOException("Unreadable save");
            out.write(data);
        }
    }

    @Override public void delete(String path) throws IOException {
        String id = documents.get(path);
        if (id == null) return;
        DocumentsContract.deleteDocument(store, DocumentsContract.buildDocumentUriUsingTree(tree, id));
        documents.remove(path);
    }

    /** Copies every save file and the index into app-private storage before anything changes. */
    static File backup(Context context, String gameId, Collection<String> names, SaveManager.Store from) throws IOException {
        File root = new File(context.getFilesDir(), "save-manager/" + gameId + "/" + System.currentTimeMillis());
        if (!root.mkdirs() && !root.isDirectory()) throw new IOException("Cannot create the backup folder");
        List<String> saved = new ArrayList<>();
        for (String name : names) {
            byte[] data = from.read(name);
            if (data == null) continue;
            try (FileOutputStream out = new FileOutputStream(new File(root, name))) {
                out.write(data);
            }
            saved.add(name);
        }
        try (FileOutputStream out = new FileOutputStream(new File(root, "BACKUP.txt"))) {
            out.write(("RPG Player save backup\n" + String.join("\n", saved) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return root;
    }
}
