import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
const hook=readFileSync(new URL('../app/src/main/assets/dialogue-hook.js',import.meta.url),'utf8');
const gameHook=readFileSync(new URL('../app/src/main/assets/dialogue-game.js',import.meta.url),'utf8');
const engineFixture=process.env.PADPORT_MZ_STOCK_WINDOWS;
const engineSource=engineFixture?readFileSync(engineFixture,'utf8'):null;
const fixture='\\N[2] We reached the station.\\.\nWait here.\\|\\^';
const dictionary={'We reached the station.':'وصلنا إلى المحطة.', 'Wait here.':'انتظر هنا.'};
function box({source=fixture,lookup=s=>dictionary[s],width=816,scroll=false,choice=false,model=()=>null,extension=true,preparedTimed=null,stock=false}={}){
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
    const context={window:w,performance:{now:()=>0},setTimeout,clearTimeout,Window_Message,Window_Base:class{},
        $gameMessage:w.$gameMessage,Utils:{containsArabic:t=>/[\u0600-\u06ff]/u.test(t)}};
    if(stock){
        for(const method of ['Window_Base.prototype.createTextState','Window_Message.prototype.updateWait',
            'Window_Message.prototype.startMessage','Window_Message.prototype.processEscapeCharacter','Window_Message.prototype.onEndOfText']){
            const start=engineSource.indexOf('\n'+method+' = function');
            assert.ok(start>=0,method);
            runInNewContext(engineSource.slice(start+1,engineSource.indexOf('\n};',start)+3),context);
        }
        const proto=Window_Message.prototype;
        proto.createTextState=context.Window_Base.prototype.createTextState;
        proto.convertEscapeCharacters=t=>t.replace(/\\/g,'\x1b').replace(/\x1bN\[2\]/g,'Mina');
        proto.calcTextHeight=()=>36;proto.createTextBuffer=()=>'';proto.newLineX=()=>0;
        proto.newPage=()=>{};proto.updatePlacement=()=>{};proto.updateBackground=()=>{};proto.open=()=>{};
        proto._nameBoxWindow={start:()=>{}};proto.startInput=()=>false;
        proto.startPause=()=>chronology.push('button');proto.terminateMessage=()=>chronology.push('auto-close');
        proto.startWait=function(n){this._waitCount=n;};
        proto.runNativePresentation=function(){
            for(const [,control] of this._textState.text.matchAll(/\x1b([.|!^])/g)){
                this.processEscapeCharacter(control,this._textState);
                let count=0;while(this.updateWait())count++;
                if(count)chronology.push(count);
            }
            this.onEndOfText();
        };
    }
    runInNewContext(hook,context);
    if(preparedTimed){
        w.__PADPORT_CONFIG__.preparedTimed=preparedTimed;
        w.addEventListener=(event,cb)=>{assert.equal(event,'load');cb();};
        w.PadPortHost={translate:(id,s)=>{requests.push(s);w.PadPortOfflineDialogue.result(id,model(s));}};
        runInNewContext(gameHook,context);
        w.PadPortOfflineDialogue.state('ready');
    }else w.PadPortDialoguePrototype.install({now:()=>0,timedLookup:extension?lookup:null,
        translate:async s=>{requests.push(s);return model(s);}});
    return {win:new Window_Message(),requests,chronology,source:()=>w.$gameMessage.allText(),state:v=>w.PadPortOfflineDialogue.state(v)};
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
test('prepared overflow falls back to a whole original box without adding a wait or pause',async()=>{
    for(const options of [{lookup:()=> 'نص طويل '.repeat(35)}, {width:192}]){
        const f=box(options);assert.equal(f.win.updateWait(),false);f.win.startMessage();f.win.runNativePresentation();await tick();
        assert.deepEqual(f.requests,[]);assert.equal(f.win._textState.rtl,false);
        assert.deepEqual(f.chronology,[15,60,'auto-close']);
    }
});
test('scroll, explicit input, and unsupported controls do not enter the prepared timed path',async()=>{
    const scroll=box({scroll:true});assert.equal(scroll.win.updateWait(),false);await tick();assert.deepEqual(scroll.requests,[]);
    for(const options of [{choice:true},{source:fixture.replace('\\^','\\!\\^')},{source:fixture.replace('\\^','\\I[2]\\^')}]){
        const f=box(options);assert.equal(f.win.updateWait(),true);await tick();assert.equal(f.requests.length,1);
        f.win.startMessage();assert.equal(f.win._textState.rtl,false);
    }
});

test('native injected snapshots translate immediately and incomplete MZ boxes learn without delaying the current scene',async()=>{
    const complete=box({preparedTimed:dictionary});
    assert.equal(complete.win.updateWait(),false);
    complete.win.startMessage();complete.win.runNativePresentation();
    assert.equal(complete.win._textState.rtl,true);
    assert.deepEqual(complete.chronology,[15,60,'auto-close']);
    complete.state('off');complete.win._textState=null;
    assert.equal(complete.win.updateWait(),false);complete.win.startMessage();
    assert.equal(complete.win._textState.rtl,false);
    complete.state('ready');complete.win.startMessage();assert.equal(complete.win._textState.rtl,true);
    assert.deepEqual(complete.requests,[]);
    for(const preparedTimed of [{},{'Another unrelated line.':'نص آخر'},Object.assign(Object.create(dictionary),{'Wait here.':dictionary['Wait here.']})]){
        const live=box({preparedTimed,model:s=>dictionary[s]});
        assert.equal(live.win.updateWait(),false);
        live.win.startMessage();assert.equal(live.win._textState.rtl,false);
        await tick();assert.deepEqual(live.requests,Object.keys(dictionary));
        assert.equal(live.win._textState.rtl,false);
        live.win._textState=null;assert.equal(live.win.updateWait(),false);
        live.win.startMessage();assert.equal(live.win._textState.rtl,true);
        live.win.runNativePresentation();assert.deepEqual(live.chronology,[15,60,'auto-close']);
    }
    const overflow=box({preparedTimed:dictionary,width:192});
    assert.equal(overflow.win.updateWait(),false);
    overflow.win.startMessage();overflow.win.runNativePresentation();
    assert.equal(overflow.win._textState.rtl,false);assert.deepEqual(overflow.requests,[]);
    assert.deepEqual(overflow.chronology,[15,60,'auto-close']);
});

test('external stock MZ methods keep native waits and final automatic close in prepared and fallback branches',
    {skip:!engineSource},()=>{
        for(const width of [816,192]){
            const f=box({preparedTimed:dictionary,stock:true,width});
            assert.equal(f.win.updateWait(),false);
            f.win.startMessage();assert.equal(f.win._textState.rtl,width===816);
            f.win.runNativePresentation();
            assert.deepEqual(f.chronology,[15,60,'auto-close']);assert.deepEqual(f.requests,[]);
        }
    });
