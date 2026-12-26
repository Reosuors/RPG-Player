/* Display-only adapter for stock Twine 2 / SugarCube 2.37. Game links are never replaced. */
;(() => {
    let enabled=false, seq=0, generation=0, passage=null, known=new WeakSet(), count=0, timer=0;
    const originals=new Map(), directions=new Set(), waiting=[], pending=new Map();
    const limit=48, maxText=360;
    const skipped='script,style,noscript,code,kbd,pre,ruby,textarea,input,select,option,svg,math,iframe,[hidden],[aria-hidden="true"],[translate="no"],[contenteditable]';
    function activePassage() {
        return Array.from(document.querySelectorAll('#passages > .passage:not(.passage-out)')).pop() || null;
    }
    function restore() {
        for(const [node,item] of originals)if(node.data===item.output)node.data=item.source;
        originals.clear();
        for(const element of directions)if(element.getAttribute("dir")==="auto")element.removeAttribute("dir");
        directions.clear();
    }
    function reset(next) {
        generation++;restore();passage=next;known=new WeakSet();count=0;
        waiting.length=0;pending.clear();
    }
    function scan() {
        const next=enabled?activePassage():null;
        if(next!==passage)reset(next);
        if(!passage||count>=limit)return;
        const walk=document.createTreeWalker(passage,NodeFilter.SHOW_TEXT);
        for(let node;count<limit&&(node=walk.nextNode());){
            const parent=node.parentElement, source=node.data, text=source.trim().replace(/\s+/g,' ');
            if(!parent||parent.closest(skipped)||known.has(node)||text.length>maxText||!/[a-z]{2,}/i.test(text)||/[^\p{Script=Latin}\p{Number}\p{Script=Common}\p{Script=Inherited}\s]/u.test(text))continue;
            // Hidden material and author fallbacks are not dialogue. Keep all original nodes and their handlers.
            if(!parent.getClientRects().length||getComputedStyle(parent).visibility!=='visible')continue;
            known.add(node);count++;
            waiting.push({id:(++seq&0x3fffffff)||1, text, node, source, generation});
        }
    }
    function schedule() {
        if(!enabled||timer)return;
        timer=setTimeout(()=>{timer=0;scan();},60);
    }
    document.addEventListener('DOMContentLoaded',()=>{
        const target=document.getElementById('passages');
        if(target)new MutationObserver(schedule).observe(target,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['class','hidden','style']});
        schedule();
    },{once:true});
    window.PadPortTwine=Object.freeze({
        enable(value){
            if(enabled===!!value)return;
            enabled=!!value;reset(null);
            if(enabled)schedule();
        },
        take(){
            if(!enabled||pending.size)return null;
            const next=activePassage();if(next!==passage)scan();
            for(let item;item=waiting.shift();){
                if(item.generation!==generation||!item.node.isConnected||item.node.data!==item.source)continue;
                pending.set(item.id,item);return {id:item.id,text:item.text};
            }
            return null;
        },
        result(id,value){
            const item=pending.get(id);if(!item)return;pending.delete(id);
            const text=typeof value==='string'?value.trim():'';
            if(!enabled||!text||text.length>720||!/\p{Script=Arabic}/u.test(text)||item.generation!==generation||
                activePassage()!==passage||!passage?.contains(item.node)||item.node.data!==item.source)return;
            const output=item.source.match(/^\s*/)[0]+text+item.source.match(/\s*$/)[0];
            const paragraph=item.node.parentElement?.closest('p,li,blockquote,h1,h2,h3');
            if(paragraph&&!paragraph.closest('[dir]')&&paragraph.textContent.trim()===item.source.trim()){
                paragraph.setAttribute('dir','auto');directions.add(paragraph);
            }
            originals.set(item.node,{source:item.source,output});item.node.data=output;
        },
        control(action){
            const selector={previous:'#history-backward',next:'#history-forward',saves:'#menu-item-saves a'}[action];
            const control=selector?document.querySelector(selector):null;
            const usable=item=>item&&!item.disabled&&item.getAttribute('aria-disabled')!=='true';
            if(usable(control)){control.click();return true;}
            // Don't choose a branch for the reader. Advance only when one visible stock story link is the only action.
            if(action==='next'){
                const actions=Array.from(activePassage()?.querySelectorAll('a,button,input,select,textarea,[role="button"]')||[])
                    .filter(item=>usable(item)&&!item.closest(skipped)&&item.getClientRects().length&&getComputedStyle(item).visibility==='visible');
                if(actions.length===1&&actions[0].matches('a.link-internal[data-passage]')){actions[0].click();return true;}
            }
            return false;
        }
    });
})();
