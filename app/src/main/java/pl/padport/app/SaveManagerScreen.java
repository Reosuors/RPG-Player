package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lists this game's save slots and lets the player delete one. Every change is backed up first,
 * only the chosen slot is touched, and the index is rebuilt from the slots that remain.
 */
final class SaveManagerScreen {
    private static final Pattern MV_SLOT = Pattern.compile("file([1-9][0-9]?)\\.rpgsave", Pattern.CASE_INSENSITIVE);
    private static final Pattern MZ_SLOT = Pattern.compile("file(0|[1-9][0-9]?)\\.rmmzsave", Pattern.CASE_INSENSITIVE);

    private final Activity activity;
    private final GameSource source;
    private final boolean mv;
    private AlertDialog dialog;

    private SaveManagerScreen(Activity activity, GameSource source) {
        this.activity = activity;
        this.source = source;
        this.mv = "MV".equals(source.engine);
    }

    static void show(Activity activity, GameSource source) {
        if (source == null) return;
        new SaveManagerScreen(activity, source).open();
    }

    private void open() {
        new Thread(() -> {
            String message = null;
            LinearLayout body = null;
            FolderSaveStore opened = null;
            try {
                FolderSaveStore store = new FolderSaveStore(activity, source.tree,
                    FolderSaveStore.saveDir(activity, source.tree, source.rootDocumentId, source.prefix));
                opened = store;
                store.refresh();
                Map<Integer, JSONObject> meta = new LinkedHashMap<>();
                FolderSaves.Candidate batch = FolderSaves.scan(source);
                for (int i = 0; i < batch.slots().length(); i++) {
                    JSONObject slot = batch.slots().optJSONObject(i);
                    if (slot == null) continue;
                    meta.put(slot.optInt("id"), slot.optJSONObject("metadata"));
                }
                List<Integer> ids = new ArrayList<>();
                for (String name : store.list()) {
                    Matcher match = (mv ? MV_SLOT : MZ_SLOT).matcher(name);
                    if (match.matches()) ids.add(Integer.parseInt(match.group(1)));
                }
                ids.sort(Integer::compareTo);
                if (ids.isEmpty()) {
                    message = activity.getString(R.string.save_manager_none);
                } else {
                    body = Ui.column(activity);
                    for (int id : ids) body.addView(row(store, id, meta.get(id), ids));
                }
            } catch (Exception | StackOverflowError error) {
                message = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
            }
            String text = message;
            LinearLayout content = body;
            FolderSaveStore store = opened;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                LinearLayout holder = Ui.column(activity);
                holder.addView(Ui.text(activity, activity.getString(R.string.save_manager_hint), 14, Ui.MUTED));
                if (content != null) {
                    content.addView(resetButton(store), 0);
                    content.addView(backupButton(store), 1);
                    ScrollView scroll = new ScrollView(activity);
                    scroll.addView(content);
                    holder.addView(scroll);
                } else {
                    holder.addView(Ui.text(activity, text == null ? "" : text, 16, Ui.TEXT));
                }
                dialog = new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setView(Ui.dialogContent(activity, holder))
                    .setNeutralButton(R.string.save_manager_details, (d, w) -> details(store))
                    .setPositiveButton(R.string.close, null).show();
            });
        }, "save-manager-list").start();
    }


    /** What is really in the game's save folder, and why the scan accepted or refused it. */

    /** Puts the game's save folder back to an empty state: every save goes, after a full backup. */
    private View resetButton(FolderSaveStore store) {
        LinearLayout box = Ui.column(activity);
        box.setPadding(0, 0, 0, Ui.dp(activity, 10));
        box.addView(Ui.button(activity, activity.getString(R.string.save_manager_reset), () -> confirmReset(store)));
        return box;
    }

    private void confirmReset(FolderSaveStore store) {
        new AlertDialog.Builder(activity).setTitle(R.string.save_manager_reset)
            .setMessage(activity.getString(R.string.save_manager_reset_confirm2))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_manager_reset, (d, w) ->
                new Thread(() -> reset(store), "save-manager-reset").start())
            .show();
    }

    private void reset(FolderSaveStore store) {
        String result;
        try {
            store.refresh();
            File backup = FolderSaveStore.backup(activity, source.id, store.list(), store);
            // Look through the whole game folder, not just the usual names, so a copy tucked in a
            // subfolder is still found.
            java.util.List<String> sources = FolderSaveStore.originalDirsDeep(activity, source.tree,
                source.rootDocumentId, source.prefix, store.dirId());
            // Read the whole source set first, then empty the folder in use and copy it back in, so the
            // result matches that set exactly with nothing left over from an import or a restore.
            java.util.Map<String, byte[]> originals = new LinkedHashMap<>();
            if (!sources.isEmpty()) {
                FolderSaveStore from = new FolderSaveStore(activity, source.tree, sources.get(0));
                from.refresh();
                for (String name : from.list()) {
                    byte[] data = from.read(name);
                    if (data != null) originals.put(name, data);
                }
            }
            if (originals.isEmpty()) {
                // Nothing to restore from beside the game: never empty the folder that holds the
                // only saves. Ask him which folder holds the originals instead.
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    new AlertDialog.Builder(activity).setTitle(R.string.save_manager_reset)
                        .setMessage(activity.getString(R.string.save_manager_no_originals))
                        .setPositiveButton(R.string.save_manager_pick_folder,
                            (d, w) -> SaveSourcePicker.open(activity, SaveSourcePicker.SOURCE, true, false))
                        .setNegativeButton(R.string.cancel, null).show();
                });
                return;
            }
            for (String name : new ArrayList<>(store.list())) store.delete(name);
            store.refresh();
            int copied = 0;
            for (java.util.Map.Entry<String, byte[]> entry : originals.entrySet()) {
                store.write(entry.getKey(), entry.getValue());
                copied++;
            }
            store.refresh();
            adopt(activity, source);
            result = activity.getString(R.string.save_manager_reset_done)
                + (copied > 0 ? " (" + copied + ")" : "")
                + "\n" + activity.getString(R.string.save_manager_backup, backup.getAbsolutePath())
                + "\n\n" + activity.getString(R.string.save_manager_reset_restart);
        } catch (Exception | StackOverflowError error) {
            result = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
        }
        finishWith(result);
    }

    /** Brings back every file of an earlier backup, newest first in the chooser. */
    private View backupButton(FolderSaveStore store) {
        LinearLayout box = Ui.column(activity);
        box.setPadding(0, 0, 0, Ui.dp(activity, 10));
        box.addView(Ui.button(activity, activity.getString(R.string.save_manager_restore_backup), () -> chooseBackup(store)));
        return box;
    }

    private void chooseBackup(FolderSaveStore store) {
        File[] dirs = backups();
        if (dirs.length == 0) {
            new AlertDialog.Builder(activity).setTitle(R.string.save_manager)
                .setMessage(activity.getString(R.string.save_manager_no_backups))
                .setPositiveButton(R.string.close, null).show();
            return;
        }
        String[] labels = new String[dirs.length];
        java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
        for (int i = 0; i < dirs.length; i++) {
            int files = 0;
            String[] names = dirs[i].list();
            if (names != null) for (String name : names) if (!"BACKUP.txt".equals(name)) files++;
            labels[i] = format.format(new java.util.Date(dirs[i].lastModified())) + "  ·  " + files;
        }
        new AlertDialog.Builder(activity).setTitle(R.string.save_manager_restore_backup)
            .setItems(labels, (d, which) -> confirmRestore(store, dirs[which]))
            .setNegativeButton(R.string.cancel, null).show();
    }

    private void confirmRestore(FolderSaveStore store, File dir) {
        new AlertDialog.Builder(activity).setTitle(R.string.save_manager_restore_backup)
            .setMessage(activity.getString(R.string.save_manager_restore_confirm, dir.getName()))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_manager_restore_backup, (d, w) ->
                new Thread(() -> restoreBackup(store, dir), "save-manager-restore").start())
            .show();
    }

    private void restoreBackup(FolderSaveStore store, File dir) {
        String result;
        try {
            store.refresh();
            File safety = FolderSaveStore.backup(activity, source.id, store.list(), store);
            String[] names = dir.list();
            int restored = 0;
            if (names != null) for (String name : names) {
                if ("BACKUP.txt".equals(name)) continue;
                byte[] data = readFile(new File(dir, name));
                if (data == null) continue;
                store.write(name, data);
                restored++;
            }
            store.refresh();
            adopt(activity, source);
            result = activity.getString(R.string.save_manager_restored, restored)
                + "\n" + activity.getString(R.string.save_manager_backup, safety.getAbsolutePath())
                + "\n\n" + activity.getString(R.string.save_manager_reset_restart);
        } catch (Exception | StackOverflowError error) {
            result = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
        }
        finishWith(result);
    }

    private File[] backups() {
        File root = new File(activity.getFilesDir(), "save-manager/" + source.id);
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return new File[0];
        java.util.Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return dirs;
    }

    private static byte[] readFile(File file) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int read;
            long total = 0;
            while ((read = in.read(buffer)) > 0) {
                total += read;
                if (total > 64L * 1024 * 1024) return null;
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Exception error) {
            return null;
        }
    }

    private void finishWith(String message) {
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (dialog != null) dialog.dismiss();
            new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setMessage(message)
                .setPositiveButton(R.string.close, (d, w) -> open()).show();
        });
    }


    /** Backs up the save folder the game plays from before an import touches it. Null when it holds no saves. */
    static File backupBeforeImport(Activity activity, GameSource source) throws java.io.IOException {
        if (activity == null || source == null) return null;
        FolderSaveStore store = new FolderSaveStore(activity, source.tree,
            FolderSaveStore.saveDir(activity, source.tree, source.rootDocumentId, source.prefix));
        store.refresh();
        if (store.list().isEmpty()) return null;
        return FolderSaveStore.backup(activity, source.id, store.list(), store);
    }

    /** The game keeps its own copy of the saves, so replacing the files alone changes nothing on
     *  the load screen: hand the folder's set to the engine as a replacement and reload it. */
    static void adopt(Activity activity, GameSource source) {
        if (activity == null || source == null) return;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            try {
                FolderSaves.Candidate batch = FolderSaves.scan(source);
                if (batch.slots().length() == 0) return;
                source.autoFolderSaves = batch;
                source.replaceFolderSaves = true;
                source.manualFolderSaves = true;
                if (activity instanceof PlayerActivity player) player.reloadForFolderSaves();
                else if (activity instanceof GeckoPlayerActivity gecko) gecko.reloadForFolderSaves();
            } catch (Exception | StackOverflowError ignored) {
            }
        });
    }

    /** The folder under a picked tree that holds the most save files, a few levels down. */
    private static String bestSaveDir(android.content.ContentResolver store, Uri tree, String dirId, int depth) {
        int[] best = {-1};
        return bestSaveDir(store, tree, dirId, depth, best);
    }

    private static String bestSaveDir(android.content.ContentResolver store, Uri tree, String dirId, int depth, int[] best) {
        String[] columns = {android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE};
        String chosen = null;
        int here = 0;
        java.util.List<String[]> dirs = new ArrayList<>();
        try (android.database.Cursor cursor = store.query(
                android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), columns, null, null, null)) {
            if (cursor == null) return null;
            while (cursor.moveToNext()) {
                String id = cursor.getString(0), name = cursor.getString(1), mime = cursor.getString(2);
                if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    dirs.add(new String[]{id, name});
                } else if (name != null) {
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (lower.endsWith(".rpgsave") || lower.endsWith(".rmmzsave")) here++;
                }
            }
        } catch (Exception unreadable) {
            return null;
        }
        if (here > best[0]) {
            best[0] = here;
            chosen = dirId;
        }
        if (depth > 0) for (String[] dir : dirs) {
            String deeper = bestSaveDir(store, tree, dir[0], depth - 1, best);
            if (deeper != null) chosen = deeper;
        }
        return chosen;
    }
    /** Restores from a folder he picked himself: same backup, wipe, copy, so the play folder matches it. */
    static void restoreFrom(Activity activity, GameSource source, Intent data) {
        if (activity == null || source == null || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        new Thread(() -> {
            String result;
            try {
                String root = android.provider.DocumentsContract.getTreeDocumentId(tree);
                String best = bestSaveDir(activity.getContentResolver(), tree, root, 4);
                FolderSaveStore from = new FolderSaveStore(activity, tree, best == null ? root : best);
                from.refresh();
                java.util.Map<String, byte[]> set = new LinkedHashMap<>();
                for (String name : from.list()) {
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (!lower.endsWith(".rpgsave") && !lower.endsWith(".rmmzsave")) continue;
                    byte[] bytes = from.read(name);
                    if (bytes != null) set.put(name, bytes);
                }
                if (set.isEmpty()) {
                    result = activity.getString(R.string.save_manager_pick_empty);
                } else {
                    FolderSaveStore store = new FolderSaveStore(activity, source.tree,
                        FolderSaveStore.saveDir(activity, source.tree, source.rootDocumentId, source.prefix));
                    store.refresh();
                    File backup = FolderSaveStore.backup(activity, source.id, store.list(), store);
                    for (String name : new ArrayList<>(store.list())) store.delete(name);
                    store.refresh();
                    for (java.util.Map.Entry<String, byte[]> entry : set.entrySet()) store.write(entry.getKey(), entry.getValue());
                    store.refresh();
                    adopt(activity, source);
                    result = activity.getString(R.string.save_manager_reset_done) + " (" + set.size() + ")"
                        + "\n" + activity.getString(R.string.save_manager_backup, backup.getAbsolutePath())
                        + "\n\n" + activity.getString(R.string.save_manager_reset_restart);
                }
            } catch (Exception | StackOverflowError error) {
                result = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
            }
            String message = result;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setMessage(message)
                    .setPositiveButton(R.string.close, null).show();
            });
        }, "save-manager-restore-folder").start();
    }
    private void details(FolderSaveStore store) {
        new Thread(() -> {
            StringBuilder text = new StringBuilder();
            try {
                for (String name : store.list()) {
                    String size = "?";
                    try {
                        byte[] bytes = store.read(name);
                        size = bytes == null ? "-" : String.valueOf(bytes.length);
                    } catch (Exception ignored) { }
                    text.append(name).append("  ").append(size).append("\n");
                }
                if (text.length() == 0) text.append(activity.getString(R.string.save_manager_none)).append('\n');
            } catch (Exception error) {
                text.append(activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage())));
            }
            try {
                text.append('\n').append(FolderSaves.scan(source).logLine());
            } catch (Exception | StackOverflowError error) {
                text.append('\n').append(String.valueOf(error.getMessage()));
            }
            String body = text.toString();
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                android.widget.TextView view = Ui.text(activity, body, 13, Ui.TEXT);
                view.setTextIsSelectable(true);
                ScrollView scroll = new ScrollView(activity);
                scroll.addView(view);
                LinearLayout holder = Ui.column(activity);
                holder.addView(scroll);
                new AlertDialog.Builder(activity).setTitle(R.string.save_manager_details).setView(Ui.dialogContent(activity, holder))
                    .setPositiveButton(R.string.close, null).show();
            });
        }, "save-manager-details").start();
    }
    private View row(FolderSaveStore store, int id, JSONObject meta, List<Integer> ids) {
        LinearLayout line = Ui.row(activity);
        String title = meta == null ? activity.getString(R.string.save_manager_unknown) : meta.optString("title", "");
        String playtime = meta == null ? "" : meta.optString("playtime", "");
        String label = activity.getString(R.string.save_manager_slot, id) + "  " + title + (playtime.isEmpty() ? "" : "  " + playtime);
        TextView name = Ui.text(activity, label, 16, Ui.TEXT);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(name);
        line.addView(Ui.button(activity, activity.getString(R.string.save_manager_replace), () -> chooseSource(store, id, ids, meta)));
        line.addView(Ui.button(activity, activity.getString(R.string.save_manager_delete), () -> confirm(store, id, ids)));
        return line;
    }


    /** Replacing an occupied slot: pick which other slot supplies the save, then confirm. */
    private void chooseSource(FolderSaveStore store, int target, List<Integer> ids, JSONObject targetMeta) {
        List<Integer> others = new ArrayList<>();
        for (int id : ids) if (id != target) others.add(id);
        if (others.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle(R.string.save_manager)
                .setMessage(activity.getString(R.string.save_manager_replace_needs_slot))
                .setPositiveButton(R.string.close, null).show();
            return;
        }
        String[] labels = new String[others.size()];
        for (int i = 0; i < others.size(); i++) labels[i] = activity.getString(R.string.save_manager_slot, others.get(i));
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.save_manager_replace_from, target))
            .setItems(labels, (d, which) -> confirmReplace(store, target, others.get(which), ids, targetMeta))
            .setNegativeButton(R.string.cancel, null).show();
    }

    private void confirmReplace(FolderSaveStore store, int target, int source, List<Integer> ids, JSONObject targetMeta) {
        new AlertDialog.Builder(activity).setTitle(R.string.save_manager)
            .setMessage(activity.getString(R.string.save_manager_replace_confirm, target, source))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_manager_replace, (d, w) ->
                new Thread(() -> replace(store, target, source, ids, targetMeta), "save-manager-replace").start())
            .show();
    }

    private void replace(FolderSaveStore store, int target, int sourceId, List<Integer> ids, JSONObject targetMeta) {
        String result;
        try {
            byte[] payload = store.read(SaveManager.slotName(sourceId, mv));
            if (payload == null || payload.length == 0) {
                result = activity.getString(R.string.save_manager_failed, activity.getString(R.string.save_manager_none));
            } else {
                File backup = FolderSaveStore.backup(activity, source.id, store.list(), store);
                store.refresh();
                // The slot list after the change: every slot stays as it is, the target takes the
                // source slot's details, and the source slot is untouched.
                JSONObject sourceMeta = null;
                FolderSaves.Candidate batch = FolderSaves.scan(source);
                List<SaveManager.Slot> after = new ArrayList<>();
                for (int i = 0; i < batch.slots().length(); i++) {
                    JSONObject slot = batch.slots().optJSONObject(i);
                    if (slot == null) continue;
                    int id = slot.optInt("id");
                    if (id != target && id != sourceId) {
                        JSONObject meta = slot.optJSONObject("metadata");
                        after.add(new SaveManager.Slot(id, meta == null ? "" : meta.optString("title", ""),
                            meta == null ? "" : meta.optString("playtime", ""), meta == null ? 0L : meta.optLong("timestamp", 0L)));
                    } else if (id == sourceId) {
                        sourceMeta = slot.optJSONObject("metadata");
                    }
                }
                JSONObject meta = sourceMeta != null ? sourceMeta : targetMeta;
                after.add(new SaveManager.Slot(target, meta == null ? "" : meta.optString("title", ""),
                    meta == null ? "" : meta.optString("playtime", ""), meta == null ? 0L : meta.optLong("timestamp", 0L)));
                SaveManager.Plan plan = SaveManager.replaceSlot(store, mv, new SaveManager.Slot(target, "", "", 0L), payload, after);
                SaveManager.apply(store, plan);
                store.refresh();
                result = activity.getString(R.string.save_manager_replaced) + " " + activity.getString(R.string.save_manager_backup, backup.getName())
                    + "\n\n" + activity.getString(R.string.save_manager_restart_note);
            }
        } catch (Exception | StackOverflowError error) {
            result = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
        }
        String message = result;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (dialog != null) dialog.dismiss();
            new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setMessage(message)
                .setPositiveButton(R.string.close, (d, w) -> open()).show();
        });
    }
    private void confirm(FolderSaveStore store, int id, List<Integer> ids) {
        new AlertDialog.Builder(activity).setTitle(R.string.save_manager)
            .setMessage(activity.getString(R.string.save_manager_confirm, id))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_manager_delete, (d, w) -> new Thread(() -> remove(store, id, ids), "save-manager-delete").start())
            .show();
    }

    private void remove(FolderSaveStore store, int id, List<Integer> ids) {
        String result;
        try {
            File backup = FolderSaveStore.backup(activity, source.id, store.list(), store);
            store.refresh();
            List<SaveManager.Slot> remaining = new ArrayList<>();
            FolderSaves.Candidate batch = FolderSaves.scan(source);
            for (int i = 0; i < batch.slots().length(); i++) {
                JSONObject slot = batch.slots().optJSONObject(i);
                if (slot == null || slot.optInt("id") == id) continue;
                JSONObject meta = slot.optJSONObject("metadata");
                remaining.add(new SaveManager.Slot(slot.optInt("id"),
                    meta == null ? "" : meta.optString("title", ""),
                    meta == null ? "" : meta.optString("playtime", ""),
                    meta == null ? 0L : meta.optLong("timestamp", 0L)));
            }
            SaveManager.Plan plan = SaveManager.deleteSlot(store, mv, new SaveManager.Slot(id, "", "", 0L), remaining);
            SaveManager.apply(store, plan);
            store.refresh();
            result = activity.getString(R.string.save_manager_deleted) + " " + activity.getString(R.string.save_manager_backup, backup.getName())
                + "\n\n" + activity.getString(R.string.save_manager_restart_note);
        } catch (Exception | StackOverflowError error) {
            result = activity.getString(R.string.save_manager_failed, String.valueOf(error.getMessage()));
        }
        String message = result;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (dialog != null) dialog.dismiss();
            new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setMessage(message)
                .setPositiveButton(R.string.close, (d, w) -> open()).show();
        });
    }
}
