import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';

const asset=name=>readFileSync(new URL(`../app/src/main/assets/${name}.js`,import.meta.url),'utf8');
const source=process.env.PADPORT_MV_STOCK_WINDOWS;
const stock=source?readFileSync(source,'utf8').replace(/\r\n/g,'\n'):null;
const original='\\N[2] We reached the station.\\.\nWait here.\\|\\^';
const dictionary={'We reached the station.':'وصلنا إلى المحطة.', 'Wait here.':'انتظر هنا.'};
const settle=()=>new Promise(r=>setImmediate(r));

function makeBox({raw=original,data=dictionary,width=816,height=144,choice=false,scroll=false,plugin=false,imported=false,native=false}={}){
    const draws=[],requests=[],waits=[];
    let end='';
    class Window_Base{
        constructor(){this.contents={width,height,context:{direction:'ltr'},drawText:(text,x,y,width,hh,align)=>draws.push({text,x,y,align,direction:this.contents.context.direction})};}
        textWidth(text){return text.length*8;}
        lineHeight(){return 36;}
        calcTextHeight(){return 36;}
        actorName(){return 'Mina';}
        convertEscapeCharacters(s){return s.replace(/\\/g,'\x1b').replace(/\x1bN\[2\]/g,'Mina');}
        processNormalCharacter(state){this.contents.drawText(state.text[state.index++],0,0,100,36);}
    }
    class Window_Message extends Window_Base{
        newPage(state){state.x=state.left=168;state.y=0;state.height=36;this._pauseSkip=false;this._showFast=false;this._lineShowFast=false;}
        updatePlacement(){}
        updateBackground(){}
        open(){}
        startInput(){return false;}
        terminateMessage(){end='automatic';}
        startPause(){end='button';}
        updateShowFast(){}
        startWait(frames){this._waitCount=frames;waits.push(frames);}
        updateWait(){if(this._waitCount>0){this._waitCount--;return true;}return false;}
        startMessage(){this._textState={index:0,text:this.convertEscapeCharacters(raw)};this.newPage(this._textState);}
    }
    if(plugin)Window_Message.prototype.convertNameBox=function(){};
    const context={Window_Base,Window_Message,TextManager:{currencyUnit:'G'},Imported:{YEP_MessageCore:imported},performance:{now:()=>0},setTimeout,clearTimeout,
        __PADPORT_CONFIG__:{engine:'MV',preparedTimed:data},
        $gameMessage:{hasText:()=>true,allText:()=>raw,scrollMode:()=>scroll,isChoice:()=>choice},
        addEventListener:(name,handler)=>{assert.equal(name,'load');handler();},
        PadPortHost:{translate:(id,value)=>{requests.push(value);context.PadPortOfflineDialogue.result(id,dictionary[value]);}}};
    context.window=context;
    if(native){
        for(const method of ['Window_Base.prototype.convertEscapeCharacters','Window_Base.prototype.processNormalCharacter',
            'Window_Base.prototype.processCharacter','Window_Base.prototype.processNewLine','Window_Base.prototype.obtainEscapeCode',
            'Window_Message.prototype.startMessage','Window_Message.prototype.updateWait','Window_Message.prototype.updateMessage',
            'Window_Message.prototype.isEndOfText','Window_Message.prototype.needsNewPage','Window_Message.prototype.processNewLine',
            'Window_Message.prototype.processEscapeCharacter','Window_Message.prototype.onEndOfText']){
            const start=stock.indexOf('\n'+method+' = function');assert.ok(start>=0,method);
            runInNewContext(stock.slice(start+1,stock.indexOf('\n};',start)+3),context);
        }
    }
    runInNewContext(asset('dialogue-hook'),context);runInNewContext(asset('dialogue-game'),context);
    context.PadPortOfflineDialogue.state('ready');
    const win=new Window_Message();
    return {win,draws,requests,waits,runNative(){
        let waitsSeen=0,frames=0;
        for(;frames<200;frames++){
            if(win.updateWait())waitsSeen++;
            else if(!win.updateMessage()||end)break;
        }
        return {end,waitsSeen,frames};
    }};
}

test('prepared stock MV uses cached text without a translator hold; incomplete cache and custom/input boxes stay on the existing route',async()=>{
    const complete=makeBox();assert.equal(complete.win.updateWait(),false);complete.win.startMessage();
    assert.equal(complete.win._textState.text,'Mina وصلنا إلى المحطة.\x1b.\nانتظر هنا.\x1b|\x1b^');
    assert.deepEqual(complete.requests,[]);
    const cold=makeBox({data:{'Wait here.':dictionary['Wait here.']}});
    assert.equal(cold.win.updateWait(),false);cold.win.startMessage();assert.match(cold.win._textState.text,/Wait here/);
    await settle();assert.deepEqual(cold.requests,Object.keys(dictionary));assert.match(cold.win._textState.text,/Wait here/);
    cold.win._textState=null;assert.equal(cold.win.updateWait(),false);cold.win.startMessage();
    assert.match(cold.win._textState.text,/انتظر هنا/);
    for(const options of [{plugin:true},{imported:true},{choice:true},
        {raw:original.replace('\\^','\\!\\^')},{raw:original.replace('Wait here.','Wait here.\\^').replace('\\|\\^','\\|')}]){
        const live=makeBox(options);assert.equal(live.win.updateWait(),true);await settle();
        assert.deepEqual(live.requests,Object.keys(dictionary));
    }
    for(const options of [{scroll:true},{raw:'<Custom>Wait here.\\^'},{raw:'Wait here.\\C[5]\\^'},{raw:'Wait here.\\\\^'}]){
        const untouched=makeBox(options);assert.equal(untouched.win.updateWait(),false);await settle();assert.deepEqual(untouched.requests,[]);
    }
});

test('prepared MV uses whole-original fallback if it cannot preserve the authored rows',()=>{
    for(const options of [{width:230},{height:36},{data:{...dictionary,'Wait here.':'نص طويل '.repeat(38)}}]){
        const f=makeBox(options);assert.equal(f.win.updateWait(),false);f.win.startMessage();
        assert.equal(f.win._textState.text,'Mina We reached the station.\x1b.\nWait here.\x1b|\x1b^');
        assert.deepEqual(f.requests,[]);
    }
});

test('external stock MV renders Arabic or whole English and still runs 15+60 native wait updates then closes itself',
    {skip:!stock},()=>{
        const results=[];
        for(const width of [816,180]){
            const f=makeBox({native:true,width});assert.equal(f.win.updateWait(),false);f.win.startMessage();
            const result=f.runNative();results.push(result);
            assert.equal(result.end,'automatic');assert.equal(result.waitsSeen,75);assert.deepEqual(f.waits,[15,60]);
            assert.deepEqual(f.requests,[]);
            if(width===816){
                assert.ok(f.draws.every(d=>d.align==='right'&&d.direction==='rtl'));
                assert.deepEqual(f.draws.map(d=>d.text),['Mina وصلنا إلى المحطة.','انتظر هنا.']);
            }else assert.match(f.draws.map(d=>d.text).join(''),/We reached the station/);
            assert.equal(f.win.contents.context.direction,'ltr');
        }
        // Both cases close at the same native update even though Arabic is drawn as shaped runs.
        assert.equal(results[0].frames,results[1].frames);
    });
