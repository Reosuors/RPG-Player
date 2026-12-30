import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
import assert from 'node:assert/strict';
const source=readFileSync(new URL('../app/src/main/assets/local-cheats.js',import.meta.url),'utf8');
function setup(engine='MZ'){
  class Scene_Map {}
  let gold=70,current=5,busy=false,reported=[];
  const w={__PADPORT_CONFIG__:{engine}, Scene_Map, SceneManager:{_scene:new Scene_Map},$gameMap:{isEventRunning:()=>busy},
    $gameParty:{members:()=>[{isActor:()=>true,recoverAll:()=>{current=100;},setTp:()=>{},maxTp:()=>100,hp:100,mp:100,tp:100,mhp:100,mmp:100}],gold:()=>gold,maxGold:()=>1050,gainGold:value=>{gold+=value;}},
    PadPortHost:{cheatResult:value=>reported.push(value)}};
  runInNewContext(source,{window:w});
  return {w, apply:x=>w.PadPortLocalCheats.apply(x), busy:()=>{busy=true;}, gold:()=>gold, hp:()=>current, reported};
}
for(const e of ['MV','MZ']){
 test(`${e} recovery and capped currency only modify current party`,()=>{
   const f=setup(e); assert.equal(f.apply('recover'),'done'); assert.equal(f.hp(),100);assert.equal(f.apply('gold'),'done');assert.equal(f.gold(),1050);assert.equal(f.apply('gold'),'max');
 });
}
test('rejects event scenes, unsupported engines and unknown actions',()=>{
  const f=setup();assert.equal(f.apply('teleport'),'unavailable'); f.busy();assert.equal(f.apply('gold'),'wait-event');assert.equal(setup('RGSS').apply('recover'),'unavailable');
  const g=setup();g.w.SceneManager._scene={};g.w.PadPortLocalCheats.run('recover');assert.deepEqual(g.reported,['unavailable']);assert.equal(g.hp(),5);assert.equal(f.gold(),70);
});
test('catalog grants stock items and equipment and applies/removes a selected actor state',()=>{
 const f=setup(),w=f.w,p=w.$gameParty;
 let quantity=0, applied=new Set();
 const actor={actorId:()=>4,name:()=> 'Mira',deathStateId:()=>1,isStateAffected:id=>applied.has(id),addState:id=>applied.add(id),removeState:id=>applied.delete(id)};
 p.members=()=>[actor];p.numItems=()=>quantity;p.gainItem=(item,n,includeEquipped)=>{assert.equal(includeEquipped,false);quantity+=n;};
 w.$dataItems=[null,{id:1,name:'Potion',itypeId:1},{id:2,name:'Quest Key',itypeId:2}];
 w.$dataWeapons=[null,{id:1,name:'Sword'}];w.$dataArmors=[null,{id:1,name:'Shield'}];
 w.$dataStates=[null,{id:1,name:'KO'},{id:2,name:'Poison'}];
 const api=w.PadPortLocalCheats;
 assert.equal(JSON.stringify(api.list('actor')),'[[4,"Mira",0]]');
 assert.equal(JSON.stringify(api.list('item')),'[[1,"Potion"]]');
 assert.equal(JSON.stringify(api.list('state')),'[[2,"Poison"]]');
 assert.equal(api.apply('item',2,0),'unavailable');
 assert.equal(api.apply('item',1,0),'done');assert.equal(api.apply('weapon',1,0),'done');assert.equal(api.apply('armor',1,0),'done');assert.equal(quantity,3);
 assert.equal(api.apply('add-state',1,4),'unavailable');assert.equal(api.apply('add-state',2,5),'unavailable');
 assert.equal(api.apply('add-state',2,4),'done');assert(applied.has(2));
 assert.equal(api.apply('add-state',2,4),'unchanged');
 assert.equal(api.apply('remove-state',2,4),'done');assert(!applied.has(2));
 let reply;w.PadPortHost.cheatReply=data=>{reply=JSON.parse(data);};
 api.message('[123,"list","weapon",0,0]');assert.deepEqual(reply,[123,[[1,'Sword']]]);
 api.message('[124,"apply","armor",1,0]');assert.deepEqual(reply,[124,'done']);
});

test('MV/MZ levels, EXP and named primitives are bounded and stale changes stop',()=>{
 const f=setup(),w=f.w, api=w.PadPortLocalCheats;
 let exp=40, flag=false, variable=10;
 const actor={level:2,actorId:()=>2,name:()=> 'Mira',maxLevel:()=>4,currentExp:()=>exp,expForLevel:()=>350,
   changeLevel(level,show){assert.equal(show,false);this.level=level;},changeExp(value,show){assert.equal(show,false);exp=value;}};
 w.$gameParty.members=()=>[actor];w.$dataSystem={switches:['','Sailing',''],variables:['','Number of keys','Opaque']};
 w.$gameSwitches={value:()=>flag,setValue:(id,value)=>{assert.equal(id,1);flag=value;}};
 w.$gameVariables={value:id=>id===1?variable:{opaque:true},setValue:(id,value)=>{assert.equal(id,1);variable=value;}};
 assert.equal(api.apply('level',1,2,11),'unavailable');assert.equal(api.apply('level',1,2,5),'done');assert.equal(actor.level,4);
 assert.equal(api.apply('exp',1,2,500),'done');assert.equal(exp,350);
 assert.equal(JSON.stringify(api.list('switch')),'[[1,"Sailing",0]]');
 assert.equal(JSON.stringify(api.list('variable')),'[[1,"Number of keys",10]]');
 assert.equal(api.apply('switch',1,0,1,0),'done');assert.equal(flag,true);
 assert.equal(api.apply('switch',1,0,0,0),'unavailable');assert.equal(flag,true);
 assert.equal(api.apply('variable',1,0,12,11),'unavailable');assert.equal(api.apply('variable',1,0,12,10),'done');assert.equal(variable,12);
 assert.equal(api.apply('variable',2,0,1,0),'unavailable');assert.equal(api.apply('script',1,0,1,0),'unavailable');
});
for(const engine of ['MV','MZ'])test(`${engine} session-only toggles preserve nonparty, event and healing rules`,()=>{
 const w=setup(engine).w;class Game_Player {executeEncounter(){return true;} updateEncounterCount(){this.tick=true;} distancePerFrame(){return 0.0625;}}
 class Game_Action {executeHpDamage(target,n){target.last=n;}} class Scene_Battle {}
 w.Game_Player=Game_Player;w.Game_Action=Game_Action;w.Scene_Battle=Scene_Battle;
 const api=w.PadPortLocalCheats,p=new Game_Player(),a=new Game_Action(),member={isActor:()=>true},enemy={isActor:()=>false};w.$gameParty.battleMembers=()=>[member];
 assert.equal(api.apply('speed',0,0,2),'done');assert.equal(api.apply('encounters',0,0,1),'done');assert.equal(api.apply('guard',0,0,1),'done');
 assert.equal(p.distancePerFrame(),0.09375);assert.equal(p.executeEncounter(),false);p.updateEncounterCount();assert.equal(p.tick,undefined);
 w.$gameMap.isEventRunning=()=>true;assert.equal(p.distancePerFrame(),0.0625);assert.equal(p.executeEncounter(),true);
 w.SceneManager._scene=new Scene_Battle();a.executeHpDamage(member,300);assert.equal(member.last,0);a.executeHpDamage(enemy,300);assert.equal(enemy.last,300);a.executeHpDamage(member,-200);assert.equal(member.last,-200);
});

test('non-playable characters list and edit their own stats only',()=>{
 const f=setup(),w=f.w,api=w.PadPortLocalCheats;
 const member={actorId:()=>1,name:()=>'Hero',level:3,param:i=>100+i};
 const npcLive={level:7,param:i=>50+i,addParam:(i,n)=>{npcLive.stats[i]+=n;}};
 npcLive.stats=[50,51,52,53,54,55,56,57];
 npcLive.param=i=>npcLive.stats[i];
 w.$gameParty.members=()=>[member];
 w.$dataActors=[null,{id:1,name:'Hero',classId:1,params:[1,2,3,4,5,6,7,8]},
   {id:2,name:'Innkeeper',classId:2,params:[300,20,15,12,10,9,8,7]},
   {id:3,name:'Guard',classId:2,params:[400,10,30,25,5,5,11,3]}];
 w.$dataClasses=[null,{id:1,name:'Hero'},{id:2,name:'Villager'}];
 w.$gameActors={_data:{3:npcLive}};
 const list=api.list('npc');
 assert.equal(JSON.stringify(list.map(row=>row[0])),'[2,3]');
 assert.equal(JSON.stringify(list[0]),JSON.stringify([2,'Innkeeper',1,[300,20,15,12,10,9,8,7],'Villager']));
 assert.equal(list[1][2],7);
 assert.equal(list[1][3][0],50);
 // database-backed NPC
 assert.equal(api.apply('npc-stat',2,0,999,300),'done');
 assert.equal(w.$dataActors[2].params[0],999);
 assert.equal(api.apply('npc-stat',2,0,999,999),'unchanged');
 // live NPC goes through the engine's own addParam
 assert.equal(api.apply('npc-stat',3,2,80,52),'done');
 assert.equal(npcLive.stats[2],80);
 assert.equal(api.apply('npc-stat',3,2,80,80),'unchanged');
 // party members are never in the list and never editable through it
 assert.equal(api.apply('npc-stat',1,0,2,1),'done');
 assert.equal(w.$dataActors[1].params[0],2);
 // bounds
 assert.equal(api.apply('npc-stat',2,8,10,0),'unavailable');
 assert.equal(api.apply('npc-stat',2,0,-1,0),'unavailable');
 assert.equal(api.apply('npc-stat',2,0,1000000,0),'unavailable');
 assert.equal(api.apply('npc-stat',99,0,10,0),'unavailable');
});
