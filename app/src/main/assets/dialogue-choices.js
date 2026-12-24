/* Offline display labels for stock MV/MZ Show Choices. Never changes the game's choices or callback. */
;(() => {
    const validInput=s=>typeof s==='string'&&s.trim().length>0&&s.length<=360&&/[A-Za-z]/.test(s)&&!/\\|[\x00-\x1f\x7f\u0600-\u06ff]/u.test(s);
    const validOutput=s=>typeof s==='string'&&s.length<=720&&/[\u0600-\u06ff\u0750-\u077f\u08a0-\u08ff]/u.test(s)&&!/[\\\x00-\x1f\x7f\u202a-\u202e]/u.test(s);
    function install({translate,lookup=()=>null,enabled=()=>true,timeoutMs=1000}) {
        const msg=window.Window_Message?.prototype, choice=window.Window_ChoiceList?.prototype;
        if(!msg||!choice||typeof msg.startInput!=='function'||typeof msg.updateWait!=='function'||typeof choice.drawItem!=='function')return false;
        const start=msg.startInput,wait=msg.updateWait,draw=choice.drawItem,maxWidth=choice.maxChoiceWidth;
        const pending=new WeakMap(),labels=new WeakMap();
        msg.updateWait=function(...args){return pending.has(this)||wait.apply(this,args);};
        msg.startInput=function(...args){
            const game=window.$gameMessage,list=game?.choices?.(),pane=this._choiceListWindow||this._choiceWindow;
            if(!pane)return start.apply(this,args);
            if(pending.has(this))return true;
            labels.delete(pane);
            if(!enabled()||!game?.isChoice?.()||!Array.isArray(list)||list.length>8||!list.some(validInput))return start.apply(this,args);
            const result=list.map(s=>validInput(s)?lookup(s.trim()):null);
            const incomplete=list.some((s,n)=>validInput(s)&&!validOutput(result[n]));
            if(!incomplete){labels.set(pane,{source:list.slice(),result});return start.apply(this,args);}
            const scene=window.SceneManager?._scene;
            const job={};pending.set(this,job);
            const finish=()=>{
                if(pending.get(this)!==job)return;
                pending.delete(this);clearTimeout(job.timer);
                if(window.SceneManager?._scene!==scene||window.$gameMessage!==game||!game.isChoice()||game.choices()!==list)return;
                if(enabled())labels.set(pane,{source:list.slice(),result:result.slice()});
                start.apply(this,args);
            };
            job.timer=setTimeout(finish,timeoutMs);
            Promise.resolve().then(async()=>{
                for(let n=0;n<list.length&&pending.get(this)===job;n++){
                    const s=list[n];if(validInput(s)&&!validOutput(result[n]))result[n]=await translate(s.trim());
                }
            }).catch(()=>{}).then(finish);
            return true;
        };
        // Give translated choices room on the first frame. The engine still caps
        // the outer window at the screen width and places it at the stock anchor.
        if(typeof maxWidth==='function')choice.maxChoiceWidth=function(...args){
            const nativeWidth=maxWidth.apply(this,args), state=labels.get(this);
            const list=window.$gameMessage?.choices?.();
            if(!enabled()||!state||!list||list.length!==state.source.length||!list.every((s,n)=>s===state.source[n]))return nativeWidth;
            this.resetFontSettings?.();
            const padding=(this.itemPadding?.()??this.textPadding?.()??0)*2;
            return state.result.reduce((width,s)=>validOutput(s)?Math.max(width,Math.ceil(this.textWidth(s))+padding):width,nativeWidth);
        };
        choice.drawItem=function(index){
            const state=labels.get(this), value=state?.result[index];
            if(!enabled()||!validOutput(value)||typeof this.commandName!=='function'||this.commandName(index)!==state.source[index])return draw.call(this,index);
            const rect=this.itemLineRect?.(index)||this.itemRectForText?.(index);
            this.resetFontSettings?.();
            if(!rect||typeof this.textWidth!=='function'||this.textWidth(value)>rect.width||typeof this.drawText!=='function')return draw.call(this,index);
            const context=this.contents?.context||this.contents?._context, direction=context?.direction;
            if(direction!=null)context.direction='rtl';
            try{this.drawText(value,rect.x,rect.y,rect.width,'right');}
            finally{if(direction!=null)context.direction=direction;}
        };
        return true;
    }
    window.PadPortDialogueChoices=Object.freeze({install});
})();
