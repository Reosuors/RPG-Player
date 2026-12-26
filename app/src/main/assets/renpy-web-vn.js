/* Runtime adapter for tested Ren'Py Web exports. App-owned subtitles leave the original canvas untouched. */
;(() => {
    const view=`def _padport_snapshot():
 from renpy import config, game
 from renpy import exports as e
 from renpy.display.focus import focus_list
 from renpy.text.text import Text
 kind = str(e.current_interact_type())
 state = {'type': kind, 'size': [config.screen_width, config.screen_height], 'rows': []}
 if kind not in ('say', 'menu') or not game.interface.surftree:
  return state
 say, choice = e.get_screen('say'), e.get_screen('choice') if kind == 'menu' else None
 targets = []
 what = e.get_displayable('say', 'what') if say else None
 if isinstance(what, Text):
  targets.append((what, str(say.scope.get('what') or '')[:2048], False))
 if choice:
  for item in choice.scope.get('items', [])[:8]:
   action = getattr(item, 'action', None)
   matches = [f for f in focus_list if action is not None and f.screen is choice and f.x is not None and getattr(f.widget, 'action', None) is action]
   if len(matches) == 1 and isinstance(getattr(matches[0].widget, 'child', None), Text):
    targets.append((matches[0].widget.child, str(item.caption)[:512], True))
 if not targets:
  return state
 # Read the drawn text's renderer rectangles; never replace screen actions or story state.
 bounds, stack = {}, [(game.interface.surftree, 0, 0, 0)]
 for n in range(3000):
  if not stack:
   break
  render, x, y, depth = stack.pop()
  if depth > 35 or not hasattr(render, 'render_of'):
   continue
  for widget, _, _ in targets:
   if any(d is widget for d in render.render_of):
    rect = [float(x), float(y), float(render.width), float(render.height)]
    hits = bounds.setdefault(id(widget), [])
    if rect not in hits:
     hits.append(rect)
  # Text glyphs have a leaf raster-scale transform even for a plain screen.
  # Skip transformed ancestors rather than guessing at coordinates for custom screens.
  if depth < 35 and len(stack) < 3000 and render.forward is None and render.reverse is None:
   for sub, dx, dy, _, _ in render.children[:min(250,3000-len(stack))]:
    stack.append((sub, x+dx, y+dy, depth+1))
 for widget, text, is_choice in targets:
  hits = bounds.get(id(widget), [])
  if len(hits) == 1:
   state['rows'].append({'text':text, 'choice':is_choice, 'box':hits[0]})
 return state
result = _padport_snapshot()`;
    const commands=Object.freeze({
        previous:"from renpy import exports as _pp; result = _pp.can_rollback(); _pp.queue_event('rollback') if result else None",
        next:"from renpy import exports as _pp; result = str(_pp.current_interact_type()) == 'say'; _pp.queue_event('dismiss') if result else None",
        saves:"from renpy import exports as _pp; _pp.queue_event('game_menu'); result = True"
    });
    let enabled=false, epoch=0, wave=0, seq=0, latest='', reading=false, timer=0, tray=null;
    let entries=[],size=[];const pending=new Map();
    const input={lat:/[A-Za-z]{2,}/,elsewhere:/[^\p{Script=Latin}\p{Number}\p{Script=Common}\p{Script=Inherited}\s]/u,ar:/\p{Script=Arabic}/u};
    function line(value){
        if(typeof value!=='string')return '';
        const text=value.replace(/\{[^{}]{0,120}\}/g,'').replace(/\s+/g,' ').trim();
        if(!text||text.length>360||!input.lat.test(text)||input.elsewhere.test(text))return '';
        return text;
    }
    function render(){
        if(!tray)return;
        tray.replaceChildren();
        const c=document.getElementById('canvas')?.getBoundingClientRect();
        if(c&&size.length===2){
            const scale=Math.min(c.width/size[0],c.height/size[1]);
            const left=c.left+(c.width-size[0]*scale)/2,top=c.top+(c.height-size[1]*scale)/2;
            for(const {output,box,choice} of entries){
                if(!output||!box.every(Number.isFinite))continue;
                const [x,y,w,h]=box;
                if(x<0||y<0||w<=0||h<=0||x+w>size[0]+1||y+h>size[1]+1||w*scale<36||h*scale<11)continue;
                const row=document.createElement('div');row.className='padport-renpy-translation';row.dataset.kind=choice?'choice':'dialogue';row.textContent=output;
                const min=Math.max(11,Math.ceil(12*scale)),max=Math.max(min,Math.min(24,Math.round(22*scale)));
                row.style.cssText=`position:fixed;left:${left+x*scale-3}px;top:${top+y*scale-1}px;width:${w*scale+6}px;height:${h*scale+2}px;box-sizing:border-box;background:#171221;color:#fff7ff;border-radius:3px;padding:0 2px;overflow:hidden;display:flex;flex-direction:column;justify-content:center;text-align:${choice?'center':'right'};font:600 ${max}px/1.12 system-ui,sans-serif;`;
                const content=document.createElement('span');content.textContent=output;row.replaceChildren(content);tray.append(row);
                let font=max;
                while(font>min&&(content.scrollHeight>row.clientHeight||content.scrollWidth>content.clientWidth))row.style.fontSize=`${--font}px`;
                // Keep the original visible when the translation cannot fit safely.
                if(content.scrollHeight>row.clientHeight||content.scrollWidth>content.clientWidth)row.remove();
            }
        }
        tray.hidden=!enabled||!tray.childElementCount;
    }
    function invalidate(){wave++;latest='';entries=[];pending.clear();render();}
    function install(){
        if(tray||!document.body)return;
        tray=document.createElement('aside');tray.id='padport-renpy-arabic';tray.dir='rtl';tray.hidden=true;
        tray.setAttribute('aria-label','ترجمة الحوار والاختيارات');tray.setAttribute('aria-live','polite');
        tray.style.cssText='position:fixed;inset:0;z-index:2147483646;pointer-events:none';
        document.body.append(tray);
        // Hide the previous subtitle immediately on physical input while waiting for the next engine snapshot.
        document.getElementById('canvas')?.addEventListener('pointerdown',invalidate,true);
    }
    function schedule(){
        clearTimeout(timer);
        if(enabled&&!reading&&!document.hidden)timer=setTimeout(poll,330);
    }
    function poll(){
        if(!enabled||reading||document.hidden||typeof window.renpy_exec!=='function'){schedule();return;}
        const current=epoch, scene=wave;reading=true;
        // Run fixed read-only engine code. No story text is executable or interpolated into Python commands.
        Promise.resolve(window.renpy_exec(view)).then(state=>{
            if(!enabled||current!==epoch||scene!==wave||!state||!['say','menu'].includes(state.type)){
                if(enabled&&current===epoch&&scene===wave)invalidate();return;
            }
            if(!Array.isArray(state.size)||state.size.length!==2||!state.size.every(n=>Number.isFinite(n)&&n>0))return;
            size=state.size;
            const fresh=(state.rows||[]).map(({text,choice,box})=>({text:line(text),choice,box})).filter(it=>it.text&&Array.isArray(it.box)&&it.box.length===4);
            const key=JSON.stringify(fresh.map(({text,choice})=>[text,choice]));
            if(latest!==key){wave++;latest=key;entries=fresh;pending.clear();render();}
            else if(entries.some((row,i)=>row.box.some((v,k)=>v!==fresh[i].box[k]))){
                entries.forEach((row,i)=>row.box=fresh[i].box);render();
            }

        }).catch(()=>{if(enabled&&current===epoch&&scene===wave)invalidate();}).finally(()=>{reading=false;schedule();});
    }
    document.addEventListener('DOMContentLoaded',install,{once:true});
    document.addEventListener('visibilitychange',schedule);
    window.addEventListener('resize',render);
    if(typeof ResizeObserver==='function')document.addEventListener('DOMContentLoaded',()=>{
        const canvas=document.getElementById('canvas');if(canvas)new ResizeObserver(render).observe(canvas);
    },{once:true});
    window.PadPortRenPy=Object.freeze({
        enable(value){if(enabled===!!value)return;enabled=!!value;epoch++;install();invalidate();schedule();},
        take(){
            if(!enabled||pending.size)return null;
            const item=entries.find(job=>!job.requested);if(!item)return null;
            const id=(++seq&0x3fffffff)||1;item.requested=true;pending.set(id,item);return {id,text:item.text};
        },
        result(id,value){
            const item=pending.get(id);if(!item)return;pending.delete(id);
            const text=typeof value==='string'?value.trim():'';
            if(!enabled||!text||text.length>720||!input.ar.test(text))return;
            item.output=text;render();
        },
        control(action){
            const code=Object.prototype.hasOwnProperty.call(commands,action)?commands[action]:null;
            if(!code||typeof window.renpy_exec!=='function')return false;
            invalidate();window.renpy_exec(code).catch(()=>{});return true;
        }
    });
})();
