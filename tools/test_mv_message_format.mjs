import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {test} from 'node:test';
const hook=fs.readFileSync(new URL('../app/src/main/assets/dialogue-hook.js',import.meta.url),'utf8');
const next=()=>new Promise(r=>setImmediate(r));
function setup(raw,{engine='MV',plugin=false,width=490,height=120,translate,now=()=>0,scroll=false}={}){
    const draw=[],waits=[],names=[],requests=[];
    class Window_Message {
        constructor(){this.contents={width,height,context:{direction:'inherit'},drawText:(s,x,y,w,h,align)=>draw.push({s,x,y,w,h,align,dir:this.contents.context.direction})};}
        textWidth(s){return s.length*8;}lineHeight(){return 30;}
        updateWait(){return false;}
        convertEscapeCharacters(s){
            const convert=t=>t.replace(/\\N\[(\d+)\]/gi,(_,n)=>n==='3'?'Tutor':'Sam');
            if(plugin){s=s.replace(/<WordWrap>|\n/g,'').replace(/\\n<(.*?)>/gi,(_,name)=>{names.push(convert(name));return '';});}
            return convert(s).replace(/\\/g,'\x1b');
        }
        startMessage(){
            if(engine==='MZ'){this._textState=this.createTextState(ctx.$gameMessage.allText());return;}
            this._textState={text:this.convertEscapeCharacters(ctx.$gameMessage.allText()),index:0,left:168,y:0,height:30};
        }
        createTextState(s){return {text:s};}
        processNormalCharacter(state){state.index++;}
        run(){const state=this._textState;while(state.index<state.text.length){
            if(state.text[state.index]==='\x1b'){waits.push(state.text[++state.index]);state.index++;}
            else if(state.text[state.index]==='\n'){state.index++;state.y+=30;}
            else this.processNormalCharacter(state);
        }}
    }
    if(plugin)Window_Message.prototype.convertNameBox=function(){};
    const ctx={Window_Message,__PADPORT_CONFIG__:{engine},$gameMessage:{hasText:()=>true,allText:()=>raw,scrollMode:()=>scroll},ImageManager:{faceWidth:144}};
    ctx.window=ctx;vm.runInNewContext(hook,ctx);
    const translations={Thanks:'شكراً',', we should leave.':'علينا المغادرة.', 'Wait at the gate!':'انتظر عند البوابة!', 'Plain text.':'نص بسيط.'};
    ctx.PadPortDialoguePrototype.install({now,translate:async source=>{requests.push(source);return translate ? translate(source) : translations[source]??null;}});
    return {win:new Window_Message(),game:ctx.$gameMessage,draw,waits,names,requests};
}
const formatted='<WordWrap>\\n<\\N[3]>Thanks \\N[1], we should leave.\\.\\. \n<WordWrap>Wait at the gate!';
test('MV Yanfly-style name plate, actor names and native waits; render only shaped text, original game queue intact',async()=>{
    const f=setup(formatted,{plugin:true});assert.equal(f.win.updateWait(),true);await next();f.win.startMessage();f.win.run();
    assert.deepEqual(f.names,['Tutor']);assert.deepEqual(f.waits,['.','.']);assert.deepEqual(f.requests,['Thanks',', we should leave.','Wait at the gate!']);
    assert.match(f.draw.map(d=>d.s).join(''),/شكراً Sam علينا المغادرة/);
    assert.ok(f.draw.every(d=>d.x===168&&d.w>0&&d.align==='right'&&d.dir==='rtl'));
    assert.equal(f.win.contents.context.direction,'inherit');assert.equal(f.game.allText(),formatted);
});
test('MV unsupported controls and foreign namebox remain on native renderer',async()=>{
    for(const s of ['Plain text. \\C[4]','\\n<\\N[3]>Plain text.','Plain text. \\! <Custom>']){
        const f=setup(s);assert.equal(f.win.updateWait(),false);await next();f.win.startMessage();f.win.run();assert.deepEqual(f.requests,[]);assert.deepEqual(f.draw,[]);
    }
});
test('MV too narrow falls back to original conversion without drawing an overlay',async()=>{
    const f=setup(formatted,{plugin:true,width:200,height:30});f.win.updateWait();await next();f.win.startMessage();
    assert.match(f.win._textState.text,/Thanks Sam/);assert.equal(f.game.allText(),formatted);
});
for(const engine of ['MV','MZ'])test(`${engine} plain text still renders Arabic and leaves the original queue unchanged`,async()=>{
    const f=setup('Plain text.',{engine});assert.equal(f.win.updateWait(),true);await next();f.win.startMessage();
    assert.equal(f.win._textState.text,'نص بسيط.');assert.equal(f.game.allText(),'Plain text.');
});

for(const engine of ['MV','MZ'])test(`${engine} a busy reply leaves native text but does not blacklist this line`,async()=>{
    let clock=0,attempt=0;
    const f=setup('Plain text.',{engine,now:()=>clock,translate:()=>++attempt===1?null:'نص بسيط.'});
    assert.equal(f.win.updateWait(),true);await next();f.win.startMessage();
    assert.equal(f.win._textState.text,'Plain text.');
    f.win._textState=null;
    assert.equal(f.win.updateWait(),false);assert.equal(attempt,1);
    clock=4000;
    assert.equal(f.win.updateWait(),true);await next();f.win.startMessage();
    assert.equal(f.win._textState.text,'نص بسيط.');assert.equal(attempt,2);
});
test('a good translation that arrives late does not rewrite the current English box',async()=>{
    let clock=0,finish;
    const f=setup('Plain text.',{engine:'MZ',now:()=>clock,translate:()=>new Promise(r=>{finish=r;})});
    assert.equal(f.win.updateWait(),true);await next();
    clock=2000;assert.equal(f.win.updateWait(),false);f.win.startMessage();
    finish('نص بسيط.');await next();
    assert.equal(f.win._textState.text,'Plain text.');
    f.win._textState=null;f.win.startMessage();assert.equal(f.win._textState.text,'نص بسيط.');
});
test('English with Arabic punctuation is sent for translation while already Arabic lines are preserved',async()=>{
    const f=setup('Wait at the gate؟\nنص بسيط.',{translate:s=>s==='Wait at the gate؟'?'انتظر عند البوابة؟':null});
    f.win.updateWait();await next();f.win.startMessage();
    assert.deepEqual(f.requests,['Wait at the gate؟']);assert.equal(f.win._textState.text,'انتظر عند البوابة؟\nنص بسيط.');
});
test('stock scrolling content is not captured by the normal dialogue hook',async()=>{
    const f=setup('Plain text.',{engine:'MZ',scroll:true});
    assert.equal(f.win.updateWait(),false);await next();assert.deepEqual(f.requests,[]);
});
