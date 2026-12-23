/* Allowlisted single-player helpers for supported, locally running engines. */
;(() => {
    const valid=()=>['MV','MZ'].includes(window.__PADPORT_CONFIG__?.engine)
        && typeof window.Scene_Map==='function' && window.SceneManager?._scene instanceof window.Scene_Map
        && window.$gameMap && !window.$gameMap.isEventRunning?.() && !window.$gameMessage?.isBusy?.()
        && window.$gameParty && Array.isArray(window.$gameParty.members?.()) && window.$gameParty.members().length>0;
    const legalId=id=>Number.isSafeInteger(id)&&id>0&&id<=200000;
    const clean=s=>typeof s==='string'?s.replace(/[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/g,'').trim().slice(0,64):'';
    const tables=()=>({item:window.$dataItems,weapon:window.$dataWeapons,armor:window.$dataArmors,state:window.$dataStates});
    const rows=(table,predicate)=>{
        const result=[];
        if(Array.isArray(table))for(const e of table.slice(0,200001)){
            if(result.length>=550)break;
            if(e&&legalId(e.id)&&clean(e.name)&&predicate(e))result.push([e.id,clean(e.name)]);
        }
        return result;
    };
    function list(kind){
        if(!valid())return [];
        const raw=tables();
        if(kind==='actor')return window.$gameParty.members().slice(0,32).flatMap(a=>{
            const id=a?.actorId?.(), name=clean(a?.name?.());return legalId(id)&&name?[[id,name]]:[];
        });
        if(kind==='item')return rows(raw.item,e=>e.itypeId!==2);
        if(kind==='state')return rows(raw.state,e=>e.id!==1);
        if(kind==='weapon'||kind==='armor')return rows(raw[kind],()=>true);
        return [];
    }
    function apply(action,id,actorId){
        if(!['recover','gold','item','weapon','armor','add-state','remove-state'].includes(action)||!valid())return 'unavailable';
        try {
            const party=window.$gameParty;
            if(action==='recover') {
                const members=party.members();
                if(members.length>32||!members.every(a=>a&&typeof a.recoverAll==='function'))return 'unavailable';
                for(const actor of members)actor.recoverAll();
                return 'done';
            }
            if(action==='gold'){
                if(typeof party.gainGold!=='function'||typeof party.gold!=='function'||typeof party.maxGold!=='function')return 'unavailable';
                const before=party.gold(),max=party.maxGold();
                if(!Number.isSafeInteger(before)||!Number.isSafeInteger(max)||before<0||max<before)return 'unavailable';
                if(before===max)return 'max';
                party.gainGold(Math.min(1000,max-before));
                return party.gold()>before?'done':'unavailable';
            }
            if(!legalId(id))return 'unavailable';
            if(['item','weapon','armor'].includes(action)){
                const item=tables()[action]?.[id];
                if(!item||item.id!==id||!clean(item.name)||(action==='item'&&item.itypeId===2)||!party.gainItem||!party.numItems)return 'unavailable';
                const before=party.numItems(item);party.gainItem(item,1,false);
                return party.numItems(item)>before?'done':'unchanged';
            }
            const actor=legalId(actorId)?party.members().find(a=>a?.actorId?.()===actorId):null;
            const state=window.$dataStates?.[id];
            if(!actor||!state||id===1||state.id!==id||!clean(state.name)||actor.deathStateId?.()===id||typeof actor.isStateAffected!=='function')return 'unavailable';
            const method=action==='add-state'?'addState':'removeState';
            if(typeof actor[method]!=='function')return 'unavailable';
            const before=actor.isStateAffected(id);actor[method](id);
            return actor.isStateAffected(id)!==before?'done':'unchanged';
        } catch (_) {return 'unavailable';}
    }
    window.PadPortLocalCheats=Object.freeze({
        run:function(action){if(['recover','gold'].includes(action))window.PadPortHost?.cheatResult?.(apply(action));},
        message:function(raw){
            try {
                const code=JSON.parse(raw),[seq,type,verb,id,actor]=code;
                if(!legalId(seq))return;
                const data=type==='list'?list(verb):type==='apply'?apply(verb,id,actor):null;
                if(data!==null)window.PadPortHost?.cheatReply?.(JSON.stringify([seq,data]));
            } catch (_){}
        },
        apply:apply,list:list,
    });
})();
