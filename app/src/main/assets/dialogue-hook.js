/* Local prototype only. No provider is bundled and no network request is made here. */
;(() => {
    'use strict';
    const arabic = /(?=\p{L})[\u0600-\u06ff\u0750-\u077f\u08a0-\u08ff]/u;
    const controls = /(\\(?:[A-Za-z]+(?:\[[^\]\r\n]{0,128}\])?|[^\r\n])|[\r\n\f\x1b])/u;
    const badOutput = /[\\\x00-\x1f\x7f\u202a-\u202e]/u;
    const isText = value => /\p{L}/u.test(value);
    const isProse=(part,index)=>index%2===0&&isText(part)&&!arabic.test(part);
    const separate=s=>/^(\s*)(.*?)(\s*)$/us.exec(s);
    function renderedSegment(tokens,i,match,result,strict) {
        if(typeof result!=='string'||result.length>1000||!arabic.test(result)||badOutput.test(result)||(strict&&/[<>]/.test(result)))return null;
        const rendered=result.trim();
        // Native name lookups are kept separate if the model drops adjacent punctuation.
        const isReference=s=>typeof s==='string'&&(strict?/^\\[NVP]\[/i:/^\\[NP]\[/i).test(s);
        const left=match[1]||(isReference(tokens[i-1])&&/^\p{L}/u.test(rendered)?' ':'');
        const right=match[3]||(isReference(tokens[i+1])&&/\p{L}$/u.test(rendered)?' ':'');
        return left+rendered+right;
    }
    async function translateBlock(original, translate, split=null) {
        if(typeof original!=='string'||!original.length||original.length>1600||original.includes('\x1b'))return null;
        const tokens=split||original.split(controls);
        if(tokens.length>33)return null;
        let changed=false;
        const output=[];
        for(let i=0;i<tokens.length;i++){
            const part=tokens[i];
            if(!isProse(part,i)){output.push(part);continue;}
            const match=separate(part);
            const rendered=renderedSegment(tokens,i,match,await translate(match[2]),!!split);
            if(rendered===null)return null;
            output.push(rendered);changed=true;
        }
        return changed?output.join(''):null;
    }
    // Only these formatting tokens may cross the MV translator. Keep YEP name boxes opaque,
    // including any variable/name references inside them. MZ keeps its own existing path.
    const mvTokens=/(<(?:WordWrap|BR|line break)>|\\N(?:[1-5]|C|R)?<(?:[^<>\\\r\n]+|\\[NVP]\[\d{1,4}\])+>|\\[NVP]\[\d{1,4}\]|\\[.!|^><]|\r?\n)/gi;
    const mvWait=/\\([.!|^><])/g;
    const mvConvertedWait=/\x1b([.!|^><])/g;
    function mvParts(raw, nameBox) {
        if(typeof raw!=='string'||raw.length>1600||/[\x00-\x09\x0b-\x0d\x0e-\x1f\x7f]/.test(raw))return null;
        const parts=raw.split(mvTokens);
        if(parts.length>33)return null;
        for(let n=0;n<parts.length;n++){
            if(n%2){if(!nameBox&&(/^</.test(parts[n])||/^\\N(?:[1-5]|C|R)?</i.test(parts[n])))return null;}
            else if(/[\\<>]/.test(parts[n]))return null;
        }
        return parts;
    }
    function waitCodes(raw, rx){return Array.from(raw.matchAll(rx),m=>m[1]).join('');}
    // MV renders shaped Arabic in runs. Preserve the original number of native glyph updates per run.
    function mvRunCadence(original, replacement){
        const split=/(\x1b[.!|^><]|\n)/u;
        const raw=original.split(split), localized=replacement.split(split);
        if(raw.length!==localized.length)return null;
        const slots=new Map();
        let index=0;
        for(let i=0;i<raw.length;i++){
            if(i%2?raw[i]!==localized[i]:!raw[i]!==!localized[i])return null;
            if(i%2===0&&raw[i])slots.set(index,raw[i].length);
            index+=localized[i].length;
        }
        return slots;
    }
    function fitMv(text, win, state, preserveRows=false) {
        const width=win.contents?.width-(state.left||0)-8;
        const rowHeight=preserveRows?Math.max(win.lineHeight?.(),state.height):win.lineHeight?.();
        const rows=Math.floor(win.contents?.height/rowHeight);
        if(!(width>0&&rows>0&&rows<=16)||typeof win.textWidth!=='function'||typeof win.contents?.drawText!=='function')return null;
        const chunks=text.split(/(\x1b[.!|^><]|\n)/u);
        if(chunks.some((s,i)=>!(i%2)&&/[\x00-\x1f\x7f<>\\]/.test(s)))return null;
        let lineWidth=0,numRows=1,out='';
        for(const part of chunks){
            if(part==='\n'){lineWidth=0;numRows++;out+=part;continue;}
            if(part.startsWith('\x1b')){out+=part;continue;}
            if(preserveRows){
                lineWidth+=win.textWidth(part);
                if(!Number.isFinite(lineWidth)||lineWidth>width)return null;
                out+=part;continue;
            }
            for(const word of part.match(/\s+|[^\s]+/gu)||[]){
                const next=win.textWidth(word);
                if(!Number.isFinite(next)||next>width)return null;
                if(lineWidth+next>width){lineWidth=0;numRows++;out+='\n';if(!word.trim())continue;}
                lineWidth+=next;out+=word;
            }
        }
        return numRows<=rows?out:null;
    }
    const mzNames=/\\[NP]\[\d{1,4}\]/gi;
    const mzFormatting=/\\(?:C\[\d{1,3}\]|[.!|^><])/gi;
    const mzConvertedFormatting=/\x1b(?:C\[\d{1,3}\]|[.!|^><])/gi;
    // The injected local cache contains only bounded stock timed phrases for this game.
    // Only classify a normal stock message with an explicit final no-pause code.
    function stockNoPause(raw,engine) {
        if(typeof raw!=='string'||raw.length>1600||/[\x00-\x09\x0b-\x1f\x7f]/.test(raw))return false;
        if(!/(^|[^\\])\\\^\s*$/u.test(raw)||/\\!/.test(raw))return false;
        const visible=raw.replace(engine==='MV'?mvWait:mzFormatting,'').replace(mzNames,'');
        return !visible.includes('\\')&&(engine!=='MV'||!/[<>]/.test(visible));
    }
    function fromPrepared(raw, lookup) {
        const tokens=raw.split(controls);
        if(tokens.length>33)return null;
        let changed=false;
        for(let i=0;i<tokens.length;i++){
            if(!isProse(tokens[i],i))continue;
            const match=separate(tokens[i]);
            let answer;
            try{answer=lookup(match[2]);}catch(_){return null;}
            const value=renderedSegment(tokens,i,match,answer,true);
            if(value===null)return null;
            tokens[i]=value;changed=true;
        }
        return changed?tokens.join(''):null;
    }
    function mzRoom(win) {
        const face=window.$gameMessage.faceName?.() ? (window.ImageManager?.faceWidth ?? 144)+24 : 0;
        return {width:(win.innerWidth ?? win.contents.width)-16-face, rows:Math.floor(win.contents.height/win.lineHeight())};
    }
    function wrapPlainLine(line, win, width) {
        let row='';
        const rows=[];
        for(const word of line.trim().split(/\s+/u)){
            if(win.textWidth(word)>width)return null;
            const next=row?row+' '+word:word;
            if(row&&win.textWidth(next)>width){rows.push(row);row=word;}else row=next;
        }
        return [...rows,row];
    }
    function mzFitsResolvedNames(state, win, raw) {
        if(!win.contents||typeof win.textWidth!=='function'||typeof win.lineHeight!=='function' ||
            typeof state?.text!=='string'||state.text.length>3200)return false;
        // Names must not add or remove even otherwise supported renderer controls.
        const expected=(raw.match(mzFormatting)||[]).map(token=>token.slice(1).toUpperCase()).join('\n');
        const actual=(state.text.match(mzConvertedFormatting)||[]).map(token=>token.slice(1).toUpperCase()).join('\n');
        if(expected!==actual)return false;
        const {width,rows}=mzRoom(win), lines=state.text.split('\n');
        if(!(width>0&&rows>0)||lines.length>rows)return false;
        const wrapped=[];
        for(const line of lines){
            const measured=line.replace(mzConvertedFormatting,'');
            if(/[\\\x00-\x1f\x7f]/.test(measured))return false;
            if(win.textWidth(measured)<=width)wrapped.push(line);
            else{
                // Reflow only an unstyled, not-yet-drawn RTL state. Never reflow pauses or a timed box.
                if(expected||!state.rtl||state.index!==0)return false;
                const more=wrapPlainLine(line,win,width);
                if(!more)return false;
                wrapped.push(...more);
            }
            if(wrapped.length>rows)return false;
        }
        if(wrapped.length!==lines.length)state.text=wrapped.join('\n');
        return true;
    }
    function fit(text, win, engine, preserveRows=false) {
        if (!win.contents || typeof win.textWidth !== 'function' || typeof win.lineHeight !== 'function') return text;
        const {width,rows}=mzRoom(win);
        if (!(width > 0 && rows > 0)) return null;
        const result = [];
        const reflowNames=text.search(mzNames)>=0&&text.search(mzFormatting)<0;
        for (const line of text.split('\n')) {
            // Preserve renderer controls in place and defer name measurement until native conversion.
            if (line.includes('\\')) {
                if(engine==='MV')return null;
                const visible=line.replace(mzFormatting,'').replace(mzNames,'');
                if(visible.includes('\\')||(!reflowNames&&win.textWidth(visible)>width))return null;
                result.push(line);
                continue;
            }
            if(preserveRows){if(win.textWidth(line)>width)return null;result.push(line);continue;}
            const wrapped=wrapPlainLine(line,win,width);
            if(!wrapped)return null;
            result.push(...wrapped);
        }
        return result.length<=rows ? result.join('\n') : null;
    }
    function install({translate, maxWaitMs=160, now=()=>performance.now(), enabled=()=>true,timedLookup=null}={}) {
        const proto=window.Window_Message?.prototype;
        const engine=window.__PADPORT_CONFIG__?.engine;
        if (!['MV','MZ'].includes(engine) || !proto || typeof translate !== 'function' ||
            typeof proto.updateWait !== 'function' || typeof proto.startMessage !== 'function' ||
            (engine==='MZ' && typeof proto.createTextState !== 'function') ||
            (engine==='MV' && typeof proto.processNormalCharacter !== 'function')) return false;
        const originalWait=proto.updateWait, originalStart=proto.startMessage;
        const mvTranslated=new WeakMap();
        if(engine==='MV'){
            const originalCharacters=proto.processNormalCharacter;
            proto.processNormalCharacter=function(state){
                if(!mvTranslated.has(state))return originalCharacters.call(this,state);
                // Stock MV draws one glyph per update. Draw each translated line as one shaped run.
                const draw=mvTranslated.get(state);
                if(draw.held?.index===state.index){
                    if(this._showFast||this._lineShowFast||--draw.held.left<=0){
                        state.index+=draw.held.size;draw.held=null;
                    }
                    return;
                }
                if(draw.y!==state.y){draw.y=state.y;draw.width=0;}
                const remaining=state.text.slice(state.index);
                const cut=remaining.search(/[\n\x1b]/u);
                const text=cut<0?remaining:remaining.slice(0,cut);
                if(!text)return originalCharacters.call(this,state);
                const left=state.left||0, width=this.contents.width-left-8-draw.width;
                const context=this.contents.context||this.contents._context, direction=context?.direction;
                if(direction!=null)context.direction='rtl';
                try{this.contents.drawText(text,left,state.y,width,state.height,'right');}
                finally{if(direction!=null)context.direction=direction;}
                draw.width+=this.textWidth(text);
                const frames=draw.cadence?.get(state.index)||1;
                if(frames>1&&!this._showFast&&!this._lineShowFast)draw.held={index:state.index,size:text.length,left:frames-1};
                else state.index+=text.length;
            };
        }
        const cache=new Map(), active=new Map(), retryAfter=new Map();
        const queue = (text,pane) => {
            if(typeof text!=='string'||!text||text.length>1600||cache.has(text)||active.has(text)||active.size>=3)return;
            const blockedUntil=retryAfter.get(text);
            if(blockedUntil!==undefined&&now()<blockedUntil)return;
            const parts=engine==='MV'?mvParts(text,typeof pane.convertNameBox==='function'):null;
            if(engine==='MV'&&!parts)return;
            const started=now();
            active.set(text,started);
            Promise.resolve().then(()=>translateBlock(text,translate,parts)).catch(()=>null).then(value=>{
                active.delete(text);
                if(value){
                    if(cache.size>=128)cache.delete(cache.keys().next().value);
                    cache.set(text,value);retryAfter.delete(text);
                }else{
                    // Busy/timeout is not a translation. Briefly back off, then allow a later encounter.
                    if(!retryAfter.has(text)&&retryAfter.size>=128)retryAfter.delete(retryAfter.keys().next().value);
                    retryAfter.set(text,now()+3000);
                }
            });
        };
        const current = () => {
            const game=window.$gameMessage;
            return game?.hasText?.() && !game.scrollMode?.() ? game.allText() : null;
        };
        if(engine==='MZ'){
            const scroll=window.Window_ScrollText?.prototype;
            if(typeof scroll?.startMessage==='function'&&typeof scroll.refresh==='function'){
                const start=scroll.startMessage, refresh=scroll.refresh;
                const visible=new WeakMap();
                const plain=text=>typeof text==='string'&&text.length>0&&text.length<=1600&&!/[\\<>\x00-\x09\x0b-\x1f\x7f]/u.test(text)&&text.split('\n').length<=12;
                scroll.startMessage=function(...args){
                    visible.delete(this);
                    const game=window.$gameMessage;
                    const text=enabled()&&game?.scrollMode?.()?game.allText():null;
                    if(plain(text)){
                        const localized=(typeof timedLookup==='function'&&fromPrepared(text,timedLookup))||cache.get(text);
                        if(plain(localized)&&localized.split('\n').length===text.split('\n').length)
                            visible.set(this,{text,localized});
                        else if(!localized)queue(text,this);
                    }
                    return start.apply(this,args);
                };
                scroll.refresh=function(...args){
                    const data=visible.get(this);
                    if(!data||this._text!==data.text)return refresh.apply(this,args);
                    // Leave the native _allTextHeight, speed, block and dismissal calculations on the original text.
                    // Intercept only this refresh's draw call. Refuse any translation that will not fit its authored rows.
                    const draw=this.drawTextEx;
                    if(typeof draw!=='function'||typeof this.textWidth!=='function')return refresh.apply(this,args);
                    const hadLocal=Object.prototype.hasOwnProperty.call(this,'drawTextEx');
                    this.drawTextEx=function(input,x,y,width,...rest){
                        if(input!==data.text)return draw.call(this,input,x,y,width,...rest);
                        if(data.fits===undefined)data.fits=Number.isFinite(width)&&width>0&&
                            data.localized.split('\n').every(row=>this.textWidth(row)<=width-8);
                        return draw.call(this,data.fits?data.localized:input,x,y,width,...rest);
                    };
                    try{return refresh.apply(this,args);}
                    finally{if(hadLocal)this.drawTextEx=draw;else delete this.drawTextEx;}
                };
            }
        }
        const stockTimed=(text,pane)=>{
            const game=window.$gameMessage;
            return !!text&&!(engine==='MV'&&(window.Imported?.YEP_MessageCore||typeof pane.convertNameBox==='function'))&&
                stockNoPause(text,engine)&&!game.isChoice?.()&&!game.isNumberInput?.()&&!game.isItemChoice?.();
        };
        const prepared=text=>typeof timedLookup==='function'?fromPrepared(text,timedLookup):null;
        proto.updateWait=function(...args){
            if(originalWait.apply(this,args))return true;
            if(!enabled()||this._textState||this.pause)return false;
            const text=current();
            if(!text)return false;
            if(stockTimed(text,this)){
                // Learn cold lines off the critical path for a repeat; don't stop the game to infer one.
                if(!cache.has(text)&&!prepared(text))queue(text,this);
                return false;
            }
            queue(text,this);
            return active.has(text) && now()-active.get(text)<Math.min(1000,Math.max(0,maxWaitMs)+(engine==='MV'&&/[\\<>]/.test(text)?450:0));
        };
        proto.startMessage=function(...args){
            const text=enabled()?current():null;
            const timed=stockTimed(text,this);
            const translated=(timed&&prepared(text))||(text&&cache.get(text));
            if (!translated)return originalStart.apply(this,args);
            if(engine==='MV'){
                const converter=this.convertEscapeCharacters;
                const hadLocal=Object.prototype.hasOwnProperty.call(this,'convertEscapeCharacters');
                let used=false, unlocalized=null;
                if(typeof converter!=='function')return originalStart.apply(this,args);
                this.convertEscapeCharacters=function(input,...rest){
                    if(!used&&input===text){
                        used=true;
                        if(timed)unlocalized=converter.call(this,input,...rest);
                        return converter.call(this,translated,...rest);
                    }
                    return converter.call(this,input,...rest);
                };
                let result;
                try{result=originalStart.apply(this,args);}
                finally{if(hadLocal)this.convertEscapeCharacters=converter;else delete this.convertEscapeCharacters;}
                const state=this._textState;
                if(used&&state?.index===0&&typeof state.text==='string'){
                    const converted=state.text;
                    const sameRows=!timed||text.split('\n').length===converted.split('\n').length;
                    const fitted=sameRows&&waitCodes(text,mvWait)===waitCodes(converted,mvConvertedWait)?fitMv(converted,this,state,!!timed):null;
                    const cadence=timed&&fitted&&typeof unlocalized==='string'?mvRunCadence(unlocalized,fitted):null;
                    if(fitted&&(!timed||cadence)){state.text=fitted;mvTranslated.set(state,{y:state.y,width:0,cadence});}
                    else state.text=unlocalized??converter.call(this,text);
                }
                return result;
            }
            const fitted=fit(translated,this,engine,!!timed);
            if(!fitted)return originalStart.apply(this,args);
            const hadLocal=Object.prototype.hasOwnProperty.call(this,'createTextState');
            const originalCreate=this.createTextState;
            this.createTextState=function(input,...args){
                if(input!==text)return originalCreate.call(this,input,...args);
                // Preserve native substitution and measure the resolved names, not the escape text.
                const display=originalCreate.call(this,fitted,...args);
                if((timed||fitted.search(mzNames)>=0)&&!mzFitsResolvedNames(display,this,fitted))return originalCreate.call(this,input,...args);
                return display;
            };
            try{return originalStart.apply(this,args);}
            finally {if(hadLocal)this.createTextState=originalCreate;else delete this.createTextState;}
        };
        return true;
    }
    window.PadPortDialoguePrototype=Object.freeze({translateBlock,install});
})();
