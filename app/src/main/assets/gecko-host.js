/* PadPort host for engines without addJavascriptInterface (GeckoView).
   Controller state arrives as Server-Sent Events from the app's loopback server;
   calls back to the app are small POST requests. Same interface as the WebView host. */
(() => {
    'use strict';
    if (window.PadPortHost) return;
    let snapshot = '{"revision":0,"paused":false,"pads":[]}';
    const post = (name, body) => fetch('__padport__/' + name, {method: 'POST', body: body == null ? '' : String(body)}).catch(() => {});
    let cheatNotice=Promise.resolve();
    const events = new EventSource('__padport__/events');
    events.onopen = () => post('dialogue-ready','');
    events.onmessage = e => { snapshot = e.data; };
    events.addEventListener('cmd', e => {
        const pad = window.PadPort;
        if (!pad) return;
        const command = String(e.data);
        if(command==='dual-disable'){if(window.LookOutsideDual)LookOutsideDual.disable();if(window.FearHungerDual)FearHungerDual.disable();if(window.ElderfieldDual)ElderfieldDual.disable();return;}
        if (command === 'pause') pad.pause();
        else if (command === 'resume') pad.resume();
        else if (command === 'exportSaves') pad.exportSaves();
        else if (command.startsWith('hint:')) window.PadPortStageHint?.send(command.slice(5));
        else if (command === 'cheat-engine-open') window.PadPortAdvancedCheats?.open();
        else if (command.startsWith('cheat-text:')) {
            try{const args=JSON.parse(command.slice(11));window.PadPortAdvancedCheats?.textResult(...args);}catch(_){}
        }
        else if (command.startsWith('cheat-control:')) window.PadPortAdvancedCheats?.navigate(command.slice(14));
        else if (command === 'cheat-engine-back') window.PadPortAdvancedCheats?.back();
        else if (command.startsWith('cheat-request:')) window.PadPortLocalCheats?.message(command.slice(14));
        else if (command.startsWith('cheat:')) window.PadPortLocalCheats?.run(command.slice(6));
        else if (command.startsWith('dialogue-state:')) window.PadPortOfflineDialogue?.state(command.slice(15));
        else if (command.startsWith('dialogue-result:')) {
            try {const r=JSON.parse(command.slice(16));window.PadPortOfflineDialogue?.result(r[0],r[1]);}catch(_){}
        }
        else if (command.startsWith('restore:')) {
            try { pad.restore(JSON.parse(command.slice(8))); } catch (error) { post('save-error', error.message); }
        }
    });
    window.PadPortHost = {
        dualPoll: () => fetch('__padport__/dual-poll',{cache:'no-store'}).then(r=>r.text()),
        dualSnapshot: payload => post('dual-snapshot',payload),
        snapshot: () => snapshot,
        log: message => post('log', message),
        exportReady: payload => post('export', payload),
        autoControls: message => post('auto-controls',message),
        hintReply: payload => post('hint-reply', payload),
        cheatOverlay: open => {cheatNotice=cheatNotice.then(()=>post('cheat-overlay',open?'1':'0'));return cheatNotice;},
        cheatText: payload => cheatNotice.then(()=>fetch('__padport__/cheat-text',{method:'POST',body:payload})).then(r=>{if(!r.ok)throw Error('editor unavailable');}).catch(()=>{
            try{window.PadPortAdvancedCheats?.textResult(JSON.parse(payload)[0],null);}catch(_){}
        }),
        cheatBackupExport: () => post('cheat-backup-export',''),
        cheatBackup: payload => fetch('__padport__/cheat-backup',{method:'POST',body:payload}).then(r=>r.ok?r.text():'io-error'),
        cheatReply: payload => post('cheat-reply', payload),
        cheatResult: status => post('cheat-result', status),
        dialogueReady: () => post('dialogue-ready', ''),
        translate: (id,text) => post('translate', JSON.stringify([id,text])),
        folderSaveResult: message => post('folder-save-result', message),
        importReady: () => post('imported', ''),
        saveError: message => post('save-error', message),
    };
})();
