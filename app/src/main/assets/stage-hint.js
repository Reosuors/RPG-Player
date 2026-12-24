/* Stock MV/MZ stage clues. Reads the live map, the engine-selected event pages and current message only. */
;(() => {
    'use strict';
    const clean=(s,n)=>typeof s==='string'&&!/[\\<>\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/u.test(s)?s.trim().slice(0,n):'';
    const isInstruction=s=>/^(?:(?:your |current )?(?:objective|quest|hint|task)\s*[:：]|(?:you (?:need to|must|should)|(?:please )?(?:go|head|return|find|bring|take|collect|talk|speak|look|use|press|follow|check|enter|visit))\s+|(?:تلميح|الهدف|المهمة)\s*[:：]|(?:اذهب|تحدث|اعثر|ابحث|ارجع|اتبع|استخدم|اجمع)\s+|(?:cel|zadanie|wskazówka)\s*[:：])/iu.test(s);
    const signName=s=>/^(?:(?:sign(?:post)?|notice(?:board)?|billboard|direction\s*sign)(?:\b|_)|لافتة|لوحة|tablica|drogowskaz)/iu.test(s);
    const tags=s=>/^(?:hint|تلميح|wskazówka)\s*[:：]\s*(.+)$/iu.exec(s)?.[1]||'';
    const active=(runtime,record)=>Number.isInteger(runtime?._pageIndex)&&runtime._pageIndex>=0&&!runtime._erased?record?.pages?.[runtime._pageIndex]:null;
    function range(map,x,y,px,py) {
        if (![x,y,px,py].every(Number.isFinite)) return Infinity;
        let dx=Math.abs(x-px), dy=Math.abs(y-py);
        if((map.scrollType===2||map.scrollType===3)&&map.width>0)dx=Math.min(dx,map.width-dx);
        if((map.scrollType===1||map.scrollType===3)&&map.height>0)dy=Math.min(dy,map.height-dy);
        return dx>=0&&dy>=0?dx+dy:Infinity;
    }
    function snapshot(w=window) {
        const scene=w.SceneManager?._scene, map=w.$gameMap, raw=w.$dataMap, player=w.$gamePlayer;
        if(typeof w.Scene_Map!=='function'||!(scene instanceof w.Scene_Map)||!map||!raw||!player||player._transferring)return null;
        const area=clean(raw.displayName,100);
        const result=(kind='',text='')=>({kind,text,area});
        if(scene._messageWindow?.visible&&!scene._messageWindow.isClosed?.()){
            if(w.$gameMessage?.isChoice?.())return result();
            const shown=Array.isArray(w.$gameMessage?._texts)?w.$gameMessage._texts.slice(0,4):[];
            // TextState.index is the amount drawn, not the remaining event text. Avoid revealing the rest.
            const state=scene._messageWindow._textState;
            const rawText=shown.every(s=>typeof s==='string')?shown.join('\n'):'';
            if(rawText && ((state?.text===rawText && Number.isInteger(state.index) && state.index>=rawText.length) || (!state && scene._messageWindow.pause===true && !rawText.includes(String.fromCharCode(92)) && shown.length<=4))){
                const line=shown.map(s=>clean(s,220)).find(isInstruction);
                if(line)return result('instruction',line);
            }
            if(shown.length)return result();
        }
        if(map._interpreter?._list||!Array.isArray(raw.events)||!Array.isArray(map._events))return result();
        const clues=[], signs=[], exits=[];
        // No other maps or future pages are inspected. We can search the whole active map, not just the next tile.
        const count=Math.min(raw.events.length,map._events.length,2500);
        for(let i=1;i<count;i++){
            const ev=map._events[i],record=raw.events[i],page=active(ev,record);
            if(!page||!Array.isArray(page.list)||page.list.length>80||![0,1,2].includes(page.trigger))continue;
            const distance=range(raw,ev.x,ev.y,player.x,player.y),list=page.list;
            // Only interaction events with a visible graphic, or an adjacent contact exit.
            const graphic=!!(page.image?.characterName||page.image?.tileId>0);
            if(page.trigger===0&&graphic&&distance<=12){
                // An explicit author hint before any branch or action on the active event page.
                for(const cmd of list.slice(0,8)){
                    if(cmd?.indent!==0||![108,408].includes(cmd.code))break;
                    const value=clean(tags(clean(cmd.parameters?.[0],250)),220);
                    if(value){clues.push({distance,value});break;}
                }
                if(distance<=3&&signName(clean(record?.name,60))&&list.every(c=>c?.indent===0&&[0,101,401,108,408].includes(c.code))){
                    const line=list.filter(c=>c.code===401).map(c=>clean(c.parameters?.[0],220)).find(isInstruction);
                    if(line)signs.push({distance,value:line});
                }
            }
            if(distance<=2&&(page.trigger>0||graphic)&&list.every(c=>c?.indent===0&&[0,108,408,201].includes(c.code))){
                const next=list.filter(c=>c.code===201);
                if(next.length===1&&next[0].parameters?.[0]===0&&next[0].parameters?.[1]>0&&next[0].parameters[1]!==map._mapId)exits.push(true);
            }
        }
        // If two equally close clues disagree, do not pick a quest at random.
        for(const [kind, options] of [['hint',clues],['sign',signs]]){
            options.sort((a,b)=>a.distance-b.distance);
            if(options.length&&options.filter(x=>x.distance===options[0].distance).every(x=>x.value===options[0].value))return result(kind,options[0].value);
        }
        return exits.length===1?result('exit'):result();
    }
    function send(serial){
        if(!/^\d{1,9}$/.test(String(serial)))return;
        try{window.PadPortHost?.hintReply?.(JSON.stringify([Number(serial),snapshot()]));}
        catch(_){window.PadPortHost?.hintReply?.(JSON.stringify([Number(serial),null]));}
    }
    window.PadPortStageHint=Object.freeze({snapshot,send});
})();
