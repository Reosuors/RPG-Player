/* Local prototype only. No provider is bundled and no network request is made here. */
;(() => {
    'use strict';
    const arabic = /[\u0600-\u06ff\u0750-\u077f\u08a0-\u08ff]/u;
    const controls = /(\\(?:[A-Za-z]+(?:\[[^\]\r\n]{0,128}\])?|[^\r\n])|[\r\n\f\x1b])/u;
    const badOutput = /[\\\x00-\x1f\x7f\u202a-\u202e]/u;
    const isText = value => /\p{L}/u.test(value);
    async function translateBlock(original, translate) {
        if (typeof original !== 'string' || !original.length || original.length > 1600 || original.includes('\x1b')) return null;
        const tokens = original.split(controls);
        if (tokens.length > 33) return null;
        let changed = false;
        const output = [];
        for (let i = 0; i < tokens.length; ++i) {
            const part = tokens[i];
            if (i % 2 || !isText(part) || arabic.test(part)) {output.push(part);continue;}
            const match = /^(\s*)(.*?)(\s*)$/us.exec(part);
            const result = await translate(match[2]);
            if (typeof result !== 'string' || result.length > 1000 || !arabic.test(result) || badOutput.test(result)) return null;
            output.push(match[1] + result.trim() + match[3]);
            changed = true;
        }
        return changed ? output.join('') : null;
    }
    function fit(text, win, engine) {
        if (!win.contents || typeof win.textWidth !== 'function' || typeof win.lineHeight !== 'function') return text;
        const faceMargin=window.$gameMessage.faceName?.() ? (window.ImageManager?.faceWidth ?? 144)+24 : 0;
        const width = (win.innerWidth ?? win.contents.width) - 16 - faceMargin;
        const rows = Math.floor(win.contents.height / win.lineHeight());
        if (!(width > 0 && rows > 0)) return null;
        const result = [];
        for (const line of text.split('\n')) {
            // Control escapes may change font size, color or add an icon. Do not move them or guess at width.
            if (line.includes('\\')) {
                if(engine==='MV')return null;
                const visible=line.replace(/\\(?:C\[\d{1,3}\]|[.!|^><])/gi,'');
                if(visible.includes('\\')||win.textWidth(visible)>width)return null;
                result.push(line);
                continue;
            }
            let row = '';
            for (const word of line.trim().split(/\s+/u)) {
                if (win.textWidth(word) > width) return null;
                const next = row ? row+' '+word : word;
                if (row && win.textWidth(next) > width) {result.push(row);row=word;}
                else row=next;
            }
            result.push(row);
        }
        return result.length<=rows ? result.join('\n') : null;
    }
    function install({translate, maxWaitMs=160, now=()=>performance.now(), enabled=()=>true}={}) {
        const proto=window.Window_Message?.prototype;
        const engine=window.__PADPORT_CONFIG__?.engine;
        if (!['MV','MZ'].includes(engine) || !proto || typeof translate !== 'function' ||
            typeof proto.updateWait !== 'function' || typeof proto.startMessage !== 'function' ||
            (engine==='MZ' && typeof proto.createTextState !== 'function') ||
            (engine==='MV' && typeof proto.processNormalCharacter !== 'function')) return false;
        const originalWait=proto.updateWait, originalStart=proto.startMessage;
        const mvTranslated=new WeakSet();
        if(engine==='MV'){
            const originalCharacters=proto.processNormalCharacter;
            proto.processNormalCharacter=function(state){
                if(!mvTranslated.has(state))return originalCharacters.call(this,state);
                // Stock MV draws one glyph per update. Draw each translated line as one shaped run.
                const end=state.text.indexOf('\n',state.index);
                const stop=end<0?state.text.length:end;
                const text=state.text.slice(state.index,stop);
                const left=state.left||0, width=this.contents.width-left-8;
                this.contents.drawText(text,left,state.y,width,state.height,'right');
                state.index=stop;
            };
        }
        const cache=new Map(), active=new Map();
        const queue = text => {
            if(typeof text!=='string'||!text||text.length>1600||cache.has(text)||active.has(text)||active.size>=3||
                (engine==='MV' && /[\\\f\x1b]/.test(text)))return;
            const started=now();
            active.set(text,started);
            Promise.resolve().then(()=>translateBlock(text,translate)).catch(()=>null).then(value=>{
                if (cache.size>=128)cache.delete(cache.keys().next().value);
                cache.set(text,value);active.delete(text);
            });
        };
        const current = () => {
            const game=window.$gameMessage;
            return game?.hasText?.() && !game.scrollMode?.() ? game.allText() : null;
        };
        proto.updateWait=function(...args){
            if(originalWait.apply(this,args))return true;
            if(!enabled()||this._textState||this.pause)return false;
            const text=current();
            if (!text)return false;
            queue(text);
            return active.has(text) && now()-active.get(text)<Math.min(1000,Math.max(0,maxWaitMs));
        };
        proto.startMessage=function(...args){
            const text=enabled()?current():null;
            const translated=text&&cache.get(text);
            if (!translated)return originalStart.apply(this,args);
            const fitted=fit(translated,this,engine);
            if(!fitted)return originalStart.apply(this,args);
            if(engine==='MV'){
                const result=originalStart.apply(this,args);
                const state=this._textState;
                if(state&&state.index===0&&state.text===text&&this.contents?.drawText){
                    state.text=fitted;
                    mvTranslated.add(state);
                }
                return result;
            }
            const hadLocal=Object.prototype.hasOwnProperty.call(this,'createTextState');
            const originalCreate=this.createTextState;
            this.createTextState=function(input,...state){return originalCreate.call(this,input===text?fitted:input,...state);};
            try{return originalStart.apply(this,args);}
            finally {if(hadLocal)this.createTextState=originalCreate;else delete this.createTextState;}
        };
        return true;
    }
    window.PadPortDialoguePrototype=Object.freeze({translateBlock,install});
})();
