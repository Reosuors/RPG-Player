import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {test} from 'node:test';
const asset=name=>readFileSync(new URL(`../app/src/main/assets/${name}.js`,import.meta.url),'utf8');
const supplied=process.env.PADPORT_MZ_STOCK_WINDOWS;
const stock=supplied?readFileSync(supplied,'utf8'):null;
const original='Read this.\nThen scroll on.';
const prepared={'Read this.':'اقرأ هذا.', 'Then scroll on.':'ثم تابع.'};
const arabic='اقرأ هذا.\nثم تابع.';
const settle=()=>new Promise(r=>setImmediate(r));
function scene({source=original,cache=prepared,width=200,native=false}={}){
    const draws=[],requests=[],measures=[];
    class Window_Message{updateWait(){return false;}startMessage(){}createTextState(){}}
    class Window_ScrollText{
        constructor(){this.height=24;this._maxBitmapHeight=42;this.origin={};this.contents={clear(){}};}
        textWidth(text){return text.length*7;}
        textSizeEx(text){measures.push(text);return {height:text.split('\n').length*18};}
        drawTextEx(text,x,y,w){draws.push({text,x,y,w});}
        updatePlacement(){}
        baseTextRect(){return {x:2,y:4,width};}
        createContents(){}
        show(){}
        scrollSpeed(){return 3;}
        terminateMessage(){this.terminated=true;}
        startMessage(){this._text=source;this._allTextHeight=this.textSizeEx(source).height;this.refresh();}
        refresh(){this.drawTextEx(this._text,2,4,width);}
    }
    const game={hasText:()=>true,scrollMode:()=>true,allText:()=>source};
    const ctx={Window_Message,Window_ScrollText,performance:{now:()=>0},setTimeout,clearTimeout,$gameMessage:game,
        __PADPORT_CONFIG__:{engine:'MZ',preparedTimed:cache},
        addEventListener:(name,fn)=>fn(),
        PadPortHost:{translate(id,text){requests.push(text);ctx.PadPortOfflineDialogue.result(id,prepared[text]);}}};
    ctx.window=ctx;
    if(native)for(const method of ['startMessage','refresh','updateMessage']){
        const start=stock.indexOf(`\nWindow_ScrollText.prototype.${method} =`);assert.ok(start>=0,method);
        runInNewContext(stock.slice(start+1,stock.indexOf('\n};',start)+3),ctx);
    }
    runInNewContext(asset('dialogue-hook'),ctx);runInNewContext(asset('dialogue-game'),ctx);
    ctx.PadPortOfflineDialogue.state('ready');
    return {win:new Window_ScrollText(),draws,requests,measures,game};
}

test('prepared plain MZ scrolling text keeps original height, queue and renderer path; unsupported markup and overflow stay whole',async()=>{
    const f=scene();f.win.startMessage();assert.equal(f.draws[0].text,arabic);
    assert.equal(f.game.allText(),original);assert.deepEqual(f.measures,[original]);assert.deepEqual(f.requests,[]);
    for(const params of [{source:original+'\\C[1]'},{width:38},{source:'<Plugin> '+original}]){
        const orig=params.source||original, x=scene(params);x.win.startMessage();await settle();
        assert.equal(x.draws[0].text,orig);assert.deepEqual(x.measures,[orig]);assert.deepEqual(x.requests,[]);
    }
});

test('cold MZ scroll never switches text after a translation comes back; repeat can use the cache',async()=>{
    const f=scene({cache:{}});f.win.startMessage();assert.equal(f.draws[0].text,original);
    await settle();assert.deepEqual(f.requests,Object.keys(prepared));
    f.win.refresh();assert.equal(f.draws[1].text,original);
    f.win.startMessage();assert.equal(f.draws[2].text,arabic);
});

test('external stock MZ scroll matches native movement, refresh points and close update for Arabic and English',
    {skip:!stock},()=>{
        const timelines=[];
        for(const width of [200,38]){
            const f=scene({native:true,width});f.win.startMessage();
            const positions=[];for(let i=0;i<100&&!f.win.terminated;i++){f.win.updateMessage();positions.push(f.win._scrollY);}
            assert.equal(f.win.terminated,true);
            assert.ok(f.draws.length>1);
            assert.ok(f.draws.every(d=>d.text===(width===200?arabic:original)));
            assert.deepEqual(f.measures,[original]);assert.deepEqual(f.requests,[]);
            timelines.push({positions,coords:f.draws.map(d=>d.y)});
        }
        assert.deepEqual(timelines[0],timelines[1]);
    });
