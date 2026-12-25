import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';

const assets=['dialogue-hook.js','dialogue-game.js'].map(name=>readFileSync(new URL(`../app/src/main/assets/${name}`,import.meta.url),'utf8'));
const flush=()=>new Promise(r=>setImmediate(r));
const sceneLine='Open the gate.';
const arabic='افتح البوابة.';
const busyLine='Read the old inscription.';
// Synthetic copies of two distinct RPG save slots, with the same returning scene.
const slotA=JSON.stringify({scene:4,checkpoint:1});
const slotB=JSON.stringify({scene:4,checkpoint:2});

function renderer(engine, appCache, requests) {
    let now=0, work, currentSlot, raw='';
    class Window_Message {
        constructor(){this.contents={width:490,height:120,drawText(){}};}
        textWidth(s){return s.length*8;}lineHeight(){return 30;}
        updateWait(){return false;}
        createTextState(s){return {text:s};}
        convertEscapeCharacters(s){return s;}
        processNormalCharacter(state){state.index++;}
        startMessage(){this._textState=engine==='MZ' ? this.createTextState(w.$gameMessage.allText()) : {
            text:this.convertEscapeCharacters(w.$gameMessage.allText()),index:0,left:168,y:0,height:30};}
    }
    const w={setTimeout,clearTimeout,Window_Message,__PADPORT_CONFIG__:{engine},performance:{now:()=>now},
        addEventListener(event,cb){assert.equal(event,'load');this.onLoad=cb;},
        PadPortHost:{dialogueReady:()=>w.PadPortOfflineDialogue.state('ready'),translate:(id,s)=>{
            requests.push(s);
            // Match LocalDialogue.request policy: known strings are answered before checking CPU work.
            if(appCache.has(s))queueMicrotask(()=>w.PadPortOfflineDialogue.result(id,appCache.get(s)));
            else if(work)queueMicrotask(()=>w.PadPortOfflineDialogue.result(id,''));
            else work={s,id};
        }}};
    w.window=w;
    for(const code of assets)runInNewContext(code,w);
    w.onLoad();
    function load(slot){
        currentSlot=JSON.parse(slot);assert.equal(currentSlot.scene,4);
        // Mirrors MV/MZ's recreated message state on load, not their file format.
        w.$gameMessage={hasText:()=>!!raw,allText:()=>raw,scrollMode:()=>false};
        return new Window_Message();
    }
    return {load,say(s){raw=s;},step(delta){now+=delta;}, complete(value){
        assert.ok(work);const {s,id}=work;work=null;appCache.set(s,value);w.PadPortOfflineDialogue.result(id,value);
    }};
}

for(const engine of ['MV','MZ'])test(`${engine} identical scene in a second save reuses durable translation during an unrelated miss`,async()=>{
    const appCache=new Map(), requests=[];
    const first=renderer(engine,appCache,requests), a=first.load(slotA);
    first.say(sceneLine);assert.equal(a.updateWait(),true);await flush();first.complete(arabic);await flush();
    a.startMessage();assert.equal(a._textState.text,arabic);
    const fresh=renderer(engine,appCache,requests), b=fresh.load(slotB);
    fresh.say(busyLine);assert.equal(b.updateWait(),true);await flush();
    fresh.step(1000);assert.equal(b.updateWait(),false);b.startMessage();assert.equal(b._textState.text,busyLine);
    b._textState=null;fresh.say(sceneLine);assert.equal(b.updateWait(),true);await flush();b.startMessage();
    fresh.complete('اقرأ النقش القديم.');await flush();
    assert.equal(b._textState.text,arabic);assert.deepEqual(requests,[sceneLine,busyLine,sceneLine]);
});

for(const engine of ['MV','MZ'])test(`${engine} switching slots in the same renderer also reuses the native cache after transient eviction`,async()=>{
    const cache=new Map(), requests=[], game=renderer(engine,cache,requests);
    const a=game.load(slotA);
    async function play(s, translated){
        a._textState=null;game.say(s);assert.equal(a.updateWait(),true);await flush();
        game.complete(translated);await flush();a.startMessage();assert.equal(a._textState.text,translated);
    }
    await play(sceneLine,arabic);
    for(let i=0;i<128;i++)await play(`Line ${i}.`,'نص قصير.');
    const b=game.load(slotB);game.say(busyLine);assert.equal(b.updateWait(),true);await flush();
    game.step(1000);assert.equal(b.updateWait(),false);b.startMessage();assert.equal(b._textState.text,busyLine);
    b._textState=null;game.say(sceneLine);assert.equal(b.updateWait(),true);await flush();b.startMessage();
    game.complete('اقرأ النقش القديم.');await flush();
    assert.equal(b._textState.text,arabic);
    assert.deepEqual(requests.slice(-2),[busyLine,sceneLine]);
});
