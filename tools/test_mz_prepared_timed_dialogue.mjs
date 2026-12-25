import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
const hook=readFileSync(new URL('../app/src/main/assets/dialogue-hook.js',import.meta.url),'utf8');
const fixture='\\N[2] We reached the station.\\.\nWait here.\\|\\^';
const dictionary={'We reached the station.':'وصلنا إلى المحطة.', 'Wait here.':'انتظر هنا.'};
function box({source=fixture,lookup=s=>dictionary[s],width=816,scroll=false,choice=false,model=()=>null,extension=true}={}){
    const requests=[],chronology=[];
    class Window_Message{
        constructor(){this.contents={width,height:144};this.innerWidth=width;}
        createTextState(text){return {text:text.replace(/\\/g,'\x1b').replace(/\x1bN\[2\]/g,'Mina'),rtl:/[\u0600-\u06ff]/u.test(text),index:0};}
        updateWait(){return false;}
        startMessage(){this._textState=this.createTextState(w.$gameMessage.allText());}
        textWidth(text){return text.length*9;}
        lineHeight(){return 36;}
        runNativePresentation(){
            // Observe stock wait and final pause decisions without emulating font metrics or typewriter frames.
            let skip=false;
            for(const match of this._textState.text.matchAll(/\x1b([.|!^])/g)){
                if(match[1]==='.')chronology.push(15);
                if(match[1]==='|')chronology.push(60);
                if(match[1]==='!')chronology.push('button');
                if(match[1]==='^')skip=true;
            }
            chronology.push(skip?'auto-close':'button');
        }
    }
    const w={Window_Message,ImageManager:{faceWidth:144},__PADPORT_CONFIG__:{engine:'MZ'},
        $gameMessage:{allText:()=>source,hasText:()=>true,background:()=>1,positionType:()=>0,faceName:()=>'Portrait',scrollMode:()=>scroll,isChoice:()=>choice}};
    runInNewContext(hook,{window:w});
    w.PadPortDialoguePrototype.install({now:()=>0,timedLookup:extension?lookup:null,
        translate:async s=>{requests.push(s);return model(s);}});
    return {win:new Window_Message(),requests,chronology,source:()=>w.$gameMessage.allText()};
}
const tick=()=>new Promise(r=>setImmediate(r));

test('already-prepared stock timed box opens in Arabic that frame with the native wait counts and no input',async()=>{
    const f=box();
    assert.equal(f.win.updateWait(),false);
    f.win.startMessage();f.win.runNativePresentation();await tick();
    assert.deepEqual(f.requests,[]);
    assert.equal(f.source(),fixture);
    assert.equal(f.win._textState.text,'Mina وصلنا إلى المحطة.\x1b.\nانتظر هنا.\x1b|\x1b^');
    assert.deepEqual(f.chronology,[15,60,'auto-close']);
});
test('missing or unusable preparation never adds a wait, partial translation or pause to timed stock dialogue',async()=>{
    for(const options of [
        {lookup:s=>s==='Wait here.'?null:dictionary[s]},
        {lookup:()=>{throw Error('fixture broker not ready');}},
        {lookup:()=> 'نص طويل '.repeat(35)},
        {width:192},
    ]){
        const f=box(options);assert.equal(f.win.updateWait(),false);f.win.startMessage();f.win.runNativePresentation();await tick();
        assert.deepEqual(f.requests,[]);assert.equal(f.win._textState.rtl,false);
        assert.deepEqual(f.chronology,[15,60,'auto-close']);
    }
});
test('scroll, explicit input, and unsupported controls do not enter the prepared timed path',async()=>{
    const scroll=box({scroll:true});assert.equal(scroll.win.updateWait(),false);await tick();assert.deepEqual(scroll.requests,[]);
    for(const options of [{choice:true},{source:fixture.replace('\\^','\\!\\^')},{source:fixture.replace('\\^','\\I[2]\\^')},{extension:false}]){
        const f=box(options);assert.equal(f.win.updateWait(),true);await tick();assert.equal(f.requests.length,1);
        f.win.startMessage();assert.equal(f.win._textState.rtl,false);
    }
});
