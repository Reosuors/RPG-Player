/* Translate stock display strings only. Game/database objects and callbacks remain untouched. */
;(() => {
    const ar=/[\u0600-\u06ff\u0750-\u077f\u08a0-\u08ff]/u;
    const invalid=/[\\\x00-\x1f\x7f\u202a-\u202e]/u;
    const tokens=s=>(s.match(/%[1-9][0-9]*/g)||[]).join(',');
    function install({enabled=()=>true,dictionary=()=>window.__PADPORT_CONFIG__?.preparedDisplay}={}) {
        const lookup=raw=>{
            if(!enabled()||typeof raw!=='string'||raw.length>360)return null;
            const key=raw.trim(), data=dictionary();
            if(!data||!Object.prototype.hasOwnProperty.call(data,key))return null;
            const value=data[key];
            return typeof value==='string'&&value.length<=720&&ar.test(value)&&!invalid.test(value)&&tokens(raw)===tokens(value)?value:null;
        };
        const drawRtl=(pane,body)=>{
            const context=pane.contents?.context||pane.contents?._context, direction=context?.direction;
            if(direction!=null)context.direction='rtl';
            try{return body();}finally{if(direction!=null)context.direction=direction;}
        };
        const useText=(window,needle,replacement,body)=>{
            const draw=window.drawText;
            if(typeof draw!=='function')return body();
            const local=Object.prototype.hasOwnProperty.call(window,'drawText');
            window.drawText=function(text,x,y,width,align){
                if(text===needle&&typeof this.textWidth==='function'&&this.textWidth(replacement)<=width)return drawRtl(this,()=>draw.call(this,replacement,x,y,width,align));
                return draw.apply(this,arguments);
            };
            try{return body();}finally{if(local)window.drawText=draw;else delete window.drawText;}
        };
        const seen=new Set();
        for(const cls of ['Window_TitleCommand','Window_MenuCommand','Window_GameEnd','Window_PartyCommand','Window_ActorCommand',
            'Window_Options','Window_EquipCommand','Window_ShopCommand','Window_SkillType','Window_ItemCategory']){
            const p=window[cls]?.prototype, original=p?.drawItem;
            if(!p||typeof original!=='function'||seen.has(p))continue;
            seen.add(p);
            p.drawItem=function(i){
                const name=this.commandName?.(i), value=lookup(name);
                if(!value)return original.call(this,i);
                return useText(this,name,value,()=>original.call(this,i));
            };
        }
        const base=window.Window_Base?.prototype, drawItem=base?.drawItemName;
        if(typeof drawItem==='function')base.drawItemName=function(item,...args){
            const name=item?.name, value=lookup(name);
            return value?useText(this,name,value,()=>drawItem.call(this,item,...args)):drawItem.call(this,item,...args);
        };
        const help=window.Window_Help?.prototype, item=help?.setItem, refresh=help?.refresh;
        const helpText=new WeakMap();
        if(typeof item==='function'&&typeof refresh==='function'){
            help.setItem=function(itemValue){
                const last=helpText.get(this), value=lookup(itemValue?.description);
                helpText.set(this,value);
                const result=item.call(this,itemValue);
                if(last!==value)this.refresh();
                return result;
            };
            help.refresh=function(){
                const replacement=lookup(this._text);
                if(!replacement||replacement!==helpText.get(this)||!this.contents?.clear||typeof this.textWidth!=='function'||typeof this.drawText!=='function')return refresh.call(this);
                const rect=this.baseTextRect?.()||{x:this.textPadding?.()||0,y:0,width:this.contents.width-2*(this.textPadding?.()||0),height:this.contents.height};
                const height=this.lineHeight?.()||0,max=Math.floor(rect.height/height);
                if(!height||max<1||max>10)return refresh.call(this);
                const rows=[];let row='';
                for(const word of replacement.split(/\s+/u)){
                    if(this.textWidth(word)>rect.width)return refresh.call(this);
                    const joined=row?row+' '+word:word;
                    if(row&&this.textWidth(joined)>rect.width){rows.push(row);row=word;}else row=joined;
                }
                if(row)rows.push(row);
                if(rows.length>max)return refresh.call(this);
                this.contents.clear();drawRtl(this,()=>rows.forEach((text,i)=>this.drawText(text,rect.x,rect.y+i*height,rect.width,'right')));
            };
        }
        // TextManager.message supplies display templates; only use output preserving every % index, in order.
        const tm=window.TextManager, original=tm?.message;
        if(typeof original==='function')tm.message=function(...args){const raw=original.apply(this,args);return lookup(raw)||raw;};
        return lookup;
    }
    window.PadPortDialogueDisplay=Object.freeze({install});
})();
