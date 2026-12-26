const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const cheat=fs.readFileSync(process.env.PADPORT_CHEAT_SOURCE||path.join(__dirname,'../app/src/main/assets/local-cheats.js'),'utf8');

function context(engine,dir) {
    const env={__PADPORT_CONFIG__:{engine},PadPortHost:{cheatReply:s=>{env.reply=JSON.parse(s);}}};
    env.window=env;
    const ctx=vm.createContext(env), run=s=>vm.runInContext(s,ctx);
    const prefix=engine==='MV'?'rpg':'rmmz';
    const stock=(file)=>fs.readFileSync(path.join(dir,`${prefix}_${file}.js`),'utf8');
    run('Number.prototype.clamp=function(min,max){return Math.min(Math.max(this,min),max)};');
    if(engine==='MV')run('Array.prototype.contains=function(item){return this.indexOf(item)>=0};');
    run(`function Scene_Map(){}; function Scene_Battle(){}; var BattleManager={_phase:'input'};
        var SceneManager={_scene:new Scene_Battle(),isSceneChanging:()=>false};
        var $gameMessage={isBusy:()=>false}; var $gameTroop={isEventRunning:()=>false};
        var $gameMap={isEventRunning:()=>false};`);
    if(dir){
        run(stock('objects'));
        const method=(file,name)=>{
            const src=stock(file), at=src.indexOf(`${name} = function(`), end=src.indexOf('\n};',at);
            assert.ok(at>=0&&end>=0,name); run(src.slice(at,end+3));
        };
        method('managers','BattleManager.isAborting');method('managers','BattleManager.isBattleEnd');
        method('managers','BattleManager.makeRewards');method('managers','BattleManager.rateSurprise');
        method('managers','BattleManager.onEncounter');
        if(engine==='MV'){
            run('function Window_BattleStatus(){}');
            method('scenes','Scene_Battle.prototype.refreshStatus');
            method('windows','Window_BattleStatus.prototype.drawGaugeAreaWithTp');
        }else{
            run('function Sprite_Gauge(){}');
            method('sprites','Sprite_Gauge.prototype.currentValue');
            method('sprites','Sprite_Gauge.prototype.currentMaxValue');
        }
        run(`function actor(cap){
            const a=Object.create(Game_Actor.prototype);
            return Object.assign(a,{_hp:8,_mp:3,_tp:9,_states:[2],_stateTurns:{},_hidden:false,
                param:i=>i===0?150:36, maxTp:cap===100?Game_BattlerBase.prototype.maxTp:()=>cap,
                stateResistSet:()=>[],refresh:Game_BattlerBase.prototype.refresh});
        }
        var active=actor(100), ally=actor(63), bench=actor(100), enemy=actor(100);
        var $gameParty=Object.assign(Object.create(Game_Party.prototype),{_inBattle:true,
            allMembers:()=>[active,ally,bench],maxBattleMembers:()=>2});`);
    }else{
        run(`BattleManager.isAborting=function(){return this._phase==='aborting'};
             BattleManager.isBattleEnd=function(){return this._phase==='battleEnd'};
             function actor(cap){return {hp:8,mp:3,tp:9,mhp:150,mmp:36,_states:[2],isActor:()=>true,
               maxTp:()=>cap,recoverAll(){this._states=[];this.hp=this.mhp;this.mp=this.mmp},setTp(value){this.tp=value}};}
             var active=actor(100), ally=actor(63), bench=actor(100), enemy=actor(100);
             var $gameParty={_inBattle:true,inBattle(){return this._inBattle},battleMembers:()=>[active,ally],
               members(){return this._inBattle?this.battleMembers():[active,ally,bench]}};`);
    }
    run(cheat);
    return run;
}
function verifyBattle(engine,dir){
    const run=context(engine,dir);
    if(dir&&engine==='MV')run(`
        var seen=[];
        var status=Object.create(Window_BattleStatus.prototype);
        status.drawActorHp=a=>seen.push(a.hpRate());status.drawActorMp=a=>seen.push(a.mpRate());status.drawActorTp=a=>seen.push(a.tpRate());
        status.refresh=function(){this.drawGaugeAreaWithTp({x:0,y:0,width:330},active)};
        SceneManager._scene._statusWindow=status;
    `);
    assert.equal(run(`PadPortLocalCheats.apply('gold')`),'map-only');
    assert.equal(run(`PadPortLocalCheats.list('actor')`),'map-only');
    assert.equal(run(`PadPortLocalCheats.message('[7,"apply","recover",0,0]');JSON.stringify(reply)`),'[7,"done"]');
    assert.equal(run(`JSON.stringify([active,ally,bench,enemy].map(a=>[a.hp,a.mp,a.tp,a._states.length]))`),
        '[[150,36,100,0],[150,36,63,0],[8,3,9,1],[8,3,9,1]]');
    if(dir&&engine==='MV'){
        assert.equal(run('JSON.stringify(seen)'),'[1,1,1]');
        run('status.refresh=()=>{throw Error("broken custom status panel");};active._hp=1;');
        assert.equal(run(`PadPortLocalCheats.apply('recover')`),'done','a failed UI refresh does not misreport a successful refill');
        assert.equal(run('active.hp'),150);
    }
    if(dir&&engine==='MZ')assert.equal(run(`JSON.stringify(['hp','mp','tp'].map(type=>{
        const g=Object.assign(Object.create(Sprite_Gauge.prototype),{_statusType:type,_battler:ally});
        return [g.currentValue(),g.currentMaxValue()];
    }))`),'[[150,150],[36,36],[63,63]]');
}
test('battle refill mutates only participating actors and keeps other battle commands blocked',()=>verifyBattle('MV'));
test('battle refill rejects dialogue, battle events, scene changes, ending, inactive battle and unsupported engines',()=>{
    const cases=[["$gameMessage.isBusy=()=>true","wait-event"],["$gameTroop.isEventRunning=()=>true","wait-event"],
        ["SceneManager.isSceneChanging=()=>true","scene-changing"],["BattleManager._phase='aborting'","scene-changing"],
        ["BattleManager._phase='battleEnd'","scene-changing"],["$gameParty._inBattle=false","unavailable"],
        ["__PADPORT_CONFIG__.engine='XP'","unavailable"]];
    for(const [gate,status] of cases){
        const run=context('MZ');
        assert.equal(run(`${gate};PadPortLocalCheats.apply('recover')`),status,gate);
        assert.equal(run('JSON.stringify([active.hp,active.mp,active.tp])'),'[8,3,9]',gate);
    }
});
test('map refill works and covers the whole party; map events still block it',()=>{
    const run=context('MZ');
    assert.equal(run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;PadPortLocalCheats.apply('recover')`),'done');
    assert.equal(run('JSON.stringify([bench.hp,bench.mp,bench.tp])'),'[150,36,100]');
    assert.equal(run(`$gameMap.isEventRunning=()=>true;PadPortLocalCheats.apply('recover')`),'wait-event');
});
for(const engine of ['MV','MZ']){
    const dir=process.env[`PADPORT_STOCK_${engine}_JS`];
    test(`stock ${engine} battle objects and gauge readers use restored HP, MP and TP`,{skip:!dir},()=>verifyBattle(engine,dir));
}

function verifyGold(run){
    run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;$gameParty._gold=17;`);
    const originalMax=run('$gameParty.maxGold()');
    assert.ok(originalMax>99999);
    assert.equal(run(`PadPortLocalCheats.apply('gold',0,0,200000)`),'done');
    assert.equal(run('$gameParty.gold()'),200017);
    run('$gameParty.maxGold=()=>5000000123;');
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('gold'))`),'[200017,5000000123]');
    assert.equal(run(`PadPortLocalCheats.message('[11,"apply","gold",0,0,3000000000]');JSON.stringify(reply)`),'[11,"done"]');
    assert.equal(run('$gameParty.gold()'),3000200017);
    assert.equal(run(`PadPortLocalCheats.apply('gold',0,0,2.5)`),'unavailable');
    assert.equal(run(`PadPortLocalCheats.apply('gold',0,0,9007199254740992)`),'unavailable');
    assert.equal(run(`PadPortLocalCheats.apply('gold',0,0,0)`),'unavailable');
    assert.equal(run(`PadPortLocalCheats.apply('max-gold')`),'done');
    assert.equal(run('$gameParty.gold()'),5000000123);
    assert.equal(run(`PadPortLocalCheats.apply('max-gold')`),'max');
    run(`$gameParty._gold=17;$gameParty.maxGold=()=>53;`);
    assert.equal(run(`PadPortLocalCheats.apply('gold',0,0,220000)`),'done');
    assert.equal(run('$gameParty.gold()'),53);
}
test('gold honors large safe integer input and reads the current engine maximum at apply time',()=>{
    const run=context('MZ');
    run(`Object.assign($gameParty,{gold(){return this._gold},maxGold:()=>99999999,gainGold(amount){this._gold=Math.min(this.maxGold(),this._gold+amount)}})`);
    verifyGold(run);
});
function verifyExtras(engine,dir){
    const run=context(engine,dir);
    verifyGold(run);
    run(`var $dataSkills=[null,{id:1,name:'Fire'},null,{id:3,name:'Ice'}];
        Object.assign(active,{_actorId:7,_skills:[],_level:3,maxLevel:()=>43,expForLevel:n=>n*100,
            changeExp(amount,show){if(show)throw Error('forced messages');this._level=amount/100;}});
        var DataManager={isItem:i=>i.kind==='item'};
        var bag=4;
        $gameParty.loseItem=(item,count)=>{bag-=count};
        Object.defineProperty(active,'mcr',{value:1});Object.defineProperty(bench,'mcr',{value:1});
        var spell={mpCost:4,tpCost:7},potion={kind:'item',consumable:true};`);
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('skill'))`),'[[1,"Fire"],[3,"Ice"]]');
    assert.equal(run(`PadPortLocalCheats.apply('learn-skill',2,7)`),'unavailable');
    assert.equal(run(`PadPortLocalCheats.apply('learn-skill',3,7)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('learn-skill',3,7)`),'unchanged');
    assert.equal(run('JSON.stringify(active._skills)'),'[3]');
    assert.equal(run(`PadPortLocalCheats.apply('max-level',1,7)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('max-level',1,7)`),'unchanged');
    assert.equal(run('active.level'),43);
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('modes').slice(3,5))`),'[0,0]');
    assert.equal(run(`active.canPaySkillCost(spell)`),false);
    assert.equal(run(`PadPortLocalCheats.apply('free-skills',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('keep-items',0,0,1)`),'done');
    assert.equal(run(`active.canPaySkillCost(spell)`),false,'modes do not affect the map');
    run('active.consumeItem(potion)');assert.equal(run('bag'),3);
    run(`SceneManager._scene=new Scene_Battle();$gameParty._inBattle=true;`);
    assert.equal(run(`active.canPaySkillCost(spell)`),true);
    assert.equal(run(`bench.canPaySkillCost(spell)`),false,'bench not affected');
    assert.equal(run(`Object.create(Game_Enemy.prototype).skillTpCost(spell)`),7,'enemies still pay');
    run('active.paySkillCost(spell);active.consumeItem(potion)');
    assert.equal(run(`JSON.stringify([active.mp,active.tp,bag])`),'[3,9,3]');
    run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;`);
    assert.equal(run(`PadPortLocalCheats.apply('free-skills',0,0,0)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('keep-items',0,0,0)`),'done');
    run(`SceneManager._scene=new Scene_Battle();$gameParty._inBattle=true;active._mp=18;active.paySkillCost(spell);active.consumeItem(potion);`);
    assert.equal(run(`JSON.stringify([active.mp,active.tp,bag])`),'[14,2,2]');

    run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;
        BattleManager.ratePreemptive=()=>0;Math.random=()=>0.2;$gameParty.rateSurprise=()=>1;
        var monster={hp:100,isEnemy:()=>true,gainHp(value){this.hp+=value},onDamage:()=>{}};
        Object.assign($gameTroop,{agility:()=>20,members:()=>[monster],expTotal:()=>44,goldTotal:()=>12,makeDropItems:()=>['Potion']});
        var action=Object.assign(Object.create(Game_Action.prototype),{subject:()=>active,isDrain:()=>false,makeSuccess:()=>{},gainDrainedHp:()=>{}});
        var enemyAction=Object.assign(Object.create(action),{subject:()=>monster});
        var friend={hp:100,isActor:()=>true,isEnemy:()=>false,gainHp(value){this.hp+=value},onDamage:()=>{}};`);
    assert.equal(run(`BattleManager.onEncounter();BattleManager._surprise`),true);
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('modes').slice(5,8))`),'[0,0,0]');
    for(const mode of ['strong-hits','double-xp','no-ambush'])assert.equal(run(`PadPortLocalCheats.apply('${mode}',0,0,1)`),'done');
    assert.equal(run(`BattleManager.onEncounter();JSON.stringify([BattleManager._preemptive,BattleManager._surprise])`),'[false,false]');
    assert.equal(run(`BattleManager.makeRewards();BattleManager._rewards.exp`),44,'map calculations unchanged');
    run(`SceneManager._scene=new Scene_Battle();$gameParty._inBattle=true;`);
    assert.equal(run(`BattleManager.makeRewards();JSON.stringify(BattleManager._rewards)`),'{"gold":12,"exp":88,"items":["Potion"]}');
    assert.equal(run(`action.executeHpDamage(monster,12);monster.hp`),76);
    assert.equal(run(`action.executeHpDamage(monster,-8);monster.hp`),84,'healing unchanged');
    assert.equal(run(`enemyAction.executeHpDamage(monster,12);monster.hp`),72,'enemy damage unchanged');
    assert.equal(run(`action.executeHpDamage(friend,12);friend.hp`),88,'non-enemy damage unchanged');
    run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;`);
    for(const mode of ['strong-hits','double-xp','no-ambush'])assert.equal(run(`PadPortLocalCheats.apply('${mode}',0,0,0)`),'done');
    assert.equal(run(`BattleManager.onEncounter();BattleManager._surprise`),true);
    run(`SceneManager._scene=new Scene_Battle();$gameParty._inBattle=true;`);
    assert.equal(run(`BattleManager.makeRewards();BattleManager._rewards.exp`),44);
    assert.equal(run(`action.executeHpDamage(monster,12);monster.hp`),60);

    // In-battle controls can be reopened and applied instead of requiring a return to the map.
    assert.equal(run(`PadPortLocalCheats.list('modes').at(-1)`),0);
    assert.equal(run(`PadPortLocalCheats.apply('one-hit',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('strong-hits',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('guard',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('double-xp',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('free-skills',0,0,1)`),'done');
    assert.equal(run(`PadPortLocalCheats.apply('keep-items',0,0,1)`),'done');
    assert.equal(run(`action.executeHpDamage(monster,0);monster.hp`),60,'zero damage is not a successful hit');
    assert.equal(run(`enemyAction.executeHpDamage(monster,10);monster.hp`),50,'enemy attack is not boosted');
    assert.equal(run(`action.executeHpDamage(monster,8);monster.hp`),0,'positive party damage reaches remaining enemy HP');
    assert.equal(run(`PadPortLocalCheats.apply('recover')`),'done');
    run(`active._hp=7;active._mp=5;active._tp=3;`);
    assert.equal(run(`PadPortLocalCheats.apply('recover')`),'done','repeat refill works in an active battle');
    run(`$gameMessage.isBusy=()=>true;`);
    assert.equal(run(`PadPortLocalCheats.list('modes')`),'wait-event');
    assert.equal(run(`PadPortLocalCheats.apply('recover')`),'wait-event');
    assert.equal(run(`PadPortLocalCheats.message('[12,"apply","reset-modes",0,0]');JSON.stringify(reply)`),'[12,"modes-reset"]');
    assert.equal(run(`JSON.stringify([$gameParty.gold(),bag,active.hp,active.mp,active.tp,active.level,active._skills])`),'[53,2,150,36,100,43,[3]]');
    run(`$gameMessage.isBusy=()=>false;`);
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('modes').slice(3))`),'[0,0,0,0,0,0]');
    assert.equal(run(`monster.hp=100;action.executeHpDamage(monster,8);monster.hp`),92);
    assert.equal(run(`BattleManager.makeRewards();BattleManager._rewards.exp`),44);
    assert.equal(run(`active.paySkillCost(spell);active.consumeItem(potion);JSON.stringify([active.mp,active.tp,bag])`),'[32,93,1]');
}
for(const engine of ['MV','MZ']){
    const dir=process.env[`PADPORT_STOCK_${engine}_JS`];
    test(`stock ${engine}: custom/maximum gold, genuine actor skill/level methods, and reversible battle modes`,{skip:!dir},()=>verifyExtras(engine,dir));
}
