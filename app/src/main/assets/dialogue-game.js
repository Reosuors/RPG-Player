/* Private native-WebView/Gecko interface for supported, offline message translation. */
;(() => {
    let seq=0, ready=false;
    let prepared=Object.keys(window.__PADPORT_CONFIG__?.preparedDisplay||{}).length>0;
    const timed=window.__PADPORT_CONFIG__?.preparedTimed;
    const preparedTimed=timed&&Object.keys(timed).length?text=>Object.prototype.hasOwnProperty.call(timed,text)?timed[text]:null:null;
    const pending=new Map();
    // Native checks saved phrases before its single CPU worker. Leave a bounded slot
    // for such a lookup while an unrelated, uncached line is still computing.
    const MAX_PENDING=2;
    const request=text=>new Promise(resolve=>{
        if(!ready||typeof text!=='string'||text.length>360||pending.size>=MAX_PENDING)return resolve(null);
        const id=(++seq&0x3fffffff)||1;
        const wait=setTimeout(()=>{pending.delete(id);resolve(null);},2600);
        pending.set(id,{resolve,wait});
        try{window.PadPortHost.translate(id,text);}
        catch(_){clearTimeout(wait);pending.delete(id);resolve(null);}
    });
    window.PadPortOfflineDialogue=Object.freeze({
        state:function(value){ready=value==='ready';if(value==='off')prepared=false;if(!ready){for(const item of pending.values()){clearTimeout(item.wait);item.resolve(null);}pending.clear();}},
        result:function(id,text){const job=pending.get(id);if(!job)return;pending.delete(id);clearTimeout(job.wait);job.resolve(text||null);}
    });
    window.addEventListener('load',()=>{
        window.PadPortDialoguePrototype?.install({translate:request,enabled:()=>ready,maxWaitMs:420,timedLookup:preparedTimed});
        const lookup=window.PadPortDialogueDisplay?.install({enabled:()=>ready||prepared});
        window.PadPortDialogueChoices?.install({translate:request,lookup,enabled:()=>ready||prepared});
        window.PadPortHost?.dialogueReady?.();
    },{once:true});
})();
