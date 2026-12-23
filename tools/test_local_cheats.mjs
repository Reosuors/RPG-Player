import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
import assert from 'node:assert/strict';
const source=readFileSync(new URL('../app/src/main/assets/local-cheats.js',import.meta.url),'utf8');
function setup(engine='MZ'){
  class Scene_Map {}
  let gold=70,current=5,busy=false,reported=[];
  const w={__PADPORT_CONFIG__:{engine}, Scene_Map, SceneManager:{_scene:new Scene_Map},$gameMap:{isEventRunning:()=>busy},
    $gameParty:{members:()=>[{recoverAll:()=>{current=100;}}],gold:()=>gold,maxGold:()=>1050,gainGold:value=>{gold+=value;}},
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
  const f=setup();assert.equal(f.apply('teleport'),'unavailable'); f.busy();assert.equal(f.apply('gold'),'unavailable');assert.equal(setup('RGSS').apply('recover'),'unavailable');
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
 assert.equal(JSON.stringify(api.list('actor')),'[[4,"Mira"]]');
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
