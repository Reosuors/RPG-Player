package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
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
