import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const script=fs.readFileSync(new URL('../prototypes/dialogue-local.js',import.meta.url),'utf8');
function make(engine='MZ',content='Hello, traveler.') {
   let line=content;
   function Win() {}
   Win.prototype.updateWait=()=>false;
   Win.prototype.createTextState=function(text){return {text,rtl:/[\u0600-\u06ff]/.test(text)}};
   Win.prototype.startMessage=function(){this.drawn=this.createTextState(context.$gameMessage.allText());};
   const context={__PADPORT_CONFIG__:{engine},Window_Message:Win,$gameMessage:{hasText:()=>true,allText:()=>line,scrollMode:()=>false}};
   context.window=context;vm.runInNewContext(script,context);
   return {context,win:new Win(), setLine(value){line=value;}};
}
let runtime=make();
let now=0,lookups=0,mode=true;
const translated='مرحباً أيها المسافر.';
const controller=runtime.context.PadPortDialoguePrototype;
assert.equal(await controller.translateBlock('  Hello\\C[2] world!\\!\nNext',async source=>{
 lookups++;return {'Hello':'مرحباً','world!':'يا عالم!','Next':'التالي'}[source];
}),'  مرحباً\\C[2] يا عالم!\\!\nالتالي');
assert.equal(lookups,3);
assert.equal(await controller.translateBlock('Hello.',async()=> 'مرحباً\\!'),null);
assert.equal(await controller.translateBlock('مرحباً',async()=>{throw Error('should not run')}),null);
assert.equal(controller.install({translate:async()=>translated,now:()=>now,enabled:()=>mode}),true);
assert.equal(runtime.win.updateWait(),true);
await new Promise(r=>setImmediate(r));
assert.equal(runtime.win.updateWait(),false);
runtime.win.startMessage();assert.equal(runtime.win.drawn.text,translated);assert.equal(runtime.win.drawn.rtl,true);
assert.equal(runtime.context.$gameMessage.allText(),'Hello, traveler.');
mode=false;runtime.win.startMessage();assert.equal(runtime.win.drawn.text,'Hello, traveler.');
const delayed=make();delayed.context.PadPortDialoguePrototype.install({translate:()=>new Promise(()=>{}),now:()=>now});
assert.equal(delayed.win.updateWait(),true);now+=200;assert.equal(delayed.win.updateWait(),false);
delayed.win.startMessage();assert.equal(delayed.win.drawn.text,'Hello, traveler.');
const mv=make('MV');
const drawings=[];
mv.win.contents={width:504,height:122,drawText:(...args)=>drawings.push(args)};
mv.win.textWidth=s=>s.length*12;mv.win.lineHeight=()=>30;
mv.context.Window_Message.prototype.processNormalCharacter=function(state){state.index++;};
mv.context.Window_Message.prototype.startMessage=function(){this._textState={text:mv.context.$gameMessage.allText(),index:0,left:168,y:0,height:32};};
assert.equal(mv.context.PadPortDialoguePrototype.install({translate:async()=>translated,now:()=>now}),true);
assert.equal(mv.win.updateWait(),true);await new Promise(r=>setImmediate(r));
mv.win.startMessage();mv.win.processNormalCharacter(mv.win._textState);
assert.deepEqual(drawings[0],[translated,168,0,328,32,'right']);
assert.equal(mv.win._textState.index,translated.length);assert.equal(mv.context.$gameMessage.allText(),'Hello, traveler.');
mv.setLine('Hello\\C[2] traveler.');mv.win._textState=null;
assert.equal(mv.win.updateWait(),false);mv.win.startMessage();assert.equal(mv.win._textState.text,'Hello\\C[2] traveler.');
console.log('MZ same-window Arabic output, MV shaped line with preserved face margin, original-text fallback and bounded wait passed. Test provider only.');
