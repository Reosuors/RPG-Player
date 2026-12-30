/* Opt-in primitive changes in stock local single-player engine state. Never writes saves. */
;(() => {
    const supported=()=>['MV','MZ'].includes(window.__PADPORT_CONFIG__?.engine);
    const isScene=name=>typeof window[name]==='function'&&window.SceneManager?._scene instanceof window[name];
    const changing=()=>!!window.SceneManager?.isSceneChanging?.();
    const busyMessage=()=>!!window.$gameMessage?.isBusy?.();
    const valid=()=>supported() && isScene('Scene_Map')
        && window.$gameMap && !window.$gameMap.isEventRunning?.() && !busyMessage() && !changing()
        && !window.$gamePlayer?.isTransferring?.()
        && window.$gameParty && Array.isArray(window.$gameParty.members?.()) && window.$gameParty.members().length>0;
    const inBattleScene=()=>isScene('Scene_Battle')&&window.$gameParty?.inBattle?.();
    function battleState(){
        const manager=window.BattleManager;
        if(!supported()||!inBattleScene()||!manager)return 'unavailable';
        if(changing()||manager.isAborting?.()||manager.isBattleEnd?.())return 'scene-changing';
        if(busyMessage()||window.$gameTroop?.isEventRunning?.())return 'wait-event';
        return 'ready';
    }
    function blockedState(){
        if(!supported())return 'unavailable';
        if(inBattleScene()){
            const state=battleState();return state==='ready'?'map-only':state;
        }
        if(changing()||window.$gamePlayer?.isTransferring?.())return 'scene-changing';
        if(isScene('Scene_Map')&&(busyMessage()||window.$gameMap?.isEventRunning?.()))return 'wait-event';
        return 'unavailable';
    }
    const legalId=id=>Number.isSafeInteger(id)&&id>0&&id<=200000;
    const between=(n,lo,hi)=>Number.isSafeInteger(n)&&n>=lo&&n<=hi;
    const clean=s=>typeof s==='string'?s.replace(/[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/g,'').trim().slice(0,64):'';
    const tables=()=>({item:window.$dataItems,weapon:window.$dataWeapons,armor:window.$dataArmors,state:window.$dataStates,skill:window.$dataSkills});
    const MODE_OPTS={guard:1,encounters:1,speed:2,'free-skills':1,'keep-items':1,'strong-hits':1,'double-xp':1,'no-ambush':1,'one-hit':1};
    const modeNames=Object.keys(MODE_OPTS), modes=Object.create(null), hooks=Object.create(null);
    for(const mode of modeNames){modes[mode]=0;hooks[mode]=false;}
    const partyActorInBattle=actor=>inBattleScene()&&actor?.isActor?.()&&window.$gameParty.battleMembers?.().includes(actor);
    const canWalk=p=>valid()&&!p.isInVehicle?.()&&!p.isMoveRouteForcing?.()&&!p.isTransferring?.();
    function installModes(){
        const action=window.Game_Action?.prototype, player=window.Game_Player?.prototype;
        const battlerBase=window.Game_BattlerBase?.prototype,battler=window.Game_Battler?.prototype;
        const manager=window.BattleManager;
        if(!hooks['no-ambush']&&typeof manager?.rateSurprise==='function'){
            const normal=manager.rateSurprise;
            manager.rateSurprise=function(...args){return modes['no-ambush']?0:normal.apply(this,args);};
            hooks['no-ambush']=true;
        }
        if(!hooks['double-xp']&&typeof manager?.makeRewards==='function'){
            const normal=manager.makeRewards;
            manager.makeRewards=function(...args){
                const result=normal.apply(this,args), xp=this._rewards?.exp;
                if(modes['double-xp']&&inBattleScene()&&between(xp,0,Math.floor(Number.MAX_SAFE_INTEGER/2)))this._rewards.exp=xp*2;
                return result;
            };
            hooks['double-xp']=true;
        }
        if(!hooks['free-skills']&&typeof battlerBase?.skillMpCost==='function'&&typeof battlerBase?.skillTpCost==='function'){
            for(const method of ['skillMpCost','skillTpCost']){
                const normal=battlerBase[method];
                battlerBase[method]=function(...args){return modes['free-skills']&&partyActorInBattle(this)?0:normal.apply(this,args);};
            }
            hooks['free-skills']=true;
        }
        if(!hooks['keep-items']&&typeof battler?.consumeItem==='function'){
            const normal=battler.consumeItem;
            battler.consumeItem=function(...args){if(!(modes['keep-items']&&partyActorInBattle(this)))return normal.apply(this,args);};
            hooks['keep-items']=true;
        }
        if(!hooks.guard&&typeof action?.executeHpDamage==='function'){
            const base=action.executeHpDamage;
            action.executeHpDamage=function(target,value){
                if(modes.guard&&value>0&&window.Scene_Battle&&window.SceneManager?._scene instanceof window.Scene_Battle
                    &&target?.isActor?.()&&window.$gameParty?.battleMembers?.().includes(target))value=0;
                else if((modes['one-hit']||modes['strong-hits'])&&between(value,1,Number.MAX_SAFE_INTEGER)
                    &&target?.isEnemy?.()&&window.$gameTroop?.members?.().includes(target)
                    &&partyActorInBattle(this.subject?.())){
                    if(modes['one-hit']&&between(target.hp,1,Number.MAX_SAFE_INTEGER))value=Math.max(value,target.hp);
                    else if(modes['strong-hits']&&value<=Math.floor(Number.MAX_SAFE_INTEGER/2))value*=2;
                }
                return base.call(this,target,value);
            };
            hooks.guard=true;hooks['strong-hits']=true;hooks['one-hit']=true;
        }
        if(!hooks.encounters&&typeof player?.executeEncounter==='function'&&typeof player?.updateEncounterCount==='function'){
            const run=player.executeEncounter,tick=player.updateEncounterCount;
            player.executeEncounter=function(...args){return modes.encounters&&canWalk(this)?false:run.apply(this,args);};
            player.updateEncounterCount=function(...args){if(!(modes.encounters&&canWalk(this)))return tick.apply(this,args);};
            hooks.encounters=true;
        }
        if(!hooks.speed&&typeof player?.distancePerFrame==='function'){
            const distance=player.distancePerFrame;
            player.distancePerFrame=function(...args){
                const normal=distance.apply(this,args);
                return modes.speed&&canWalk(this)&&Number.isFinite(normal)&&normal>0&&normal<=0.2?normal*(modes.speed===1?1.25:1.5):normal;
            };
            hooks.speed=true;
        }
    }
    const rows=(table,predicate)=>{
        const result=[];
        if(Array.isArray(table))for(const e of table.slice(0,200001)){
            if(result.length>=550)break;
            if(e&&legalId(e.id)&&clean(e.name)&&predicate(e))result.push([e.id,clean(e.name)]);
        }
        return result;
    };
    function flag(kind,id){
        const sw=kind==='switch', names=sw?window.$dataSystem?.switches:window.$dataSystem?.variables;
        const object=sw?window.$gameSwitches:window.$gameVariables;
        if(!legalId(id)||!Array.isArray(names)||!clean(names[id])||typeof object?.value!=='function'||typeof object?.setValue!=='function')return null;
        if(!sw&&typeof names[id]==='string'&&names[id].startsWith('@padport-rel/'))return null;
        const raw=object.value(id);
        return sw&&typeof raw==='boolean'?{object,name:clean(names[id]),value:raw?1:0}:
            !sw&&between(raw,-1000000,1000000)?{object,name:clean(names[id]),value:raw}:null;
    }
    const relationshipTypes=new Set(['love','friendship','trust','hate','respect']);
    const perVariables=new WeakMap();
    function relationships(){
        if(!valid()&&battleState()!=='ready')return [];
        const names=window.$dataSystem?.variables, actors=window.$dataActors, vars=window.$gameVariables;
        if(!Array.isArray(names)||!Array.isArray(actors)||typeof vars?.value!=='function'||typeof vars.setValue!=='function')return [];
        const entries=[], keys=new Set(), duplicates=new Set();
        // Explicit project annotations only: @padport-rel/actorId/kind/min/max. Never guess from a variable name.
        for(let id=1;id<Math.min(names.length,200001)&&entries.length<550;id++){
            const raw=names[id];if(typeof raw!=='string'||raw.length>96)continue;
            const annotation=/^@padport-rel\/([1-9][0-9]{0,5})\/([a-z]+)\/(-?[0-9]{1,7})\/(-?[0-9]{1,7})$/.exec(raw);
            if(!annotation)continue;
            const actorId=Number(annotation[1]),kind=annotation[2],min=Number(annotation[3]),max=Number(annotation[4]);
            const actor=actors[actorId];if(!legalId(actorId)||actor?.id!==actorId||!clean(actor.name)||!relationshipTypes.has(kind)||!between(min,-1000000,1000000)||!between(max,min+1,1000000))continue;
            const key=actorId+':'+kind;if(keys.has(key))duplicates.add(key);keys.add(key);
            const value=vars.value(id);if(!between(value,min,max))continue;
            entries.push({id,actorId,name:clean(actor.name),kind,min,max,value,...(art('actor',actorId)||{})});
        }
        const out=entries.filter(r=>!duplicates.has(r.actorId+':'+r.kind));
        if(!perVariables.has(vars))perVariables.set(vars,{original:new Map(),pinned:new Map(),wrapped:false});
        const state=perVariables.get(vars);
        for(const r of out){if(!state.original.has(r.id))state.original.set(r.id,r.value);r.original=state.original.get(r.id);r.pinned=state.pinned.has(r.id);}
        return out;
    }
    function setRelationship(verb,id,value,expected){
        if(!valid())return blockedState();
        const row=relationships().find(r=>r.id===id),vars=window.$gameVariables,state=perVariables.get(vars);
        if(!row||!state||row.value!==expected)return 'unavailable';
        if(verb==='pin-relationship'){
            if(value!==0&&value!==1)return 'unavailable';
            if(row.pinned===(value===1))return 'unchanged';
            if(value===0){state.pinned.delete(id);return 'done';}
            if(!state.wrapped){
                const original=vars.setValue;
                const own=Object.getOwnPropertyDescriptor(vars,'setValue');if(own&&!own.configurable)return 'unavailable';
                Object.defineProperty(vars,'setValue',{configurable:true,writable:true,enumerable:false,
                    value:function(k,v){const key=typeof k==='string'&&/^[0-9]+$/.test(k)?Number(k):k;return original.call(this,k,this===vars&&state.pinned.has(key)?state.pinned.get(key):v);}});
                state.wrapped=true;
            }
            state.pinned.set(id,row.value);return 'done';
        }
        if(!between(value,row.min,row.max))return 'unavailable';
        if(value===row.value)return 'unchanged';
        if(row.pinned)state.pinned.set(id,value);
        try{vars.setValue(id,value);}catch(error){if(row.pinned)state.pinned.set(id,row.value);throw error;}
        const done=vars.value(id)===value;
        if(!done&&row.pinned)state.pinned.set(id,row.value);
        return done?'done':'unavailable';
    }
    function goldRange(party){
        if(typeof party.gainGold!=='function'||typeof party.gold!=='function'||typeof party.maxGold!=='function')return null;
        const before=party.gold(),max=party.maxGold();
        return Number.isSafeInteger(before)&&Number.isSafeInteger(max)&&before>=0&&max>=before?[before,max]:null;
    }
    function art(kind,id){
        if(!supported()||!legalId(id))return null;
        if(kind==='actor'){
            if(!isScene('Scene_Map')&&!inBattleScene())return null;
            const actors=window.$gameParty?.members?.(), actor=Array.isArray(actors)?actors.find(a=>a?.actorId?.()===id):null;
            const db=window.$dataActors?.[id];if(!actor&&db?.id!==id)return null;
            const name=actor?.faceName?.()||db?.faceName;
            const index=actor?.faceIndex?.()??db?.faceIndex;
            return typeof name==='string'&&name.length>0&&name.length<=256&&between(index,0,7)?{face:name,faceIndex:index}:null;
        }
        if(!['item','weapon','armor','skill','state'].includes(kind))return null;
        const row=tables()[kind]?.[id];
        if(row?.id!==id||!between(row.iconIndex,1,65535))return null;
        return {iconIndex:row.iconIndex};
    }
    function status(){
        const party=window.$gameParty, inBattle=inBattleScene();
        if(!supported()||!party||!(isScene('Scene_Map')||inBattle))return null;
        const members=(inBattle?party.battleMembers?.():party.members?.());
        if(!Array.isArray(members)||members.length<1||members.length>32)return null;
        const meters=['hp','mp','tp'].map((stat,index)=>{
            let value=0,max=0;
            for(const actor of members){
                const m=[()=>actor.mhp,()=>actor.mmp,()=>actor.maxTp?.()][index]();
                const v=actor[stat];if(!between(v,0,Number.MAX_SAFE_INTEGER)||!between(m,v,Number.MAX_SAFE_INTEGER))return null;
                value+=v;max+=m;
            }
            return [value,max];
        });
        return {meters};
    }
    const NPC_PARAMS=8;
    // Non-playable characters: actors in the game database that are not in the party.
    // Stats come from the live actor when the game has one, otherwise from the database.
    function npcList(){
        if(!valid()&&battleState()!=='ready')return [];
        const actors=window.$dataActors, classes=window.$dataClasses;
        if(!Array.isArray(actors))return [];
        const party=Array.isArray(window.$gameParty?.members?.())?window.$gameParty.members():[];
        const inParty=new Set(party.map(a=>a?.actorId?.()).filter(legalId));
        const out=[];
        for(let id=1;id<Math.min(actors.length,200001)&&out.length<200;id++){
            const db=actors[id];
            if(!legalId(id)||!db||db.id!==id||!clean(db.name)||inParty.has(id))continue;
            const live=window.$gameActors?._data?.[id];
            const level=live&&between(live.level,1,9999)?live.level:1;
            const params=[];
            for(let i=0;i<NPC_PARAMS;i++){
                const value=live&&typeof live.param==='function'?live.param(i):(Array.isArray(db.params)?db.params[i]:undefined);
                params.push(between(value,0,999999)?value:0);
            }
            out.push([id,clean(db.name),level,params,clean(classes?.[db.classId]?.name||'')]);
        }
        return out;
    }
    function list(kind){
        if(kind==='modes'){
            if(!valid()&&battleState()!=='ready')return blockedState();
            installModes();return modeNames.map(k=>hooks[k]?modes[k]:-1);
        }
        if(!valid())return blockedState();
        if(kind==='gold')return goldRange(window.$gameParty)||[];
        if(kind==='npc')return npcList();
        const raw=tables();
        if(kind==='actor')return window.$gameParty.members().slice(0,32).flatMap(a=>{
            const id=a?.actorId?.(), name=clean(a?.name?.());return legalId(id)&&name?[[id,name,between(a.level,1,9999)?a.level:0]]:[];
        });
        if(kind==='switch'||kind==='variable'){
            const names=kind==='switch'?window.$dataSystem?.switches:window.$dataSystem?.variables;
            const result=[];
            for(let id=1;id<Math.min(names?.length||0,200001)&&result.length<550;id++){
                const entry=flag(kind,id);if(entry)result.push([id,entry.name,entry.value]);
            }
            return result;
        }
        if(kind==='item')return rows(raw.item,e=>e.itypeId!==2);
        if(kind==='state')return rows(raw.state,e=>e.id!==1);
        if(kind==='weapon'||kind==='armor'||kind==='skill')return rows(raw[kind],()=>true);
        return [];
    }
    function apply(action,id,actorId,value,expected){
        try {
            if(action==='reset-modes'){
                if(!supported())return 'unavailable';
                for(const mode of modeNames)modes[mode]=0;
                const relations=perVariables.get(window.$gameVariables);if(relations)relations.pinned.clear();
                return 'modes-reset';
            }
            if(action==='relationship'||action==='pin-relationship')return setRelationship(action,id,value,expected);
            const sessionAction=Object.prototype.hasOwnProperty.call(MODE_OPTS,action);
            const battle=(action==='recover'||sessionAction)&&battleState()==='ready'?window.SceneManager._scene:null;
            if(!battle&&!valid())return blockedState();
            const party=window.$gameParty;
            if(action==='recover') {
                const members=battle?party.battleMembers?.():party.members();
                if(!Array.isArray(members)||!members.length||members.length>32||!members.every(a=>
                    a?.isActor?.()&&typeof a.recoverAll==='function'&&typeof a.setTp==='function'
                    &&typeof a.maxTp==='function'&&Number.isFinite(a.maxTp())&&a.maxTp()>=0))return 'unavailable';
                for(const actor of members){
                    actor.recoverAll();
                    actor.setTp(actor.maxTp());
                }
                // Stock MV draws values into the window; MZ gauges read their battler every frame.
                try {battle?.refreshStatus?.();} catch (_) {/* Presentation hooks must not turn a completed refill into an error. */}
                return members.every(a=>a.hp===a.mhp&&a.mp===a.mmp&&a.tp===a.maxTp())?'done':'unavailable';
            }
            if(action==='gold'||action==='max-gold'){
                const range=goldRange(party);
                if(!range)return 'unavailable';
                const [before,max]=range,requested=action==='max-gold'?max-before:value===undefined?1000:value;
                if(action==='gold'&&!between(requested,1,Number.MAX_SAFE_INTEGER))return 'unavailable';
                if(before===max)return 'max';
                const target=before+Math.min(requested,max-before);
                party.gainGold(target-before);
                return party.gold()===target?'done':'unavailable';
            }
            if(sessionAction){
                installModes();if(!hooks[action]||!between(value,0,MODE_OPTS[action]))return 'unavailable';
                if(modes[action]===value)return 'unchanged';
                modes[action]=value;return 'done';
            }
            if(!legalId(id))return 'unavailable';
            if(action==='switch'||action==='variable'){
                const entry=flag(action,id),sw=action==='switch';
                if(!entry||entry.value!==expected||!between(value,sw?0:-1000000,sw?1:1000000))return 'unavailable';
                if(entry.value===value)return 'unchanged';
                entry.object.setValue(id,sw?value===1:value);
                return flag(action,id)?.value===value?'done':'unchanged';
            }
            if(['item','weapon','armor'].includes(action)){
                const item=tables()[action]?.[id], qty=value===undefined?1:value;
                if(!between(qty,1,99)||!item||item.id!==id||!clean(item.name)||(action==='item'&&item.itypeId===2)||!party.gainItem||!party.numItems)return 'unavailable';
                const before=party.numItems(item);party.gainItem(item,qty,false);
                return party.numItems(item)>before?'done':'unchanged';
            }
            if(action==='npc-stat'){
                const npcId=id, index=actorId, wanted=Number(value);
                const db=window.$dataActors?.[npcId];
                if(!legalId(npcId)||!db||db.id!==npcId||!between(index,0,NPC_PARAMS-1)||!between(wanted,0,999999))return 'unavailable';
                const live=window.$gameActors?._data?.[npcId];
                if(live&&typeof live.param==='function'&&typeof live.addParam==='function'){
                    const current=live.param(index);
                    if(!between(current,0,999999))return 'unavailable';
                    if(current===wanted)return 'unchanged';
                    live.addParam(index,wanted-current);
                    return live.param(index)===wanted?'done':'unavailable';
                }
                const params=Array.isArray(db.params)?db.params:null;
                if(!params||!between(params[index],0,999999))return 'unavailable';
                if(params[index]===wanted)return 'unchanged';
                params[index]=wanted;
                return params[index]===wanted?'done':'unavailable';
            }
            const actor=legalId(actorId)?party.members().find(a=>a?.actorId?.()===actorId):null;
            if(!actor)return 'unavailable';
            if(action==='learn-skill'){
                const skill=window.$dataSkills?.[id];
                if(!skill||skill.id!==id||!clean(skill.name)||typeof actor.learnSkill!=='function'||typeof actor.isLearnedSkill!=='function')return 'unavailable';
                if(actor.isLearnedSkill(id))return 'unchanged';
                actor.learnSkill(id);return actor.isLearnedSkill(id)?'done':'unavailable';
            }
            if(action==='level'||action==='max-level'){
                const level=actor.level,max=actor.maxLevel?.();
                if(!between(level,1,9999)||!between(max,level,9999)||(action==='level'&&!between(value,1,10))||typeof actor.changeLevel!=='function')return 'unavailable';
                if(level>=max)return 'unchanged';
                const target=action==='max-level'?max:Math.min(max,level+value);
                actor.changeLevel(target,false);return actor.level===target?'done':'unavailable';
            }
            if(action==='exp'){
                const before=actor.currentExp?.(),maxLevel=actor.maxLevel?.(),max=between(maxLevel,1,9999)?actor.expForLevel?.(maxLevel):null;
                if(!between(before,0,Number.MAX_SAFE_INTEGER)||!between(max,0,Number.MAX_SAFE_INTEGER)||!between(value,1,1000000)||typeof actor.changeExp!=='function')return 'unavailable';
                if(before>=max)return 'unchanged';
                actor.changeExp(Math.min(max,before+value),false);return actor.currentExp()>before?'done':'unchanged';
            }
            if(action!=='add-state'&&action!=='remove-state')return 'unavailable';
            const state=window.$dataStates?.[id];
            if(!state||id===1||state.id!==id||!clean(state.name)||actor.deathStateId?.()===id||typeof actor.isStateAffected!=='function')return 'unavailable';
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
                const code=JSON.parse(raw),[seq,type,verb,id,actor,value,expected]=code;
                if(!legalId(seq))return;
                const data=type==='list'?list(verb):type==='apply'?apply(verb,id,actor,value,expected):null;
                if(data!==null)window.PadPortHost?.cheatReply?.(JSON.stringify([seq,data]));
            } catch (_){}
        },
        apply:apply,list:list,status:status,relationships:relationships,art:art,
    });
})();
