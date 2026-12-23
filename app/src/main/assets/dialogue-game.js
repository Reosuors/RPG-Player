/* Private native-WebView/Gecko interface for supported, offline message translation. */
;(() => {
    let seq=0, ready=false;
    const pending=new Map();
    const request=text=>new Promise(resolve=>{
        if(!ready||typeof text!=='string'||text.length>360||pending.size>0)return resolve(null);
        const id=(++seq&0x3fffffff)||1;
        const wait=setTimeout(()=>{pending.delete(id);resolve(null);},2600);
        pending.set(id,{resolve,wait});
        try{window.PadPortHost.translate(id,text);}
        catch(_){clearTimeout(wait);pending.delete(id);resolve(null);}
    });
    window.PadPortOfflineDialogue=Object.freeze({
        state:function(value){ready=value==='ready';if(!ready){for(const item of pending.values()){clearTimeout(item.wait);item.resolve(null);}pending.clear();}},
        result:function(id,text){const job=pending.get(id);if(!job)return;pending.delete(id);clearTimeout(job.wait);job.resolve(text||null);}
    });
    window.addEventListener('load',()=>{
        window.PadPortDialoguePrototype?.install({translate:request,enabled:()=>ready,maxWaitMs:420});
        window.PadPortHost?.dialogueReady?.();
    },{once:true});
})();
