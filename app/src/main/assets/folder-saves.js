/* Copy previously validated native slots into unused slots on this game origin. */
;(() => {
    'use strict';
    const engine=window.__PADPORT_CONFIG__?.engine;
    if(engine!=='MZ'&&engine!=='MV')return;
    let importing = false;
    function mergeMv(batch, replacing) {
        if(DataManager._globalId!=='RPGMV'||!window.LZString||typeof StorageManager.webStorageKey!=='function'){
            throw new Error('The MV storage format is not supported.');
        }
        const indexKey=StorageManager.webStorageKey(0);
        if(typeof indexKey!=='string'||!indexKey.length)throw new Error('The MV save index has no storage key.');
        if(replacing){
            for(let id=1;id<=DataManager.maxSavefiles();id++){
                try{localStorage.removeItem(StorageManager.webStorageKey(id));}catch(_){}
            }
            try{localStorage.removeItem(indexKey);localStorage.removeItem(indexKey+'bak');}catch(_){}
        }
        const before=localStorage.getItem(indexKey);
        if(before===null&&localStorage.getItem(indexKey+'bak')!==null)throw new Error('An MV backup index is present.');
        const data=StorageManager.load(0);
        const current=data?JSON.parse(data):before===null?[]:null;
        if(!Array.isArray(current))throw new Error('The current MV save index could not be read safely.');
        const next=current.slice(), added=new Map();
        let skipped=0;
        try{
            for(const slot of batch.slots){
                const id=slot?.id;
                if(!Number.isInteger(id)||id<1||id>DataManager.maxSavefiles()||slot.metadata?.title!==batch.title||
                    slot.metadata?.globalId!==DataManager._globalId||typeof slot.mv!=='string'||slot.mv.length>512*1024||
                    !/^[A-Za-z0-9+/]+={0,3}$/.test(slot.mv)) {skipped++;continue;}
                const key=StorageManager.webStorageKey(id);
                if(typeof key!=='string'||!key.length||key===indexKey||next[id]!=null||
                    localStorage.getItem(key)!==null||localStorage.getItem(key+'bak')!==null||StorageManager.exists(id)||StorageManager.backupExists?.(id)){
                    skipped++;continue;
                }
                const native=LZString.decompressFromBase64(slot.mv);
                if(!native||native.length>4*1024*1024){skipped++;continue;}
                // Data was structurally validated natively. Check that this particular game's MV codec
                // reads the same bytes before committing any index entry for the new slot.
                localStorage.setItem(key,slot.mv);
                added.set(key,slot.mv);
                if(StorageManager.load(id)!==native)throw new Error('The MV game did not read the copied slot.');
                next[id]=slot.metadata;
            }
            if(added.size){
                if(localStorage.getItem(indexKey)!==before)throw new Error('The MV save index changed during import.');
                localStorage.setItem(indexKey,LZString.compressToBase64(JSON.stringify(next)));
            }
            return {added:added.size,skipped};
        }catch(error){
            for(const [key,raw] of added){try{if(localStorage.getItem(key)===raw)localStorage.removeItem(key);}catch(_){}
            }
            throw error;
        }
    }
    async function merge(batch) {
        if (importing || !window.DataManager || !window.StorageManager || !window.$dataSystem ||
            StorageManager.isLocalMode() || !batch || (batch.engine && batch.engine !== engine) ||
            $dataSystem.gameTitle !== batch.title || !Array.isArray(batch.slots)) {
            throw new Error('The game or its save storage is not ready.');
        }
        importing = true;
        const added = [];
        try {
            const replacing=batch.replace===true;
            if(engine==='MV')return mergeMv(batch, replacing);
            if(replacing){
                // Every slot the batch brings must be usable before anything is deleted.
                for(const slot of batch.slots){
                    if(!Number.isInteger(slot?.id)||!slot.metadata||typeof slot.zip!=='string'||
                        slot.metadata.title!==batch.title||slot.metadata.globalId!==DataManager._globalId)
                        throw new Error('The replacement saves do not belong to this game.');
                }
                for(let id=0;id<=DataManager.maxSavefiles();id++){
                    const key=DataManager.makeSavename(id);
                    try{
                        if(typeof StorageManager.removeZip==='function')await StorageManager.removeZip(key);
                        else if(typeof StorageManager.remove==='function')await StorageManager.remove(key);
                    }catch(_){}
                }
                try{await StorageManager.removeZip?.('global');}catch(_){}
                DataManager._globalInfo=null;
            }
            // Read live persisted metadata so a newer in-game save cannot be lost to a stale list.
            const prior = replacing ? null : await StorageManager.loadZip('global');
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
        if (!batch?.slots?.length || !boot || typeof boot.isReady !== 'function' || boot.isReady.__padportFolderSaves) return;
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
        boot.isReady.__padportFolderSaves=true;
    }
    window.PadPortFolderSaves = Object.freeze({merge, installAuto});
})();
