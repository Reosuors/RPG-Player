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
    private static final Pattern MZ_SLOT = Pattern.compile("file([1-9][0-9]?)\\.rmmzsave", Pattern.CASE_INSENSITIVE);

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
            try {
                FolderSaveStore store = new FolderSaveStore(activity, source.tree,
                    FolderSaveStore.saveDir(activity, source.tree, source.rootDocumentId, source.prefix));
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
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                LinearLayout holder = Ui.column(activity);
                if (content != null) {
                    ScrollView scroll = new ScrollView(activity);
                    scroll.addView(content);
                    holder.addView(scroll);
                } else {
                    holder.addView(Ui.text(activity, text == null ? "" : text, 16, Ui.TEXT));
                }
                dialog = new AlertDialog.Builder(activity).setTitle(R.string.save_manager).setView(Ui.dialogContent(activity, holder))
                    .setPositiveButton(R.string.close, null).show();
            });
        }, "save-manager-list").start();
    }

    private View row(FolderSaveStore store, int id, JSONObject meta, List<Integer> ids) {
        LinearLayout line = Ui.row(activity);
        String title = meta == null ? activity.getString(R.string.save_manager_unknown) : meta.optString("title", "");
        String playtime = meta == null ? "" : meta.optString("playtime", "");
        String label = activity.getString(R.string.save_manager_slot, id) + "  " + title + (playtime.isEmpty() ? "" : "  " + playtime);
        TextView name = Ui.text(activity, label, 16, Ui.TEXT);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(name);
        line.addView(Ui.button(activity, activity.getString(R.string.save_manager_delete), () -> confirm(store, id, ids)));
        return line;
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
            result = activity.getString(R.string.save_manager_deleted) + " " + activity.getString(R.string.save_manager_backup, backup.getName());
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
