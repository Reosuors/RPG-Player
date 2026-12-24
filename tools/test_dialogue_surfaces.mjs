import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
function fixture(engine){
 class Window_ChoiceList {
   start(){this.count=(this.count||0)+1;[0,1].forEach(i=>this.drawItem(i));}
   drawItem(i){drawn[i]=options[i];} commandName(i){return options[i];}
   drawText(s,x,y,w,a){assert.equal(a,'right');drawn[y]=s;}
   maxChoiceWidth(){return 100;} itemPadding(){return 8;}
   itemLineRect(i){return {x:0,y:i,width:this.maxChoiceWidth()-16};} itemRectForText(i){return this.itemLineRect(i);} textWidth(s){return s.length*9;}
 }
 class Window_Message {
   constructor(){this[engine==='MV'?'_choiceWindow':'_choiceListWindow']=choice;}
   startInput(){choice.start();return true;} updateWait(){return false;}
 }
 const choice=new Window_ChoiceList(), options=['Go upstairs','Talk to the guide'], drawn=[];
 const w={Window_Message,Window_ChoiceList,$gameMessage:{choices:()=>options,isChoice:()=>true},SceneManager:{_scene:{}}};
 runInNewContext(readFileSync(new URL('../app/src/main/assets/dialogue-choices.js',import.meta.url),'utf8'),{window:w,setTimeout,clearTimeout});
 return {w,m:new Window_Message(),choice,options,drawn};
}
for(const engine of ['MV','MZ'])test(`${engine} choices translate labels only, with first-frame layout and intact indices`,async()=>{
 const f=fixture(engine);f.w.PadPortDialogueChoices.install({lookup:s=>s.includes('upstairs')?'اصعد الدرج':null,translate:async()=> 'تكلّم مع المرشد'});
 assert.equal(f.m.startInput(),true);assert.equal(f.m.updateWait(),true);
 await new Promise(r=>setImmediate(r));
 assert.equal(f.m.updateWait(),false);assert.equal(f.choice.count,1);
 assert.ok(f.choice.maxChoiceWidth()>100);assert.deepEqual(f.drawn,['اصعد الدرج','تكلّم مع المرشد']);assert.deepEqual(f.options,['Go upstairs','Talk to the guide']);
});
test('late choice translations do not change active labels',async()=>{
 const f=fixture('MZ');let finish;
 f.w.PadPortDialogueChoices.install({timeoutMs:10,translate:()=>new Promise(r=>{finish=r;})});
 f.m.startInput();await new Promise(r=>setTimeout(r,30));finish('اصعد الدرج');await new Promise(r=>setImmediate(r));
 assert.equal(f.choice.count,1);assert.deepEqual(f.drawn,f.options);
});
test('stock display preserves gameplay fields, branch symbols and system message placeholders',()=>{
 class Window_Base {textWidth(s){return s.length*9;}drawText(s){this.drawn=s;}drawItemName(item,x,y,w){this.drawText(item.name,x,y,w);}}
 class Window_MenuCommand extends Window_Base {commandName(){return 'Inventory';}commandSymbol(){return 'item';}drawItem(){this.drawText(this.commandName(),0,0,300);}}
 const TextManager={message:n=>n===1?'%1 found %2.':'%1 left.'};
 const w={Window_Base,Window_MenuCommand,TextManager};const dictionary={'Potion':'جرعة','Inventory':'الأغراض','%1 found %2.':'وجد %1 عنصر %2.','%1 left.':'غادر.'};
 runInNewContext(readFileSync(new URL('../app/src/main/assets/dialogue-display.js',import.meta.url),'utf8'),{window:w});
 w.PadPortDialogueDisplay.install({dictionary:()=>dictionary});
 const m=new Window_MenuCommand();m.drawItem();assert.equal(m.drawn,'الأغراض');assert.equal(m.commandSymbol(),'item');assert.equal(m.commandName(),'Inventory');
 const item={id:9,name:'Potion'};m.drawItemName(item,0,0,300);assert.equal(m.drawn,'جرعة');assert.deepEqual(item,{id:9,name:'Potion'});
 m.drawItemName(item,0,0,10);assert.equal(m.drawn,'Potion');
 assert.equal(TextManager.message(1),'وجد %1 عنصر %2.');assert.equal(TextManager.message(2),'%1 left.');
});
