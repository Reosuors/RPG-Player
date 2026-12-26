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
    assert.equal(run(`PadPortLocalCheats.apply('gold')`),'unavailable');
    assert.equal(run(`PadPortLocalCheats.list('actor').length`),0);
    assert.equal(run(`PadPortLocalCheats.message('[7,"apply","recover",0,0]');JSON.stringify(reply)`),'[7,"done"]');
    assert.equal(run(`JSON.stringify([active,ally,bench,enemy].map(a=>[a.hp,a.mp,a.tp,a._states.length]))`),
        '[[150,36,100,0],[150,36,63,0],[8,3,9,1],[8,3,9,1]]');
    if(dir&&engine==='MV')assert.equal(run('JSON.stringify(seen)'),'[1,1,1]');
    if(dir&&engine==='MZ')assert.equal(run(`JSON.stringify(['hp','mp','tp'].map(type=>{
        const g=Object.assign(Object.create(Sprite_Gauge.prototype),{_statusType:type,_battler:ally});
        return [g.currentValue(),g.currentMaxValue()];
    }))`),'[[150,150],[36,36],[63,63]]');
}
test('battle refill mutates only participating actors and keeps other battle commands blocked',()=>verifyBattle('MV'));
test('battle refill rejects dialogue, battle events, scene changes, ending, inactive battle and unsupported engines',()=>{
    for(const gate of ["$gameMessage.isBusy=()=>true","$gameTroop.isEventRunning=()=>true","SceneManager.isSceneChanging=()=>true",
        "BattleManager._phase='aborting'","BattleManager._phase='battleEnd'","$gameParty._inBattle=false","__PADPORT_CONFIG__.engine='XP'"]){
        const run=context('MZ');
        assert.equal(run(`${gate};PadPortLocalCheats.apply('recover')`),'unavailable',gate);
        assert.equal(run('JSON.stringify([active.hp,active.mp,active.tp])'),'[8,3,9]',gate);
    }
});
test('map refill works and covers the whole party; map events still block it',()=>{
    const run=context('MZ');
    assert.equal(run(`SceneManager._scene=new Scene_Map();$gameParty._inBattle=false;PadPortLocalCheats.apply('recover')`),'done');
    assert.equal(run('JSON.stringify([bench.hp,bench.mp,bench.tp])'),'[150,36,100]');
    assert.equal(run(`$gameMap.isEventRunning=()=>true;PadPortLocalCheats.apply('recover')`),'unavailable');
});
for(const engine of ['MV','MZ']){
    const dir=process.env[`PADPORT_STOCK_${engine}_JS`];
    test(`stock ${engine} battle objects and gauge readers use restored HP, MP and TP`,{skip:!dir},()=>verifyBattle(engine,dir));
}
