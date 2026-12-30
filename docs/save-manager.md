# RPG Player save manager — design note (Dec 30 2026, 01:45 GMT)

Context: Ahmaf reports (a) an imported save in one game he cannot remove, (b) The Minimum Project shows no old save and no new one.

## Facts from the code (2.4.11, unchanged since 2.4.4)
- No delete-save anywhere. Menu: export / import only (PlayerActivity, GeckoPlayerActivity).
- Import fills empty slots only; never overwrites, never deletes (folder-saves.js mergeMv/merge; FolderSaves.validate).
- Launch-time FolderSaves.scan + installAuto re-imports save files found in the game folder on every boot, into empty slots only.
- Saves live per engine (GeckoView profile vs WebView origin) and per folder URI id. Switching shows a different list; nothing is deleted.
- MV: DataManager.saveGame = backup slot -> write -> on throw: remove new + restore backup (old save returns, buzzer only).
  loadGlobalInfo: index ('RPG Global') parse is outside the try -> invalid JSON throws for list AND for every save.
- GeckoView 142 has no per-message console delegate; only consoleOutput->logcat. So page errors are invisible in the in-app log on Gecko.

## Proposed 2.4.12 scope (needs his yes)
1. Save guard in bridge.js (both engines): wrap DataManager.saveGame / loadGlobalInfo (MV) and the MZ equivalents; on failure log the error text to the app diagnostics; log storage usage at boot.
2. Save manager screen (in-game menu, MV/MZ first): list slots (number, title, playtime, date, size), total storage used; delete one slot; overwrite a chosen slot from a file; rebuild a broken index from existing slot data.
3. Safety: automatic backup before any change (app-private + offer export), touch only the chosen slot, verify remaining slots parse before commit, roll back on failure, never touch other games/engine/folder files.

## Evidence
- /workspace/rpg-save-index-test/t2.js + result.txt: real MV manager code; lost index -> empty list; corrupt index -> list throws and saves fail.

## New finding (Dec 30 01:49 GMT) — import rejects saves whose index title differs
The Minimum Project log: "MV, found=5, ready=0, rejected=5, conflicting index=5".
FolderSaves.validate rejects every slot when the folder index entry's title != GameSource.title or globalId != RPGMV.
MV writes $dataSystem.gameTitle into each index entry, so a copy whose title changed between releases
(his shows "Hiroshi's Classroom - Part 1") rejects all older saves, even though the save files themselves are fine.
Workaround given: rename the folder's global.rpgsave -> .bak so the app rebuilds each slot from the save
(verified: 5 recovered, merge added 4 / skipped the occupied slot 1, slot 1 untouched).

Fix to build: accept a save whose index title differs when the payload's _versionId matches the game and its map
exists (same recovery path already used for a missing index), plus import into a chosen slot and per-slot delete.

## Implementation checklist (2.4.12, not started)
Files to touch, in order:
1. `app/src/main/java/pl/padport/app/SaveManager.java` (new, pure Java, no Android imports):
   - `record Slot(int id,String path,String title,String playtime,long timestamp,int bytes)`
   - `interface Store{byte[] read(String,int)throws IOException;void write(String,byte[])throws IOException;void delete(String)throws IOException;}`
   - `static List<Slot> list(Store,String prefix,String engine)` - reads the index, falls back to per-slot recovery (reuse FolderSaves.recoverMvInfo rules: `_versionId`, `Game_Map`/`Game_Player` tags, mapId in range and present).
   - `static void backup(Store,List<Slot>,String backupDir)` - copies every slot and the index before any change; caller surfaces the backup path.
   - `static void deleteSlot(Store,Slot,String indexPath)` - delete that slot file only, then rebuild the index from the remaining slots.
   - `static void replaceSlot(Store,Slot,byte[] payload,String indexPath)` - overwrite that one slot only, backup first, rebuild the index entry for it.
   - `static byte[] rebuildIndex(List<Slot>,boolean mv)` - MV: JSON array indexed by slot id with title/playtime/timestamp/globalId/characters/faces; MZ: same shape in global.rmmzsave.
   - Every method takes an explicit slot set so a test can run it on an in-memory Store.
2. `app/src/test/java/pl/padport/app/SaveManagerTest.java`: empty slot, delete middle slot keeps the rest, delete leaves the index consistent, replace touches one slot, rebuild from a corrupt index, backup captures every file, refuses to write an occupied slot without an explicit replace.
3. UI: a save manager entry in the in-game menu for MV/MZ first. It needs the slot list over the bridge (`bridge.js` -> a new `SaveManagerBridge`), so the Java layer lands and is tested before the screen.
4. Never in scope: writing over an occupied slot without the player choosing it, touching another game's folder, or changing engine/profile storage.
