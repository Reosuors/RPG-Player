/* Copy previously validated native MZ slots into unused slots on this game origin. */
;(() => {
    'use strict';
    if (window.__PADPORT_CONFIG__?.engine !== 'MZ') return;
    let importing = false;
    async function merge(batch) {
        if (importing || !window.DataManager || !window.StorageManager || !window.$dataSystem ||
            StorageManager.isLocalMode() || $dataSystem.gameTitle !== batch.title || !Array.isArray(batch.slots)) {
            throw new Error('The game or its save storage is not ready.');
        }
        importing = true;
        const added = [];
        try {
            // Read live persisted metadata so a newer in-game save cannot be lost to a stale list.
            const prior = await StorageManager.loadZip('global');
            const current = prior ? JSON.parse(await StorageManager.zipToJson(prior)) : [];
            if (!Array.isArray(current)) throw new Error('The current save index could not be read safely.');
            const next = current.slice();
            let skipped = 0;
            for (const slot of batch.slots) {
                const id = slot.id;
                if (!Number.isInteger(id) || id < 0 || id > DataManager.maxSavefiles() || !slot.metadata ||
                    slot.metadata.title !== batch.title || typeof slot.zip !== 'string') {skipped++; continue;}
                const key = DataManager.makeSavename(id);
                if (next[id] != null || await StorageManager.loadZip(key) != null) {skipped++; continue;}
                const zip = atob(slot.zip);
                added.push(key);
                await StorageManager.saveZip(key, zip);
                next[id] = slot.metadata;
            }
            if (added.length) {
                await StorageManager.saveObject('global', next);
                DataManager._globalInfo = next;
            }
            return {added:added.length, skipped};
        } catch (error) {
            for (const key of added) {try {await StorageManager.remove(key);} catch (_) {}}
            throw error;
        } finally {importing = false;}
    }
    function installAuto() {
        const batch = window.__PADPORT_CONFIG__.folderSaves;
        const boot = window.Scene_Boot?.prototype;
        if (!batch?.slots?.length || !boot || typeof boot.isReady !== 'function') return;
        const ready = boot.isReady;
        let started = false, finished = false;
        boot.isReady = function(...args) {
            if (!ready.apply(this, args)) return false;
            if (!started) {
                started = true;
                merge(batch).then(
                    result => window.PadPortHost?.folderSaveResult?.(JSON.stringify(result)),
                    () => window.PadPortHost?.folderSaveResult?.(JSON.stringify({failed:true}))
                ).finally(() => { finished = true; });
            }
            return finished;
        };
    }
    window.PadPortFolderSaves = Object.freeze({merge, installAuto});
})();
