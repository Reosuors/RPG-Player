const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const asset=require('node:path').join(__dirname,'../app/src/main/assets/stage-hint.js');
const C=(code,param='',indent=0)=>({code,indent,parameters:Array.isArray(param)?param:[param]});
const page=(list,trigger=0)=>({trigger,list,image:{characterName:'Sign'}});
function game(){
  const replies=[];const w={Scene_Map:class Scene_Map{},$gamePlayer:{x:4,y:5},$gameMap:{_mapId:2,_events:[]},$dataMap:{displayName:'Harbor',width:30,height:30,events:[]},PadPortHost:{hintReply:s=>replies.push(JSON.parse(s))}};
  w.SceneManager={_scene:new w.Scene_Map()};vm.runInNewContext(fs.readFileSync(asset,'utf8'),{window:w});
  const add=(name,pages,active,x=5,y=5)=>{const i=w.$dataMap.events.length||1;w.$dataMap.events[i]={name,pages};w.$gameMap._events[i]={_pageIndex:active,x,y};};
  return {w,add,replies,hint:()=>JSON.parse(JSON.stringify(w.PadPortStageHint.snapshot()))};
}
test('returns authored clues from the active map, never an inactive page',()=>{
  const {w,add,hint}=game();
  add('Object',[page([C(108,'Hint: Bring the ruby to the gate.'),C(0)]),page([C(108,'Hint: The villain is Lyra.'),C(0)])],0,11,5);
  assert.deepEqual(hint(),{kind:'hint',text:'Bring the ruby to the gate.',area:'Harbor'});
  w.$gameMap._events[1]._erased=true;assert.equal(hint().kind,'');
});
test('nearby signs read only safe, unbranched show-text and ambiguous hints are withheld',()=>{
  const {add,hint}=game();
  add('Signpost',[page([C(101),C(401,'Head to the harbor.'),C(0)])],0);
  assert.equal(hint().kind,'sign');
  add('Sign 2',[page([C(101),C(401,'Head to the castle.'),C(0)])],0,4,6);
  assert.equal(hint().kind,'');
  add('Sign 3',[page([C(111),C(401,'Go to the secret vault.',1),C(0)])],0,4,5);
  assert.equal(hint().kind,'');
});
test('a simple nearby transfer is an exit, not a claimed objective',()=>{
  const {add,hint}=game();
  add('Exit',[page([C(201,[0,8,1,2]),C(0)],1)],0);
  assert.deepEqual(hint(),{kind:'exit',text:'',area:'Harbor'});
  add('Another exit',[page([C(201,[0,9,1,2]),C(0)],1)],0,4,6);
  assert.equal(hint().kind,'');
});
test('on-screen stock instructions are read only after revealed, never choices or battle',()=>{
  const {w,hint}=game(), text='Bring the key to the bridge.';
  w.$gameMessage={_texts:[text],isChoice:()=>false};
  const pane=w.SceneManager._scene._messageWindow={visible:true,_textState:{text,index:1}};
  assert.equal(hint().kind,'');
  pane._textState=null;pane.pause=true;assert.equal(hint().kind,'instruction');
  w.$gameMessage.isChoice=()=>true;assert.equal(hint().kind,'');
  w.SceneManager._scene={};assert.equal(hint(),null);
});
test('transfer and autorun are not searched, and response carries only bounded allowed fields',()=>{
  const {w,add,hint,replies}=game();add('Signpost',[page([C(108,'Hint: Go back.')],3)],0);
  assert.equal(hint().kind,'');w.$gamePlayer._transferring=true;assert.equal(hint(),null);
  w.$gamePlayer._transferring=false;w.$gameMap._interpreter={_list:[C(355,'private or plugin script')]};
  w.PadPortStageHint.send('hello');w.PadPortStageHint.send('4');
  assert.deepEqual(replies,[[4,{kind:'',text:'',area:'Harbor'}]]);
});
