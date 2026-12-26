/* Opt-in primitive changes in stock local single-player engine state. Never writes saves. */
;(() => {
    const supported=()=>['MV','MZ'].includes(window.__PADPORT_CONFIG__?.engine);
    const valid=()=>supported()
        && typeof window.Scene_Map==='function' && window.SceneManager?._scene instanceof window.Scene_Map
        && window.$gameMap && !window.$gameMap.isEventRunning?.() && !window.$gameMessage?.isBusy?.()
        && !window.$gamePlayer?.isTransferring?.()
        && window.$gameParty && Array.isArray(window.$gameParty.members?.()) && window.$gameParty.members().length>0;
    function recoveryBattle(){
        const scene=window.SceneManager?._scene, manager=window.BattleManager;
        return supported() && typeof window.Scene_Battle==='function' && scene instanceof window.Scene_Battle
            && window.$gameParty?.inBattle?.() && manager && !manager.isAborting?.() && !manager.isBattleEnd?.()
            && !window.SceneManager?.isSceneChanging?.() && !window.$gameMessage?.isBusy?.()
            && !window.$gameTroop?.isEventRunning?.() ? scene : null;
    }
    const legalId=id=>Number.isSafeInteger(id)&&id>0&&id<=200000;
    const between=(n,lo,hi)=>Number.isSafeInteger(n)&&n>=lo&&n<=hi;
    const clean=s=>typeof s==='string'?s.replace(/[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/g,'').trim().slice(0,64):'';
    const tables=()=>({item:window.$dataItems,weapon:window.$dataWeapons,armor:window.$dataArmors,state:window.$dataStates,skill:window.$dataSkills});
    const MODE_OPTS={guard:1,encounters:1,speed:2,'free-skills':1,'keep-items':1,'strong-hits':1,'double-xp':1,'no-ambush':1};
    const modeNames=Object.keys(MODE_OPTS), modes=Object.create(null), hooks=Object.create(null);
    for(const mode of modeNames){modes[mode]=0;hooks[mode]=false;}
    const inBattleScene=()=>typeof window.Scene_Battle==='function'
        && window.SceneManager?._scene instanceof window.Scene_Battle && window.$gameParty?.inBattle?.();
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
                else if(modes['strong-hits']&&between(value,1,Math.floor(Number.MAX_SAFE_INTEGER/2))
                    &&target?.isEnemy?.()&&window.$gameTroop?.members?.().includes(target)
                    &&partyActorInBattle(this.subject?.()))value*=2;
                return base.call(this,target,value);
            };
            hooks.guard=true;hooks['strong-hits']=true;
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
        const raw=object.value(id);
        return sw&&typeof raw==='boolean'?{object,name:clean(names[id]),value:raw?1:0}:
            !sw&&between(raw,-1000000,1000000)?{object,name:clean(names[id]),value:raw}:null;
    }
    function goldRange(party){
        if(typeof party.gainGold!=='function'||typeof party.gold!=='function'||typeof party.maxGold!=='function')return null;
        const before=party.gold(),max=party.maxGold();
        return Number.isSafeInteger(before)&&Number.isSafeInteger(max)&&before>=0&&max>=before?[before,max]:null;
    }
    function list(kind){
        if(!valid())return [];
        if(kind==='gold')return goldRange(window.$gameParty)||[];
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
        if(kind==='modes'){
            installModes();return modeNames.map(k=>hooks[k]?modes[k]:-1);
        }
        if(kind==='item')return rows(raw.item,e=>e.itypeId!==2);
        if(kind==='state')return rows(raw.state,e=>e.id!==1);
        if(kind==='weapon'||kind==='armor'||kind==='skill')return rows(raw[kind],()=>true);
        return [];
    }
    function apply(action,id,actorId,value,expected){
        try {
            const battle=action==='recover'?recoveryBattle():null;
            if(!battle&&!valid())return 'unavailable';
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
                battle?.refreshStatus?.();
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
            if(Object.prototype.hasOwnProperty.call(MODE_OPTS,action)){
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
        apply:apply,list:list,
    });
})();
