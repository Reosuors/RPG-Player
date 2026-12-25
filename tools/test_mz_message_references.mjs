import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';

const code=readFileSync(new URL('../app/src/main/assets/dialogue-hook.js',import.meta.url),'utf8');
const flush=()=>new Promise(r=>setImmediate(r));
const arabic='ذكّرنا بالرحلة.';
function setup(raw,{actor='Robin',party='Mina',width=816,hasFace=true,rows=4,translate,now=()=>0,maxWaitMs=420}={}) {
    const sent=[];
    class Window_Message {
        constructor(){this.innerWidth=width;this.contents={width,height:36*rows};this.y=-1;}
        textWidth(s){return 8*s.length;}
        lineHeight(){return 36;}
        updateWait(){return false;}
        startMessage(){
            this._textState=this.createTextState(w.$gameMessage.allText(),0,0,0);
            this.y=w.$gameMessage.positionType()===0?0:240;
        }
        createTextState(text){
            const rtl=/[\u0600-\u06ff]/.test(text);
            const resolved=text.replace(/\\/g,'\x1b').replace(/\x1bN\[(\d+)\]/gi,()=>actor)
                .replace(/\x1bP\[(\d+)\]/gi,()=>party);
            return {text:resolved,rtl,index:0};
        }
    }
    const w={Window_Message,__PADPORT_CONFIG__:{engine:'MZ'},ImageManager:{faceWidth:144},$gameMessage:{
        faceName:()=>hasFace?'Portrait':'',positionType:()=>0,hasText:()=>true,scrollMode:()=>false,allText:()=>raw}};
    runInNewContext(code,{window:w});
    w.PadPortDialoguePrototype.install({now,maxWaitMs,translate:async text=>{sent.push(text);return translate?translate(text):arabic;}});
    return {win:new Window_Message(), sent, raw:()=>w.$gameMessage.allText(), rename:newName=>{actor=newName;}};
}
async function open(f){assert.equal(f.win.updateWait(),true);await flush();f.win.startMessage();assert.equal(f.win.y,0);}

test('MZ top portrait dialogue renders Arabic around native actor and party names without translating controls',async()=>{
    const original='\\N[3], remember the journey.\\!\n\\C[2]\\P[1] showed the way.\\C[0]';
    const f=setup(original);await open(f);
    assert.deepEqual(f.sent,[', remember the journey.','showed the way.']);
    assert.deepEqual(f.win._textState,{text:`Robin ${arabic}\x1b!\n\x1bC[2]Mina ${arabic}\x1bC[0]`,rtl:true,index:0});
    assert.equal(f.raw(),original);
});

test('MZ real resolved name controls whether the Arabic will fit beside the portrait',async()=>{
    const raw='\\N[3] We left quickly.';const actor='VeryLongActorName'.repeat(4);
    const f=setup(raw,{actor,width:400});await open(f);
    assert.equal(f.win._textState.text,`${actor} We left quickly.`);assert.equal(f.win._textState.rtl,false);
});

test('MZ unexpected converted controls, unknown raw controls and overflowing content stay native',async()=>{
    for(const [raw,options] of [
        ['\\N[3] Go outside.',{actor:'Actor\x1bI[2]'}],
        ['\\N[3] Go outside.',{actor:'Actor\x1b!'}],
        ['\\N[3] Go outside. \\I[2]',{}],
        ['\\V[2] Go outside.',{}],
        ['\\N[3] Go outside.\\G',{}],
        ['\\N[3] Go outside.\\!',{width:210}],
    ]){
        const f=setup(raw,options);await open(f);assert.equal(f.win._textState.rtl,false);assert.equal(f.raw(),raw);
    }
});


test('MZ cached translation resolves actor again in a different save or scene',async()=>{
    const f=setup('\\N[3] showed the way.');await open(f);
    assert.equal(f.win._textState.text,`Robin ${arabic}`);
    f.rename('Avery');f.win.startMessage();
    assert.equal(f.win._textState.text,`Avery ${arabic}`);
    assert.deepEqual(f.sent,['showed the way.']);
});


test('MZ wraps plain translated words after native name expansion if they fit the remaining portrait rows',async()=>{
    const raw='\\N[3] Keep following the road.';
    const f=setup(raw,{width:300,actor:'Robin Alexander',rows:4,translate:()=> 'واصل السير على الطريق القديم.'});
    await open(f);assert.equal(f.win._textState.rtl,true);
    const lines=f.win._textState.text.split('\n');
    assert.ok(lines.length>1&&lines.length<=4);
    assert.ok(lines.every(row=>f.win.textWidth(row)<=116));
    assert.equal(lines.join(' '),'Robin Alexander واصل السير على الطريق القديم.');
    assert.equal(f.raw(),raw);
});

test('MZ never inserts translated pages, wraps a styled box, or rewrites an open box after the maximum delay',async()=>{
    const raw='\\N[3] Keep following the road.';
    for(const [source,rows] of [[raw,1],[raw+'\\!',4]]){
        const f=setup(source,{width:276,actor:'Robin Alexander',rows,translate:()=> 'واصل السير على الطريق القديم.'});
        await open(f);assert.equal(f.win._textState.rtl,false);
    }
    let clock=0, finish;
    const f=setup('First passage.\nSecond passage.',{now:()=>clock,translate:s=>s==='First passage.'?arabic:new Promise(r=>{finish=r;})});
    f.win.updateWait();await flush();assert.ok(finish);
    clock=671;assert.equal(f.win.updateWait(),false);f.win.startMessage();
    finish(arabic);await flush();assert.equal(f.win._textState.rtl,false);
    f.win.startMessage();assert.equal(f.win._textState.rtl,true);
});
