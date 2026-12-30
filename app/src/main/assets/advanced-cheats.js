/* Offline Advanced Cheat Engine: supported fields only, no action auto-saves the game. */
;(() => {
    'use strict';
    const config=window.__PADPORT_CONFIG__||{}, ar=/^ar(?:[-_]|$)/i.test(String(config.language||'')), t=(en,arabic)=>ar?arabic:en;
    if(!['MV','MZ'].includes(config.engine)||!window.PadPortLocalCheats)return;
    const runtime=window.PadPortLocalCheats, artFiles=new Set(Array.isArray(config.cheatArt)?config.cheatArt:[]);
    const kinds={actor:t('Characters','الشخصيات'),item:t('Items','الأدوات'),weapon:t('Weapons','الأسلحة'),armor:t('Armor','الدروع'),
        state:t('Effects','الحالات'),skill:t('Skills','المهارات'),switch:t('Switches','المفاتيح'),variable:t('Variables','المتغيّرات')};
    const modes=[['guard',t('Party protection','حماية الفريق')],['encounters',t('No random encounters','إيقاف المواجهات العشوائية')],
        ['speed',t('Walking speed','سرعة المشي')],['free-skills',t('Free skill costs','مهارات بلا تكلفة')],
        ['keep-items',t('Keep battle items','أدوات بلا استهلاك')],['strong-hits',t('Double damage','ضرر مضاعف')],
        ['double-xp',t('Double battle EXP','خبرة مضاعفة')],['no-ambush',t('No random ambushes','منع الكمائن')],['one-hit',t('One-hit defeats','هزيمة بضربة وحدة')]];
    const modeNames=new Set(modes.map(row=>row[0]));
    const searchKey=value=>String(value).normalize('NFKD').toLocaleLowerCase().replace(/[\u0300-\u036f\u064b-\u065f\u0670]/g,'').replace(/[\u0660-\u0669\u06f0-\u06f9]/g,c=>String(c.charCodeAt(0)&15));
    const stats={HP:t('HP','الصحة'),MP:t('MP','السحر'),TP:t('TP','الطاقة')};
    const limited=(x,max)=>typeof x==='string'?x.slice(0,max):'';
    const integer=(x,min,max)=>Number.isSafeInteger(x)&&x>=min&&x<=max;
    const nav=[['home','⌂',t('Home','الرئيسية')],['party','♟',t('Party','الفريق')],['inventory','▣',t('Inventory','المخزون')],
        ['actors','♟',t('Characters','الشخصيات')],['relations','♥',t('Relationships','العلاقات')],['progress','★',t('Level and EXP','المستوى والخبرة')],
        ['battle','⚔',t('Battle','المعارك')],['world','◎',t('World','العالم والاستكشاف')],['advanced','⚙',t('Advanced','خيارات متقدمة')]];
    const history=[];
    let host,ui,body,notice,dismissChoice,active='home',triggerFocus,undoState=null,busy=false;
    const presetKey='_padport_ace_preset_v1';
    const designKey='_padport_cheat_design_v1';
    const readDesign=()=>{try{return localStorage.getItem(designKey)==='old'?'old':'new';}catch(_){return 'new';}};
    let design=readDesign();
    function read(kind){try{return runtime.list(kind);}catch(_){return 'unavailable';}}
    const rows=kind=>{const data=read(kind);return Array.isArray(data)?data:[];};
    function say(value){if(notice)notice.textContent=value;}
    const errors={done:t('Applied','تم التطبيق'),unchanged:t('Already set','القيمة نفسها'),max:t('At the game limit','وصلت لحد اللعبة'),
        'modes-reset':t('Normal play restored. Resources and restored stats are unchanged.','رجع اللعب طبيعي. مواردك والدم والطاقة ما تغيّروا.'),
        'wait-event':t('Wait for the current dialogue or event.','استنّى يخلص الحوار أو الحدث.'),
        'scene-changing':t('Wait for the scene change or battle to finish.','استنّى يخلص الانتقال أو القتال.'),
        'map-only':t('Use this option from the map.','استخدم هالخيار من الخريطة.'),
        unavailable:t('Not available for this game or scene.','غير متاح بهاللعبة أو المشهد.')};
    const log=label=>{history.unshift(limited(label,160));history.length=Math.min(history.length,100);};
    const modeIndex=key=>modes.findIndex(row=>row[0]===key);
    function apply(label,key,id,actor,value,expected){
        const previous=modeNames.has(key)?rows('modes')[modeIndex(key)]:null;
        let outcome;try{outcome=runtime.apply(key,id,actor,value,expected);}catch(_){outcome='unavailable';}
        if(outcome==='done'||outcome==='modes-reset'){
            log(label);
            undoState=modeNames.has(key)&&integer(previous,0,2)?{label,key,id:0,previous,value}:
                ['switch','variable','relationship'].includes(key)&&integer(expected,-1000000,1000000)?{label,key,id,previous:expected,value}:null;
        }
        say(errors[outcome]||errors.unavailable);
        return outcome;
    }
    function undo(){
        if(!undoState)return say(t('Nothing to undo safely.','ما في تعديل ممكن نتراجع عنه بأمان.'));
        const edit=undoState;
        const current=modeNames.has(edit.key)?rows('modes')[modeIndex(edit.key)]:edit.key==='relationship'?runtime.relationships?.()?.find(r=>r.id===edit.id)?.value:rows(edit.key).find(r=>r[0]===edit.id)?.[2];
        if(current!==edit.value){undoState=null;return say(t('The game state changed. Undo was not applied.','حالة اللعبة تغيّرت، ما تراجعنا عن التعديل.'));}
        const result=runtime.apply(edit.key,edit.id,0,edit.previous,edit.value);
        if(result==='done'){undoState=null;log(t('Undo: ','تراجع: ')+edit.label);render();}
        say(errors[result]||errors.unavailable);
    }
    async function protect(operation){
        if(busy||!host)return false;
        if(typeof window.PadPort?.collectSaves!=='function'||typeof window.PadPortHost?.cheatBackup!=='function'){
            say(t('Backup unavailable. No change was made.','النسخ الاحتياطي غير متاح. ما تغيّر شي.'));return false;
        }
        busy=true;const session=host;
        try{
            say(t('Backing up saved slots…','عم ننسخ ملفات الحفظ احتياطياً…'));
            const payload=JSON.stringify(await window.PadPort.collectSaves());
            if(payload.length>8*1024*1024)throw Error('too-large');
            const result=await window.PadPortHost.cheatBackup(payload);
            if(host!==session)return false;
            if(result==='ok'){operation();return true;}
            if(result==='no-slots')say(t('Save the game once before making this edit. Nothing changed.','احفظ اللعبة مرة قبل هالتعديل. ما تغيّر شي.'));
            else say(t('Could not back up the save slots. Nothing changed.','ما قدرنا ننسخ الحفظ. ما تغيّر شي.'));
        }catch(_){if(host===session)say(t('Could not back up the save slots. Nothing changed.','ما قدرنا ننسخ الحفظ. ما تغيّر شي.'));}
        finally{busy=false;}
        return false;
    }
    function confirmProtected(label,operation){
        if(busy||!ui)return;
        const modal=element('div',null,'veil'), h=card(label,'↶');h.setAttribute('role','alertdialog');
        h.append(element('p',t('Keeps a private backup of the saved game first. Changes here may persist the next time the game saves.','رح نعمل نسخة خاصة من الحفظ أول. التغيير ممكن يبقى لما تحفظ اللعبة.')));
        const cancel=button(t('Cancel','إلغاء'),()=>modal.remove()), confirm=button(t('Back up and apply','انسخ احتياطياً وطبّق'),()=>{modal.remove();protect(operation);});
        h.append(confirm,cancel);modal.append(h);ui.append(modal);cancel.focus();
    }
    function element(tag,text,cls){const node=document.createElement(tag);if(text!=null)node.textContent=text;if(cls)node.className=cls;return node;}
    function button(text,fn,cls){const b=element('button',text,cls);b.type='button';b.addEventListener('click',fn);return b;}
    function pict(key,fallback=''){
        const src=window.PadPortCheatReferenceIcons?.[key];if(!src)return element('span',fallback,'glyph');
        const art=element('img',null,'pict');art.alt='';art.draggable=false;art.src=src;return art;
    }
    function decorate(b,key,fallback=''){b.prepend(pict(key,fallback));b.classList.add('pict-button');return b;}
    function card(title,icon,key){const panel=element('section',null,'card'), head=element('h3');head.append(pict(key,icon),element('span',title));panel.append(head);return panel;}
    let editSerial=Date.now()%1000000000, pendingText=null;
    function bindText(input,kind,label,max){
        if(typeof window.PadPortHost?.cheatText!=='function')return input;
        // A readonly web field neither starts a renderer IME session nor causes focus zoom.
        input.readOnly=true;input.inputMode='none';input.dataset.nativeEdit='';
        input.addEventListener('click',()=>{
            if(!host||pendingText)return;
            const id=++editSerial;
            pendingText={id,kind,input,max};
            try{window.PadPortHost.cheatText(JSON.stringify([id,kind,limited(label,120),limited(input.value,max),max]));}
            catch(_){textResult(id,null);}
        });return input;
    }
    function textResult(id,value){
        const edit=pendingText;if(!edit||edit.id!==id)return;
        pendingText=null;
        if(!host||!edit.input.isConnected||typeof value!=='string'||value.length>edit.max)return;
        if(edit.kind==='number'){
            value=value.trim().replace(/[\u0660-\u0669\u06F0-\u06F9]/g,c=>String(c.charCodeAt(0)&15));
            if(!/^-?[0-9]*$/.test(value)||value==='-')return say(t('Enter a whole number.','اكتب عدداً صحيحاً.'));
        }
        edit.input.value=value;edit.input.dispatchEvent(new Event('input',{bubbles:true}));
    }
    function field(type,label,value){
        const input=element('input');input.type=type;input.setAttribute('aria-label',label);if(value!=null)input.value=value;
        if(type==='number')input.inputMode='numeric';
        if(type==='number'||type==='search')bindText(input,type,label,type==='number'?24:160);
        return input;
    }
    function select(kind){const dropdown=element('select');dropdown.setAttribute('aria-label',kinds[kind]);for(const [id,name] of rows(kind)){
        const op=element('option',name);op.value=String(id);dropdown.append(op);
    }return dropdown;}
    // A renderer-owned <select> has no visible popup in some embedded Android sessions.
    // Keep its value as form state, but use a normal touch button and read-only in-menu list.
    function choiceButton(model,kind){
        const title=model.getAttribute('aria-label')||t('Options','الخيارات');
        const opened=button('',()=>openChoices(model,kind,opened,title),'choice-trigger');
        const label=element('bdi',null,'choice-label'), arrow=element('span','⌄','choice-arrow');arrow.setAttribute('aria-hidden','true');
        opened.append(label,arrow);opened.setAttribute('aria-haspopup','dialog');opened.setAttribute('aria-expanded','false');
        const sync=()=>{
            const chosen=model.selectedOptions[0]?.textContent||title;
            label.textContent=chosen;opened.setAttribute('aria-label',title+': '+chosen);opened.disabled=!model.options.length;
        };
        model.addEventListener('change',sync);sync();return opened;
    }
    function openChoices(model,kind,trigger,title){
        if(!host||ui.querySelector('.veil')||trigger.disabled)return;
        const modal=element('div',null,'veil choice-veil'), panel=element('section',null,'choice-panel');
        panel.setAttribute('role','dialog');panel.setAttribute('aria-modal','true');panel.setAttribute('aria-label',title);
        panel.dir=ar?'rtl':'ltr';trigger.setAttribute('aria-expanded','true');
        const finish=()=>{
            dismissChoice=null;modal.remove();trigger.setAttribute('aria-expanded','false');
            if(host&&trigger.isConnected)focusControl(trigger);
        };
        dismissChoice=finish;
        const heading=element('h3',title), query=field('search',t('Find by name or ID','ابحث بالاسم أو الرقم'));
        query.placeholder=t('Find by name or ID…','ابحث بالاسم أو الرقم…');query.autocomplete='off';
        const list=element('div',null,'choice-list');list.setAttribute('role','group');list.setAttribute('aria-label',title);
        const all=[...model.options].map((op,index)=>({index,value:op.value,name:op.textContent,search:searchKey(op.textContent)}));
        let shown=60;
        function renderList(){
            const q=searchKey(query.value.trim()).replace(/^#/,'');
            const matches=all.filter(row=>!q||row.search.includes(q)||searchKey(row.value)===q);
            list.replaceChildren();
            if(!matches.length)list.append(element('p',t('No matching options.','ما في خيارات مطابقة.')));
            for(const row of matches.slice(0,shown)){
                const opt=button('',()=>{
                    model.selectedIndex=row.index;model.dispatchEvent(new Event('change',{bubbles:true}));finish();
                },'choice-option');
                opt.setAttribute('aria-pressed',String(row.index===model.selectedIndex));
                opt.dataset.choiceValue=row.value;
                if(kind)opt.append(entryArt(kind,Number(row.value),row.name));
                const name=element('bdi',row.name,'choice-item-name'), id=element('small',kind?'#'+row.value:'');id.dir='ltr';opt.append(name,id);list.append(opt);
            }
            if(matches.length>shown)list.append(button(t('Show more','اعرض المزيد'),()=>{const index=shown;shown+=60;renderList();const next=list.querySelectorAll('.choice-option')[index];if(next)focusControl(next);},'quiet'));
        }
        query.addEventListener('input',()=>{shown=60;list.scrollTop=0;renderList();});
        panel.append(heading,query,list,button(t('Cancel','إلغاء'),finish,'choice-cancel'));modal.append(panel);ui.append(modal);renderList();
        focusControl(list.querySelector('[aria-pressed="true"]')||list.querySelector('.choice-option')||query);
    }
    const choose=(key)=>{active=key;say('');render();};
    function restoreCard(){
        const c=card(t('Restore party','استعادة الفريق'),'♟','recovery');
        const meters=runtime.status?.()?.meters||[];
        for(const [i,type] of ['HP','MP','TP'].entries()){
            const r=element('div',null,'stat'), values=meters[i], track=element('span',null,'track'), bar=element('span',null,'line '+type.toLowerCase());
            if(Array.isArray(values)&&values[1]>0){bar.style.width=(100*values[0]/values[1])+'%';track.setAttribute('aria-label',stats[type]+' '+values.join(' / '));}
            else bar.style.width='0%';
            track.append(bar);r.append(pict(type.toLowerCase()),element('b',stats[type]),track);c.append(r);
        }
        c.append(decorate(button(t('Restore now','استعادة الآن'),()=>{if(apply(t('Restore party','استعادة الفريق'),'recover')==='done')render();}),'refresh','↻'));return c;
    }
    function goldCard(compact=false){
        const c=card(t('Currency','العملة'),'◉','money'), balance=rows('gold');
        if(balance.length!==2){c.append(element('p',errors[read('gold')]||errors['map-only']));return c;}
        const amountText=element('small',`${balance[0].toLocaleString()} / ${balance[1].toLocaleString()}`);amountText.dir='ltr';if(!compact)c.append(amountText);else c.title=amountText.textContent;
        const n=field('number',t('Amount','المبلغ'),1000);n.min='1';n.max=Number.MAX_SAFE_INTEGER;
        c.append(n,button(compact?t('+  Add','+  إضافة'):t('Add custom amount','إضافة مبلغ'),()=>{
            const amount=Number(n.value);if(!integer(amount,1,Number.MAX_SAFE_INTEGER))return say(t('Enter a positive whole amount.','اكتب مبلغ صحيح وموجب.'));
            const add=()=>{const result=apply(t('Currency','العملة')+' +'+amount,'gold',0,0,amount);if(result==='done')render();};
            if(amount>1000)confirmProtected(t('Add gold','إضافة فلوس'),add);else add();
        }));if(!compact)c.append(button(t('Fill to game maximum','عبّي لحد اللعبة'),()=>confirmProtected(t('Fill to game maximum','عبّي لحد اللعبة'),()=>{apply(t('Fill to game maximum','عبّي لحد اللعبة'),'max-gold');render();}),'quiet'));return c;
    }
    function actorPanel(id,name){
        body.replaceChildren();const c=card(name,'♟'), skill=select('skill'), effect=select('state');
        const level=field('number',t('Levels to add','المستويات للإضافة'),1), xp=field('number',t('EXP to add','الخبرة للإضافة'),500);
        const perform=(label,key,entry=0,value)=>confirmProtected(label,()=>apply(name+' · '+label,key,entry,id,value));
        c.append(level,button(t('Add levels','أضف مستويات'),()=>integer(Number(level.value),1,10)?perform(t('Add levels','أضف مستويات'),'level',1,Number(level.value)):say(t('Enter 1–10 levels.','اكتب من ١ إلى ١٠ مستويات.'))),
            xp,button(t('Add EXP','أضف خبرة'),()=>integer(Number(xp.value),1,1000000)?perform(t('Add EXP','أضف خبرة'),'exp',1,Number(xp.value)):say(t('Enter 1–1,000,000 EXP.','اكتب من ١ إلى مليون خبرة.'))),
            button(t('Raise to max level','ارفع لأعلى مستوى'),()=>perform(t('Raise to max level','ارفع لأعلى مستوى'),'max-level',1)));
        if(skill.options.length)c.append(withArt('skill',skill),button(t('Learn selected skill','تعلّم المهارة'),()=>perform(t('Learn selected skill','تعلّم المهارة'),'learn-skill',Number(skill.value))));
        if(effect.options.length)c.append(withArt('state',effect),button(t('Apply status','أضف حالة'),()=>perform(t('Apply status','أضف حالة'),'add-state',Number(effect.value))),
            button(t('Remove status','أزل حالة'),()=>perform(t('Remove status','أزل حالة'),'remove-state',Number(effect.value))));
        body.append(c);
    }
    function homeInventory(){
        const c=card(t('Add item','إضافة غرض'),'▣','items'), item=select('item');
        if(!item.options.length){c.append(element('p',t('No supported items in this scene.','ما في أدوات مدعومة بهالمشهد.')));return c;}
        const adjust=element('div',null,'inline'), amount=field('number',t('Quantity','الكمية'),1);amount.min=1;amount.max=99;
        const step=delta=>{amount.value=Math.max(1,Math.min(99,(Number(amount.value)||1)+delta));};
        adjust.dir='ltr';adjust.append(button('−',()=>step(-1)),amount,button('+',()=>step(1)));
        c.append(withArt('item',item),adjust,button(t('Add selected item','إضافة الأداة'),()=>{
            const n=Number(amount.value),id=Number(item.value);if(!integer(n,1,99))return say(t('Enter a quantity from 1 to 99.','اكتب كمية من ١ إلى ٩٩.'));
            const label=item.options[item.selectedIndex].textContent, action=()=>apply(label+' +'+n,'item',id,0,n);
            if(n>10)confirmProtected(label,action);else action();
        }));return c;
    }
    function homeActor(kind){
        const labels={state:[t('Character effects','تأثيرات الشخصيات'),'✦','effects'],progress:[t('Level and EXP','المستوى والخبرة'),'★','level'],skill:[t('Skills','المهارات'),'♧','skills']};
        const c=card(...labels[kind]), actor=select('actor');
        if(!actor.options.length){c.append(element('p',errors[read('actor')]||errors['map-only']));return c;}
        const entry=kind==='progress'?field('number',t('Levels to add','المستويات للإضافة'),1):select(kind);
        if(kind!=='progress'&&!entry.options.length){c.append(element('p',t('Nothing supported in this category.','ما في خيارات مدعومة بهالقسم.')));return c;}
        const action={state:'add-state',progress:'level',skill:'learn-skill'}[kind];
        const label={state:t('Apply','طبّق'),progress:t('Level up','ترقية'),skill:t('Learn','تعلّم')}[kind];
        const targets=element('div',null,'action-targets');targets.append(kind==='progress'?entry:withArt(kind,entry),withArt('actor',actor));
        c.append(targets,button(label,()=>{
            const id=kind==='progress'?1:Number(entry.value), primary=Number(actor.value), count=kind==='progress'?Number(entry.value):undefined;
            if(kind==='progress'&&!integer(count,1,10))return say(t('Enter 1–10 levels.','اكتب من ١ إلى ١٠ مستويات.'));
            confirmProtected(labels[kind][0],()=>apply(labels[kind][0],action,id,primary,count));
        }));return c;
    }
    function lookupCard(title,icon,items){const c=card(title,icon);for(const kind of items)c.append(button(kinds[kind],()=>searchPanel(kind),'quiet'));return c;}
    function searchPanel(kind){
        body.replaceChildren();const c=card(kinds[kind],'⌕'), data=read(kind);
        const fieldSearch=field('search',t('Search by name or ID','ابحث بالاسم أو الرقم'));fieldSearch.placeholder=t('Search by name or ID…','ابحث بالاسم أو الرقم…');
        const list=element('div',null,'entries'); c.append(fieldSearch,list);body.append(c);
        const update=()=>{
            list.replaceChildren();const q=searchKey(fieldSearch.value.trim()).replace(/^#/,'');
            const matches=Array.isArray(data)?data.filter(row=>searchKey(row[1]).includes(q)||String(row[0])===q):[];
            for(const [id,name,value] of matches){
                const row=element('div',null,'entry');if(['actor','item','weapon','armor','state','skill'].includes(kind))row.append(entryArt(kind,id,name));row.append(element('strong',name),element('small',`#${id}`));
                if(kind==='switch')row.append(element('b',value?t('On','شغّال'):t('Off','مطفي')));
                if(kind==='variable')row.append(element('b',String(value)));
                if(kind==='actor')row.append(element('small',t('Level ','المستوى ')+value),button(t('Edit character','تعديل الشخصية'),()=>actorPanel(id,name),'quiet'));
                if(kind==='switch')row.append(button(t('Toggle','غيّر الحالة'),()=>confirmProtected(name,()=>{
                    const result=apply(name,kind,id,0,value===1?0:1,value);if(result==='done')searchPanel(kind);
                }),'quiet'));
                if(kind==='variable'){
                    const next=field('number',name,value);
                    row.append(next,button(t('Apply','طبّق'),()=>{
                        const v=Number(next.value);if(next.value===''||!integer(v,-1000000,1000000))return say(t('Enter a supported whole number.','اكتب قيمة صحيحة ومدعومة.'));
                        confirmProtected(name,()=>{if(apply(name,kind,id,0,v,value)==='done')searchPanel(kind);});
                    },'quiet'));
                }
                if(['item','weapon','armor'].includes(kind)){
                    if(kind==='item')row.append(button(t('Add one','إضافة قطعة'),()=>apply(name+' +1',kind,id,0,1),'quiet'));
                    const n=field('number',t('Quantity','الكمية'),1);n.min=1;n.max=99;
                    row.append(n,button(t('Add quantity','أضف الكمية'),()=>{
                        const amount=Number(n.value);if(!integer(amount,1,99))return say(t('Enter a quantity from 1 to 99.','اكتب كمية من ١ إلى ٩٩.'));
                        const add=()=>apply(name+' +'+amount,kind,id,0,amount);if(amount>10)confirmProtected(name,add);else add();
                    },'quiet'));
                }
                list.append(row);
            }
            if(!matches.length)list.append(element('p',errors[data]||t('No supported matches.','لا توجد نتائج مدعومة.')));
        };
        fieldSearch.addEventListener('input',update);update();
    }
    function modePanel(keys){
        const c=element('div',null,'modegrid'), data=read('modes');
        if(!Array.isArray(data)){c.append(element('p',errors[data]||errors.unavailable));return c;}
        for(const key of keys){
            const i=modeIndex(key);if(i<0)continue;const [,title]=modes[i];
            if(!integer(data[i],0,key==='speed'?2:1))continue;
            const row=element('label',null,'mode');row.append(pict(key,key==='one-hit'?'⚔':''),element('span',title));
            if(key==='speed'){
                const choices=element('select');for(const [v,txt] of [[0,t('Normal','عادي')],[1,'1.25×'],[2,'1.5×']]){const option=element('option',txt);option.value=v;choices.append(option);}
                choices.setAttribute('aria-label',title);choices.value=String(data[i]);choices.addEventListener('change',()=>{if(apply(title,key,0,0,Number(choices.value))!=='done')choices.value=String(rows('modes')[i]??0);});row.append(choiceButton(choices));
            }else{
                const toggle=field('checkbox',title);toggle.className='toggle';toggle.checked=data[i]===1;
                toggle.addEventListener('change',()=>{if(apply(title,key,0,0,toggle.checked?1:0)!=='done')toggle.checked=rows('modes')[i]===1;});row.append(toggle);
            }c.append(row);
        }return c;
    }
    function presetPanel(){
        const c=card(t('Session presets','إعدادات جاهزة للجلسة'),'▤'), box=element('textarea');box.setAttribute('aria-label',t('Preset text','نص الإعداد'));box.maxLength=3000;bindText(box,'preset',t('Preset text','نص الإعداد'),3000);
        function current(){const states=rows('modes'), values={};for(const [i,[mode]] of modes.entries())if(integer(states[i],0,mode==='speed'?2:1))values[mode]=states[i];return JSON.stringify({format:'PadPort cheat modes',version:1,values});}
        function readPreset(text){
            if(typeof text!=='string'||text.length>3000)throw Error('size');const p=JSON.parse(text);
            if(!p||p.format!=='PadPort cheat modes'||p.version!==1||!p.values||typeof p.values!=='object'||Array.isArray(p.values))throw Error('format');
            const entries=Object.entries(p.values);if(!entries.length||entries.length>modes.length||!entries.every(([k,v])=>modeNames.has(k)&&integer(v,0,k==='speed'?2:1)))throw Error('value');return entries;
        }
        const invalid=()=>say(t('Invalid or unsupported preset. Nothing changed.','الإعداد غير صالح أو غير مدعوم. ما تغيّر شي.'));
        c.append(element('p',t('Presets change session switches only. No currencies, XP, relationships or saves.','هالإعدادات تغيّر أوضاع الجلسة فقط، من دون الفلوس أو الخبرة أو العلاقات أو ملفات الحفظ.')),
            button(t('Save current switches','احفظ الأوضاع الحالية'),()=>{
                try{const data=current();readPreset(data);localStorage.setItem(presetKey,data);box.value=data;say(t('Preset saved for this game renderer.','انحفظ الإعداد بهاي اللعبة والمحرّك.'));}catch(_){invalid();}
            }),button(t('Load saved preset','حمّل الإعداد المحفوظ'),()=>{
                try{const data=localStorage.getItem(presetKey);readPreset(data);box.value=data;say(t('Preset loaded. Apply to use it.','تحمّل الإعداد. اضغط طبّق لتشغّله.'));}catch(_){invalid();}
            }),box,button(t('Apply pasted or loaded preset','طبّق الإعداد الملصوق أو المحفوظ'),()=>{
                let entries;try{entries=readPreset(box.value);}catch(_){invalid();return;}
                const states=read('modes');if(!Array.isArray(states)||entries.some(([key])=>!integer(states[modeIndex(key)],0,key==='speed'?2:1)))return invalid();
                const applied=[];for(const [key,value] of entries){const old=states[modeIndex(key)];if(old===value)continue;
                    if(runtime.apply(key,0,0,value)!=='done'){
                        let rolledBack=true;for(const [k,v] of applied.reverse())if(runtime.apply(k,0,0,v)!=='done')rolledBack=false;
                        return rolledBack?invalid():say(t('Not all modes could be restored. Return to normal to clear them.','ما رجعت كل الأوضاع. اضغط رجّع اللعب طبيعي لإطفائها.'));
                    }applied.push([key,old]);
                }
                undoState=null;log(t('Applied session preset','تطبيق إعداد جاهز للجلسة'));say(errors.done);
            }));return c;
    }
    const relNames={love:t('Love','المحبة'),friendship:t('Friendship','الصداقة'),trust:t('Trust','الثقة'),hate:t('Hate','الكراهية'),respect:t('Respect','الاحترام')};
    const relIcons={love:'♥',friendship:'⚭',trust:'⬟',hate:'♦',respect:'★'};
    let relationshipID=0,relationshipQuery='',relationshipSort='type';
    function crop(bitmap,place,x,y,w,h){
        bitmap?.addLoadListener?.(()=>{
            try{
                if(!Number.isInteger(w)||!Number.isInteger(h)||w<=0||h<=0||w>256||h>256)return;
                const image=bitmap.canvas||bitmap._canvas||bitmap._image;
                if(!image||x+w>(bitmap.width||image.width)||y+h>(bitmap.height||image.height))return;
                const c=element('canvas');c.width=w;c.height=h;c.getContext('2d').drawImage(image,x,y,w,h,0,0,w,h);place.replaceChildren(c);
            }catch(_){}
        });
    }
    function face(row){
        const p=element('span',limited(row.name,1),'portrait');p.setAttribute('aria-hidden','true');
        try{
            if(row.face&&artFiles.has(row.face.toLowerCase())&&window.ImageManager?.loadFace){
                const bitmap=window.ImageManager.loadFace(row.face), width=window.ImageManager.faceWidth||window.Window_Base?._faceWidth||144,
                    height=window.ImageManager.faceHeight||window.Window_Base?._faceHeight||144;
                crop(bitmap,p,row.faceIndex%4*width,Math.floor(row.faceIndex/4)*height,width,height);
            }
        }catch(_){}
        return p;
    }
    function entryArt(kind,id,name){
        const info=runtime.art?.(kind,id);
        if(kind==='actor')return face({name,...info});
        const p=element('span',null,'db-icon');p.setAttribute('aria-hidden','true');
        try{
            if(info?.iconIndex&&artFiles.has('%iconset')&&window.ImageManager?.loadSystem){
                const width=window.ImageManager.iconWidth||window.Window_Base?._iconWidth||32,
                    height=window.ImageManager.iconHeight||window.Window_Base?._iconHeight||32;
                crop(window.ImageManager.loadSystem('IconSet'),p,info.iconIndex%16*width,Math.floor(info.iconIndex/16)*height,width,height);
            }
        }catch(_){}
        return p;
    }
    function withArt(kind,dropdown){
        const wrap=element('div',null,'select-art'), preview=element('span',null,'art-preview');wrap.append(preview,choiceButton(dropdown,kind));
        const display=()=>{const choice=dropdown.selectedOptions[0];preview.replaceChildren();if(choice)preview.append(entryArt(kind,Number(choice.value),choice.textContent));};
        dropdown.addEventListener('change',display);display();return wrap;
    }
    function relationPanel(){
        const banner=card(t('Character Relationship Editor','محرّر علاقات الشخصيات'),'♥','relation-banner');banner.classList.add('rel-banner');
        banner.append(element('small',t('Live values from this game','عرض وتعديل مستوى علاقاتك مع الشخصيات المدعومة.')));body.append(banner);
        const split=element('div',null,'relationcols'), left=card(t('Characters','الشخصيات'),'♟'), right=card(t('Relationship details','تفاصيل العلاقة'),'♡');
        const toolbar=element('div',null,'rel-toolbar'), query=field('search',t('Search character','ابحث عن شخصية'),relationshipQuery);
        query.placeholder=t('Search character…','ابحث عن شخصية…');const sort=element('select');sort.setAttribute('aria-label',t('Sort relationships','ترتيب العلاقات'));
        for(const [v,l] of [['type',t('By relationship','حسب العلاقة')],['name',t('By character','حسب الشخصية')],['value',t('Highest value first','أعلى قيمة أولاً')]]){const option=element('option',l);option.value=v;sort.append(option);}
        sort.value=relationshipSort;query.dir=ar?'rtl':'ltr';sort.dir=ar?'rtl':'ltr';const searchbox=element('div',null,'rel-search');searchbox.append(element('span','⌕'),query);toolbar.append(searchbox,element('span',t('Sort:','الترتيب:')),choiceButton(sort));body.append(toolbar,split);
        split.append(left,right);
        const roster=element('div',null,'rel-roster');left.append(roster);
        const renderRows=()=>{
            roster.replaceChildren();const data=runtime.relationships?.()||[];
            const filter=relationshipQuery.trim().toLocaleLowerCase();const matches=data.filter(r=>r.name.toLocaleLowerCase().includes(filter)||relNames[r.kind]?.toLocaleLowerCase().includes(filter));
            matches.sort((a,b)=>relationshipSort==='value'?b.value-a.value:relationshipSort==='name'?a.name.localeCompare(b.name):['love','friendship','respect','trust','hate'].indexOf(a.kind)-['love','friendship','respect','trust','hate'].indexOf(b.kind)||a.name.localeCompare(b.name));
            if(!data.length){roster.append(element('p',t('No supported relationship mapping for this game.','ما في ربط مدعوم لنظام العلاقات في هاللعبة.')));return [];}
            if(!matches.length){roster.append(element('p',t('No matching characters.','ما في شخصيات مطابقة.')));return [];}
            if(!matches.some(r=>r.id===relationshipID))relationshipID=matches[0].id;
            for(const row of matches){
                const r=button('',()=>{relationshipID=row.id;renderRows();renderDetail(row.id);},'rel-row');r.setAttribute('aria-pressed',String(row.id===relationshipID));
                const p=face(row),label=element('span');label.append(element('b',row.name),element('small',relNames[row.kind]));
                const value=element('b',null,'rel-value');value.append(pict(row.kind,relIcons[row.kind]),element('span',row.value));
                r.append(p,label,value,element('span',t('Edit ›','تعديل ›'),'rel-edit'));roster.append(r);
            }
            return matches;
        };
        const renderDetail=id=>{
            right.replaceChildren();const row=(runtime.relationships?.()||[]).find(r=>r.id===id);
            if(!row){right.append(element('h3',t('Relationship details','تفاصيل العلاقة')),element('p',t('MV and MZ do not share one built-in relationship system. No values were guessed.','محركا MV وMZ ما عندهم نظام علاقات موحّد. ما عرضنا أي قيم تخمينية.')));return;}
            const hero=element('div',null,'rel-hero'), identity=element('span');const kindLabel=element('small',relNames[row.kind]);kindLabel.prepend(pict(row.kind,relIcons[row.kind]));identity.append(element('strong',row.name),kindLabel);hero.append(face(row),identity);
            const meter=element('strong',null,'rel-number'), meterValue=element('span',row.value);meter.append(pict(row.kind,relIcons[row.kind]),meterValue,element('small',' / '+row.max));meter.dir='ltr';
            const slider=field('range',relNames[row.kind],row.value);slider.min=row.min;slider.max=row.max;slider.dir='ltr';
            const n=field('number',t('Relationship value','مستوى العلاقة'),row.value);n.min=row.min;n.max=row.max;
            slider.style.setProperty('--fill',100*(row.value-row.min)/(row.max-row.min)+'%');
            const readDraft=x=>{if(x==='')return null;const v=Number(x);return integer(v,row.min,row.max)?v:null;};
            const change=v=>{const next=Math.max(row.min,Math.min(row.max,v));n.value=next;slider.value=next;meterValue.textContent=next;slider.style.setProperty('--fill',100*(next-row.min)/(row.max-row.min)+'%');};
            slider.addEventListener('input',()=>change(Number(slider.value)));n.addEventListener('input',()=>{const v=readDraft(n.value);if(v!==null)change(v);});
            const step=element('div',null,'rel-value-buttons');step.dir='ltr';step.append(button('−',()=>change((readDraft(n.value)??row.value)-1)),n,button('+',()=>change((readDraft(n.value)??row.value)+1)));
            const steps=element('div',null,'rel-steps');steps.dir='ltr';for(const d of [-10,-1,1,10])steps.append(button(d>0?'+'+d:String(d),()=>change((readDraft(n.value)??row.value)+d)));
            const pin=element('label',null,'rel-pin');const pinBox=field('checkbox',t('Pin value','تثبيت القيمة'));pinBox.checked=row.pinned;pinBox.addEventListener('change',()=>{
                const intent=pinBox.checked;pinBox.checked=row.pinned;
                const commit=()=>{if(apply(row.name+' · '+t('Pin value','تثبيت القيمة'),'pin-relationship',row.id,0,intent?1:0,row.value)==='done'){renderRows();renderDetail(row.id);}};
                if(intent)confirmProtected(t('Pin value','تثبيت القيمة'),commit);else commit();
            });pin.append(pinBox,pict('pin','♙'),element('span',t('Pin value','تثبيت القيمة')));
            const actions=element('div',null,'rel-actions');
            const perform=(v,label)=>{if(v===null)return say(t('Value is outside the supported range.','القيمة خارج المدى المدعوم.'));
                if(apply(row.name+' · '+label,'relationship',row.id,0,v,row.value)==='done'){renderRows();renderDetail(row.id);}};
            actions.append(button(t('↶ Restore original','↶ إعادة الضبط'),()=>confirmProtected(t('Restore original value','استرجاع القيمة الأصلية'),()=>perform(row.original,t('Restore original','استرجاع الأصل')))),
                button(t('✓ Apply value','✓ حفظ التغييرات'),()=>{const v=readDraft(n.value);confirmProtected(t('Change relationship','تعديل العلاقة'),()=>perform(v,relNames[row.kind]));}));
            right.append(hero,element('small',t('Current relationship','مستوى العلاقة الحالي:')),meter,slider,step,steps,pin,actions);
        };
        const update=()=>{const matches=renderRows();renderDetail(matches.length?relationshipID:0);};
        query.addEventListener('input',()=>{relationshipQuery=query.value;update();});sort.addEventListener('change',()=>{relationshipSort=sort.value;update();});update();
        const info=element('p',t('ⓘ Relationship systems differ by game. Only verified mappings can be edited.','ⓘ نظام العلاقات بيختلف من لعبة للثانية. التعديل بس للبيانات المرتبطة والمدعومة.'),'relation-note');body.append(info);
    }
    const npcStats=[t('Max HP','الصحة القصوى'),t('Max MP','السحر الأقصى'),t('Attack','الهجوم'),t('Defense','الدفاع'),
        t('Magic attack','الهجوم السحري'),t('Magic defense','الدفاع السحري'),t('Agility','الرشاقة'),t('Luck','الحظ')];
    function npcCard(){
        const panel=card(t('Non-playable characters','إحصائيات الشخصيات غير القابلة للعب'),'♟'), data=rows('npc');
        if(!Array.isArray(data)||!data.length){
            panel.append(element('p',t('No non-playable characters with editable stats in this game.','هاي اللعبة ما فيها شخصيات غير قابلة للعب بإحصائيات قابلة للتعديل.')));
            return panel;
        }
        const who=element('select');who.setAttribute('aria-label',t('Character','الشخصية'));
        for(const row of data){const op=element('option',limited(row[1],60)+(row[4]?' · '+limited(row[4],40):''));op.value=String(row[0]);who.append(op);}
        const stat=element('select');stat.setAttribute('aria-label',t('Stat','الإحصائية'));
        npcStats.forEach((label,index)=>{const op=element('option',label);op.value=String(index);stat.append(op);});
        const value=field('number',t('Value','القيمة'),'');
        const show=()=>{const row=data.find(r=>String(r[0])===who.value);if(row)value.value=String(row[3][Number(stat.value)]||0);};
        who.addEventListener('change',show);stat.addEventListener('change',show);show();
        panel.append(who,stat,value,button(t('✓ Apply','✓ طبّق'),()=>{
            const row=data.find(r=>String(r[0])===who.value), wanted=Number(value.value);
            if(!row||!integer(wanted,0,999999))return say(t('Enter a whole number from 0 to 999999.','اكتب عدداً صحيحاً من 0 إلى 999999.'));
            const outcome=apply(row[1]+' · '+npcStats[Number(stat.value)],'npc-stat',row[0],Number(stat.value),wanted,row[3][Number(stat.value)]);
            say(errors[outcome]||errors.unavailable);
            if(outcome==='done')render();
        }));
        panel.append(element('p',t('Changes last for this session; the save file is only written when the game saves itself.','التغيير بيمشي لهالجلسة بس؛ ملف الحفظ ما بينكتب إلا لما اللعبة تحفظ.')),'npc-note');
        return panel;
    }
    function setDesign(next){
        design=next==='old'?'old':'new';
        try{localStorage.setItem(designKey,design);}catch(_){}
        if(ui)ui.dataset.design=design;
        render();
        say(design==='old'?t('Classic cheat menu.','قائمة الغش القديمة.'):t('New cheat menu.','قائمة الغش الجديدة.'));
    }
    function designCard(){
        const panel=card(t('Cheat menu look','شكل قائمة الغش'),'⚙');
        panel.append(element('small',t('Switches this cheat menu only, not the rest of the app.','يبدّل قائمة الغش بس، مو باقي التطبيق.')));
        const toggle=button(t(design==='old'?'Use the new design':'Use the classic design',
            design==='old'?'رجّع التصميم الجديد':'استخدم التصميم القديم'),()=>setDesign(design==='old'?'new':'old'));
        toggle.dataset.designSwitch='1';panel.append(toggle);
        return panel;
    }
    function render(){
        if(!host)return;body.replaceChildren();ui.dataset.view=active;
        for(const b of ui.querySelectorAll('[data-section]'))b.setAttribute('aria-pressed',String(b.dataset.section===active));
        if(active==='home'){
            const grid=element('div',null,'cards');grid.append(restoreCard(),goldCard(true),homeInventory(),homeActor('state'),homeActor('progress'),homeActor('skill'));
            body.append(grid,modePanel(['guard','strong-hits','encounters','double-xp','free-skills','no-ambush','keep-items','speed']));
        }else if(active==='party')body.append(restoreCard(),lookupCard(t('Party data','بيانات الفريق'),'♟',['actor','state']));
        else if(active==='actors')searchPanel('actor');
        else if(active==='inventory')body.append(goldCard(),lookupCard(t('Inventory','المخزون'),'▣',['item','weapon','armor']));
        else if(active==='relations')relationPanel();
        else if(active==='progress')body.append(lookupCard(t('Progression','التطوير'),'★',['actor','skill']));
        else if(active==='battle')body.append(restoreCard(),modePanel(modes.filter(x=>!['encounters','speed'].includes(x[0])).map(x=>x[0])));
        else if(active==='world')body.append(modePanel(['encounters','speed','no-ambush']));
        else {
            const edits=card(t('Live Game Editor','محرّر اللعبة المباشر'),'⌕');for(const kind of ['actor','item','weapon','armor','variable','switch'])edits.append(button(kinds[kind],()=>searchPanel(kind),'quiet'));
            const journal=card(t('This session’s edits','سجل تعديلات الجلسة'),'↶');journal.append(button(t('Undo last safe edit','تراجع عن آخر تعديل آمن'),undo));
            for(const item of history)journal.append(element('div',item,'entry'));
            if(typeof window.PadPortHost?.cheatBackupExport==='function')journal.append(button(t('Export latest pre-edit backup','صدّر آخر نسخة قبل التعديل'),()=>window.PadPortHost.cheatBackupExport()));
            body.append(edits,npcCard(),presetPanel(),designCard(),journal);
        }
    }
    const controlSelector='button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled)';
    function controls(){return [...(ui.querySelector('.veil')||ui).querySelectorAll(controlSelector)].filter(e=>e.getClientRects().length);}
    function focusControl(node){
        ui.querySelector('[data-menu-focus]')?.removeAttribute('data-menu-focus');
        if(!node)return;node.setAttribute('data-menu-focus','');node.focus({preventScroll:true});node.scrollIntoView({block:'nearest',inline:'nearest'});
    }
    function navigate(action){
        if(!host)return false;
        if(action==='back')return back();
        const targets=controls();if(!targets.length)return false;
        const current=host.shadowRoot.activeElement;
        if(!targets.includes(current)){focusControl(ui.querySelector('nav [aria-pressed=true]')&& !ui.querySelector('.veil')?ui.querySelector('nav [aria-pressed=true]'):targets[0]);return true;}
        if(action==='ok'){
            if(current.matches('button,[type=checkbox],[data-native-edit]'))current.click();
            if(host&&!controls().includes(host.shadowRoot.activeElement))focusControl(ui.querySelector('nav [aria-pressed=true]')||controls()[0]);
            return true;
        }
        if(action==='next'||action==='prev'){focusControl(targets[(targets.indexOf(current)+targets.length+(action==='next'?1:-1))%targets.length]);return true;}
        if(!['up','down','left','right'].includes(action))return false;
        if((action==='left'||action==='right')&&current.matches('select')){
            const next=current.selectedIndex+(action==='left'?-1:1);
            if(next>=0&&next<current.options.length){current.selectedIndex=next;current.dispatchEvent(new Event('change',{bubbles:true}));}return true;
        }
        if((action==='left'||action==='right')&&current.matches('input[type=range]')){
            if(action==='left')current.stepDown();else current.stepUp();current.dispatchEvent(new Event('input',{bubbles:true}));return true;
        }
        const center=e=>{const r=e.getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2];};
        const [x,y]=center(current), horizontal=action==='left'||action==='right', direction=action==='up'||action==='left'?-1:1;
        let best=null, score=Infinity;
        for(const target of targets){
            if(target===current)continue;const [a,b]=center(target), primary=(horizontal?a-x:b-y)*direction, cross=Math.abs(horizontal?b-y:a-x);
            if(primary<7)continue;const value=primary+cross*3;
            if(value<score){best=target;score=value;}
        }
        if(best)focusControl(best);return true;
    }
    function keys(event){
        if(!host)return;
        // The window capture listener blocks game handlers without disabling text entry defaults.
        event.stopImmediatePropagation();if(event.type!=='keydown')return;
        const k=event.key, current=host.shadowRoot.activeElement;
        if(k==='Escape'){event.preventDefault();if(!event.repeat)navigate('back');return;}
        if(k==='Tab'){event.preventDefault();navigate(event.shiftKey?'prev':'next');return;}
        if(current?.matches(':not([data-native-edit]):is(select,textarea,input:not([type=checkbox]):not([type=range]))'))return;
        const action={ArrowUp:'up',ArrowDown:'down',ArrowLeft:'left',ArrowRight:'right',Enter:'ok',' ':'ok'}[k];
        if(action){event.preventDefault();if(action!=='ok'||!event.repeat)navigate(action);}
    }
    function close(){
        if(!host)return;
        host.remove();host=null;pendingText=null;dismissChoice=null;window.removeEventListener('keydown',keys,true);window.removeEventListener('keyup',keys,true);
        try{window.PadPortHost?.cheatOverlay?.(false);}catch(_){}
        try{triggerFocus?.focus?.({preventScroll:true});}catch(_){}
        window.PadPort?.resume?.();
    }
    function back(){const modal=ui?.querySelector('.veil');if(host&&modal){if(modal.classList.contains('choice-veil')&&dismissChoice)dismissChoice();else modal.remove();return true;}if(!host)return false;close();return true;}
    function open(){
        if(host)return true;if(!document.body)return false;
        window.PadPort?.pause?.();triggerFocus=document.activeElement;active='home';
        host=element('div');
        // Stop at the overlay boundary, without preventDefault: stock MV/MZ document touch handlers suppress synthesized clicks.
        for(const type of ['touchstart','touchmove','touchend','touchcancel','pointerdown','pointermove','pointerup','pointercancel','mousedown','mousemove','mouseup','click','dblclick','contextmenu','wheel'])
            host.addEventListener(type,event=>event.stopPropagation());
        host.id='padport-cheat-engine';host.lang=ar?'ar':'en';host.style.cssText='position:fixed;inset:0;z-index:2147483647';
        host.addEventListener('pointerdown',()=>ui.querySelector('[data-menu-focus]')?.removeAttribute('data-menu-focus'));
        const shadow=host.attachShadow({mode:'open'}), style=element('style',STYLES);shadow.append(style);
        ui=element('section',null,'shell');ui.dataset.design=design;ui.tabIndex=-1;ui.setAttribute('role','dialog');ui.setAttribute('aria-modal','true');ui.setAttribute('aria-label',t('Cheat center','مركز الغش'));
        const title=element('header'), name=element('h2');name.append(element('bdi',limited(config.title,90)),element('span',' | '+t('Cheat center','مركز الغش')));name.dir=ar?'rtl':'ltr';
        const chips=element('div',null,'chips');const engineChip=element('b','MV / MZ');engineChip.title=config.engine;engineChip.prepend(element('i','✦'));chips.append(engineChip,element('b',t('In game','داخل اللعبة')),element('b',limited(config.appVersion,25)));
        const closeTop=decorate(button('',close,'cross'),'close','×');closeTop.setAttribute('aria-label',t('Close','إغلاق'));title.append(name,chips,closeTop);
        const main=element('div',null,'interior'),rail=element('nav');rail.setAttribute('aria-label',t('Cheat sections','أقسام الغش'));
        for(const [id,icon,label] of nav){const b=button('',()=>choose(id));b.dataset.section=id;b.append(pict(id,icon),element('span',label));b.querySelector('span:last-child').dir=ar?'rtl':'ltr';rail.append(b);}
        body=element('main');body.dir=ar?'rtl':'ltr';main.append(rail,body);
        const foot=element('footer');notice=element('div',null,'notice');notice.dir=ar?'rtl':'ltr';notice.setAttribute('role','status');notice.setAttribute('aria-live','polite');
        foot.append(decorate(button(t('Close','إغلاق'),close),'footer-close','×'),notice,decorate(button(t('Stop all modes','إيقاف كل الأوضاع'),()=>{apply(t('Return to normal','رجّع اللعب طبيعي'),'reset-modes');render();}),'reset','⊘'));
        ui.append(title,main,foot);shadow.append(ui);document.body.append(host);
        window.addEventListener('keydown',keys,true);window.addEventListener('keyup',keys,true);render();ui.focus();window.PadPortHost?.cheatOverlay?.(true);return true;
    }
    const STYLES=`
    .shell button.choice-trigger{width:100%;min-width:0;min-height:2em;padding:.18em .43em;background:#10091e;border-color:#634488;display:flex;align-items:center;justify-content:space-between;gap:.24em;text-align:start}
    .choice-label{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;min-width:0}.choice-arrow{color:#e3bee9;flex:none}
    .select-art .choice-trigger,.action-targets .choice-trigger{min-width:0;flex:1}.mode .choice-trigger{width:auto}.rel-toolbar .choice-trigger{min-width:8em}
    .choice-veil .choice-panel{width:min(90%,560px);height:min(90%,520px);min-height:0;display:grid;grid-template-rows:auto auto minmax(0,1fr) auto;gap:.42em;padding:.62em;background:#211137;border:1px solid #ad65d5;border-radius:.73em;box-shadow:0 0 1.4em #a553e275}
    .choice-panel h3{margin:0;padding:.1em .25em;color:#edccfb}.choice-panel input{width:100%;border:1px solid #78509b;background:#11091f;color:#fff;border-radius:.38em;padding:.35em .55em}
    .choice-list{display:flex;flex-direction:column;align-items:stretch;gap:.23em;overflow:auto;overscroll-behavior:contain;min-height:0;padding:.14em}
    .choice-list .choice-option{display:flex;align-items:center;text-align:start;gap:.55em;min-height:2.35em;flex:none;background:#24143f;padding:.24em .5em}.choice-option .db-icon:empty{display:none}.choice-option .choice-item-name{min-width:0;flex:1;overflow-wrap:anywhere}.choice-option small{flex:none;color:#d8bde7}
    .choice-list .choice-option[aria-pressed=true]{border-color:#e5a6ff;background:#4d2673}.choice-cancel{justify-self:end;min-width:6em}

    :host{font-family:system-ui,Arial,sans-serif;color:#f4e9ff;background:#10062355;display:grid;place-items:center;box-sizing:border-box}
    *,*::before,*::after{box-sizing:border-box}button,input,select{font:inherit}button{cursor:pointer}
    .shell{position:relative;width:min(68vw,1060px);height:min(86vh,730px);transform:translate(2.5vw,-3vh);display:grid;grid-template-rows:auto minmax(0,1fr) auto;
      background:radial-gradient(ellipse at 17% 0,#28124b 0%,#150a30 38%,#10091f 100%);border:2px solid #b868ea;border-radius:24px;
      box-shadow:0 0 0 3px #532480,0 0 26px #7616ad88,inset 0 0 18px #5c249277;overflow:hidden;font-size:clamp(11px,1.2vw,19px)}
    .shell[data-view=relations]{width:min(72vw,1060px);height:min(89vh,735px);transform:translate(2vw,-3vh)}
    header::after{content:"";position:absolute;bottom:-1px;left:0;right:0;height:5px;pointer-events:none;background:linear-gradient(90deg,#8251bf 0 17%,transparent 30% 70%,#8251bf 83% 100%);clip-path:polygon(0 40%,16% 40%,18% 0,20% 40%,80% 40%,82% 0,84% 40%,100% 40%,100% 80%,84% 80%,82% 40%,80% 80%,20% 80%,18% 40%,16% 80%,0 80%)}
    header{text-align:center;position:relative;padding:.6em 2.8em .55em;border-bottom:1px solid #6a339a;background:linear-gradient(90deg,transparent,#48196450,transparent)}
    h2{margin:0;color:#f0cafd;font:700 1.6em Georgia,serif;text-shadow:0 0 12px #c95bff;line-height:1.2;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
    .chips{display:flex;justify-content:center;gap:.5em;margin-top:.35em;font-size:.78em}.chips b{padding:.12em .7em;border:1px solid #633294;border-radius:5em}.chips b:nth-child(2){color:#a8f9a4}.chips b:empty{display:none}
    .cross{position:absolute;right:.5em;top:.15em;font-size:1.6em;padding:0 .23em!important;border:0!important;background:none!important;color:#edbaff!important}
    .interior{display:grid;min-height:0;grid-template-columns:19% minmax(0,1fr);gap:.55em;padding:.55em .6em}
    nav{min-height:0;overflow-y:auto;overflow-x:hidden;border-right:1px solid #39235c;padding:.2em .4em .2em 0;display:flex;flex-direction:column;gap:.25em}
    button{border:1px solid #7b46a9;border-radius:.65em;background:linear-gradient(180deg,#4e2183,#2a114d);color:#f8eaff;padding:.33em .65em;min-height:2em}
    button:hover,button:focus-visible{border-color:#e2a2ff;outline:2px solid #d48cff;outline-offset:-2px}.quiet{background:#211137;border-color:#594275}
    nav button{display:flex;gap:.65em;align-items:center;text-align:start;border-color:transparent;background:none;min-height:2.52em;white-space:normal;line-height:1.12;padding:.2em .45em}
    nav span{min-width:0;overflow-wrap:anywhere}nav b{font-size:1.4em;color:#dea7fa;line-height:1;min-width:1.05em}nav [aria-pressed=true]{background:linear-gradient(90deg,#2e1459,#6819c7);border:1px solid #b778ee;box-shadow:0 0 10px #984de566;border-start-end-radius:1.1em;border-end-end-radius:1.1em}
    main{min-width:0;overflow:auto;overscroll-behavior:contain;padding:.08em .12em;display:grid;align-content:start;gap:.6em;scrollbar-color:#8c50bf #1b0e2d}
    .cards{display:grid;direction:ltr;grid-template-columns:repeat(3,minmax(0,1fr));gap:.56em}main[dir=rtl] :is(.cards,.relationcols) .card{direction:rtl}.card{padding:.58em;border:1px solid #54366e;border-radius:.75em;background:linear-gradient(155deg,#281944,#160e2c);display:grid;gap:.32em;align-content:start;min-width:0;box-shadow:inset 0 0 15px #36214c60}
    .card h3{display:flex;gap:.46em;align-items:center;margin:0 0 .1em;line-height:1.16;font-size:1.04em}.glyph{color:#e2acfd;font-size:1.4em;line-height:1}.card:nth-child(2) .glyph,.card:nth-child(3) .glyph{color:#ffcf72}
    p,small{color:#d1bee2;margin:.3em 0}.card input,.card select,.card textarea,.mode select{width:100%;min-height:2em;padding:.18em .38em;background:#10091e;color:#f7eeff;border:1px solid #634488;border-radius:.45em}
    .stat{direction:ltr;display:grid;grid-template-columns:2.2em 1fr;align-items:center;font-size:.8em;padding:.02em .15em}.track{display:block;background:#34244a;border-radius:1em;height:.42em;overflow:hidden}.line{display:block;height:.42em;border-radius:1em;background:#4ad978}.line.mp{background:#5ccef8}.line.tp{background:#94e982}
    .modegrid{display:grid;direction:rtl;grid-template-columns:repeat(2,minmax(0,1fr));column-gap:.6em;padding:.3em .55em;background:#170b2b;border:1px solid #4c3067;border-radius:.8em}
    .mode{display:flex;direction:ltr;justify-content:space-between;align-items:center;gap:.4em;min-height:1.9em;padding:.13em .3em;border-bottom:1px solid #3d2555;font-size:.9em}.mode select{width:auto;min-height:1.65em;font-size:.95em}
    .toggle{appearance:none;width:2.65em;height:1.35em;flex:none;border-radius:2em;background:#65518c;border:1px solid #a58abe;position:relative;margin:.08em;cursor:pointer}.toggle::after{content:'';height:1.02em;width:1.02em;top:.1em;left:.12em;border-radius:50%;background:#fff;position:absolute}.toggle:checked{background:#57c965}.toggle:checked::after{left:1.38em}.toggle:focus-visible{outline:2px solid #eebcff}
    footer{border-top:1px solid #603386;padding:.48em .75em;display:grid;grid-template-columns:1fr 2fr 1fr;gap:.6em;align-items:center;text-align:center;background:#180a2e}.notice{font-size:.76em;color:#e9d2ff;overflow-wrap:anywhere}
    .veil{position:absolute;inset:0;z-index:3;display:grid;place-items:center;background:#0a0519bb}.veil .card{width:min(90%,420px);padding:1em;gap:.7em}.entry input{max-width:6em}.select-art{display:flex;align-items:center;gap:.35em;min-width:0}.select-art select{min-width:0}.art-preview{flex:none}.db-icon{display:grid;place-items:center;border-radius:.25em;background:#291a42;width:1.6em;height:1.6em;flex:none}.db-icon:empty{display:none}.db-icon canvas{display:block;width:100%;height:100%;image-rendering:pixelated}.entry .portrait,.select-art .portrait{width:1.65em;height:1.65em;flex:none}.inline{display:flex;gap:.25em;align-items:center}.inline button{min-width:2em}.inline input{min-width:0;text-align:center}.entries{display:grid;gap:.3em}.entry{display:flex;align-items:center;gap:.55em;padding:.35em;border:1px solid #4e356a;border-radius:.5em;min-width:0}.entry strong{overflow-wrap:anywhere}.entry button{margin-inline-start:auto}.relationcols{display:grid;direction:ltr;grid-template-columns:1.1fr .95fr;gap:.6em}
    .rel-toolbar{display:grid;direction:ltr;grid-template-columns:1.2fr .75fr;gap:.55em}.rel-toolbar input,.rel-toolbar select{width:100%;background:#150c2b;color:#f0dbff;border:1px solid #613891;border-radius:.65em;padding:.4em .6em}.rel-banner{grid-template-columns:1fr auto;align-items:center;background:#270f44}.rel-roster{display:grid;gap:.34em}.relation-note{border:1px solid #553689;border-radius:.55em;padding:.38em .55em;font-size:.8em}.rel-value-buttons input{max-width:100%}.rel-row{display:grid;direction:ltr;grid-template-columns:auto minmax(0,1fr) auto auto;gap:.48em;align-items:center;background:#1e1237;width:100%;text-align:start}.rel-row[aria-pressed=true]{border-color:#e28cff;box-shadow:inset 0 0 9px #9455dc,0 0 6px #dd8ffd}.rel-row small,.rel-hero small{display:block}.rel-edit{background:#52258c;border:1px solid #8150bb;border-radius:.45em;padding:.2em .35em;font-size:.84em}.portrait{display:grid;place-items:center;color:#ead0ff;font-weight:700;width:2.5em;height:2.5em;border-radius:.45em;background:linear-gradient(145deg,#4a2384,#1d0d36);overflow:hidden}.portrait canvas{width:100%;height:100%;object-fit:cover}.rel-hero{display:flex;align-items:center;direction:ltr;gap:.75em;text-align:start}.rel-hero .portrait{width:4.1em;height:4.1em}.rel-number,.rel-value{color:#fa70c4}.rel-number{text-align:center;font-size:1.6em}.rel-value-buttons,.rel-steps,.rel-actions{display:flex;align-items:center;gap:.38em}.rel-value-buttons>*{min-width:2em}.rel-value-buttons input{flex:1;text-align:center}.rel-steps>* ,.rel-actions>*{flex:1}.rel-pin{display:flex;justify-content:center;align-items:center;gap:.35em}.rel-pin input{width:auto;min-height:0}.card input[type=range]{height:1.1em;min-height:0;accent-color:#f35ec3}
    @media(orientation:portrait){.shell,.shell[data-view=relations]{width:96vw;height:91vh;font-size:13px;transform:none}nav button,.card button,footer button{min-height:38px}.interior{grid-template-columns:24% minmax(0,1fr)}.cards,.relationcols{grid-template-columns:1fr}.modegrid{grid-template-columns:1fr}footer{grid-template-columns:auto 1fr auto}nav button{gap:.28em}}
    @media(orientation:landscape) and (max-height:450px){.shell,.shell[data-view=relations]{height:91vh;width:83vw;transform:none}h2{font-size:1.4em}.interior{padding:.35em .5em;gap:.35em}.cards{gap:.34em}.card{gap:.17em;padding:.36em}.shell{font-size:clamp(9px,1.28vw,15px)}footer{padding:.31em .55em}.mode{min-height:1.75em}button{min-height:2.15em}}
    /* Reference skin. Layout ratios are matched in landscape; narrow screens keep their accessible reflow. */
    button,input,select{touch-action:manipulation}
    [data-native-edit]{cursor:pointer}
    [data-native-edit]:focus,[data-menu-focus]:focus{outline:2px solid #edafff;outline-offset:-2px}
    :host{background:transparent;color:#f7edff}
    .shell{background:radial-gradient(ellipse at 28% 2%,#241641 0%,#191230 44%,#16102b 100%);border-color:#ac78e4;box-shadow:0 0 .2em .12em #986bc9,0 0 .9em #6122a18a,inset 0 0 .8em #603e90;border-radius:1.45em}
    .shell[data-view=relations]{background:radial-gradient(ellipse at 47% 8%,#210b48 0,#140831 51%,#13082e 100%);border-color:#c475f8;box-shadow:0 0 .24em .13em #9f50dd,0 0 .8em #7330aeb0,inset 0 0 .8em #6328a0}
    header{background:none;border:0;padding:.51em 3em .55em}
    h2{font-weight:700;font-size:1.83em;text-shadow:0 0 .3em #9f57d3}
    .chips{gap:.8em;font-size:.88em}.chips b{font-weight:500;background:#1a1235;color:#f5edfd}.chips b:nth-child(2){color:#f5edfd}.chips i{font-style:normal;color:#c672ff;margin-right:.4em}
    header::after{bottom:1.75em;height:1.05em;background:linear-gradient(90deg,#311749,#8b42d0 13%,transparent 26% 72%,#8b42d0 85%,#311749);clip-path:polygon(0 86%,10% 82%,13% 43%,14% 67%,16% 8%,18% 69%,20% 52%,22% 85%,78% 85%,80% 52%,82% 69%,84% 8%,86% 67%,87% 43%,90% 82%,100% 86%,100% 98%,89% 97%,86% 89%,84% 32%,82% 92%,80% 78%,78% 99%,22% 99%,20% 78%,18% 92%,16% 32%,14% 89%,11% 97%,0 98%)}
    .pict{display:inline-block;object-fit:contain;vertical-align:middle;width:1.55em;height:1.55em;flex:none;pointer-events:none}
    .cross{right:.58em;top:.52em;line-height:1;min-height:0}.cross .pict{width:1.16em;height:1.16em}.pict-button{display:inline-flex;direction:ltr;align-items:center;justify-content:center;gap:.6em}
    nav{border:0;gap:.15em;padding-right:.08em}nav button{gap:1.05em;padding:.38em .65em;min-height:2.92em;border-radius:.55em;position:relative;isolation:isolate}nav button .pict{width:1.82em;height:1.82em}
    nav [aria-pressed=true]{padding-right:.95em;border:1px solid #9857f3;box-shadow:inset 0 0 .3em #9243e3;background:linear-gradient(90deg,#351968,#661ac3);clip-path:polygon(0 0,88% 0,100% 50%,88% 100%,0 100%);border-radius:.45em 0 0 .45em}
    nav [aria-pressed=true]::after{content:'';position:absolute;right:5.5%;top:0;width:.1em;height:100%;background:#9d5bec;transform:skewX(-29deg);clip-path:polygon(0 0,100% 0,100% 50%,0 50%);opacity:.9}
    nav span{overflow-wrap:normal} .shell[data-view=relations] nav [data-section=actors]{display:none}
    button{background:linear-gradient(180deg,#4b1b8a,#311061 62%,#412071);border-color:#8154b5;box-shadow:inset 0 0 .35em #8246bf3d}
    nav button:not([aria-pressed=true]),.cross,.rel-row{box-shadow:none}
    .card{border-color:#50376e;background:linear-gradient(145deg,#291b47,#1a1133 74%,#1b1137);box-shadow:inset 0 0 .5em #422a6b30}
    .card h3{direction:ltr;text-align:start}.card h3 .pict{width:1.8em;height:1.8em}.card input,.card select,.card textarea,.mode select{background:#140e2c;border-color:#49326c}
    :host([lang=ar]) .stat{grid-template-columns:1.16em 2.8em 1fr}
    .stat{grid-template-columns:1.16em 2.2em 1fr;gap:.42em;font-size:.92em}.stat .pict{width:1.12em;height:1.12em}.track,.line{height:.5em}.line.hp,.line.tp{background:linear-gradient(#72e986,#42bc60)}.line.mp{background:linear-gradient(#69ddff,#3ca9d1)}
    .action-targets{display:flex;align-items:center;gap:.38em}.action-targets>*{flex:1;min-width:0}.action-targets .select-art select{max-width:100%}
    .modegrid{direction:ltr;border:0;background:none;column-gap:1em;position:relative;padding:.1em .48em;isolation:isolate}
    .modegrid::before,.modegrid::after{content:'';z-index:-1;position:absolute;inset:0 50.55% 0 0;border:1px solid #533674;border-radius:.68em;background:#150d2e}.modegrid::after{inset:0 0 0 50.55%}
    .mode{display:grid;grid-template-columns:auto minmax(0,1fr) auto;gap:.72em;min-height:1.97em;padding:.13em .35em;border-color:#392747}.mode .pict{width:1.43em;height:1.43em}.mode:nth-last-child(-n+2){border-bottom:0}
    .toggle{background:#58437c;border-color:#765d9a}.toggle:checked{background:#59d267;border-color:#7be98a}
    footer{position:relative;background:none;border:0;grid-template-columns:1fr 1.19fr 1.05fr;gap:.7em;padding:.32em 1.08em .9em}
    footer::before{content:'';position:absolute;pointer-events:none;left:18%;right:18%;top:40%;height:1.7em;z-index:-1;background:linear-gradient(90deg,#612baf,#922ce0 50%,#612baf);clip-path:polygon(0 46%,46% 46%,48.5% 31%,50% 0,51.5% 31%,54% 46%,100% 46%,100% 54%,54% 54%,51.5% 69%,50% 100%,48.5% 69%,46% 54%,0 54%)}
    .rel-banner{direction:ltr;background:linear-gradient(90deg,#241047,#160932);border-color:#51347e;grid-template-columns:1.35fr 1fr}.rel-banner h3{color:#ef98f2}.rel-banner h3 span small{display:block;color:#f0d9fc;font-weight:500}.rel-banner h3 .pict{width:2.75em;height:2.75em}.rel-banner>small{direction:rtl;text-align:right;font-size:.8em}
    .rel-toolbar{grid-template-columns:minmax(0,1.65fr) auto minmax(0,1fr);align-items:center}.rel-toolbar input,.rel-toolbar select{background:#13082e;border-color:#473171}.rel-toolbar select{direction:ltr!important}.rel-search{display:flex;align-items:center;position:relative}.rel-search input{padding-left:2.3em}.rel-search span{position:absolute;left:.55em;pointer-events:none;color:#dbc3f5;font-size:1.35em}
    .relationcols{grid-template-columns:1.1fr 1fr;gap:1.12em}.relationcols .card{background:#15082f}.relationcols .card:first-child{background:transparent;border:0;padding:0;box-shadow:none}.relationcols .card:first-child>h3{display:none}
    .rel-row{background:linear-gradient(90deg,#2a1c4d,#190c3c);gap:.48em;border-color:#4c3374;padding:.16em .38em}.rel-row .portrait{width:3.5em;height:3.5em}.rel-row[aria-pressed=true]{border-color:#ec8eff;box-shadow:inset 0 0 .38em #bd5bee,0 0 .32em #a957d6}
    .rel-value{display:flex;align-items:center;gap:.42em;color:#f9eaff;font-weight:600;min-width:4.1em}.rel-edit{padding:.34em .63em}.rel-number{display:flex;justify-content:center;align-items:center;gap:.28em;color:#f15bb9}.rel-number small{font-size:.64em}.rel-hero .portrait{width:6.8em;height:5.25em;border:1px solid #6a4998}.rel-hero .pict{margin-right:.45em}.rel-hero + small{text-align:center;margin:.45em 0 0}.rel-actions{direction:ltr}.rel-pin .pict{width:1.1em;height:1.1em}.rel-pin input{accent-color:#ab57e0}
    .card input[type=range]{appearance:none;padding:0;border:0;height:.72em;border-radius:1em;margin:.35em 0;background:linear-gradient(90deg,#ee3cb0 var(--fill,0%),#3c186b var(--fill,0%))}.card input[type=range]::-webkit-slider-thumb{appearance:none;width:1.28em;height:1.28em;border-radius:50%;background:#edb8ff;box-shadow:0 0 .3em #eca4fb}.card input[type=range]::-moz-range-thumb{width:1.28em;height:1.28em;border-radius:50%;background:#edb8ff;border:0}
    @media(orientation:landscape) and (min-height:560px){
      .shell{transform:translate(2.5vw,-3vh)}.shell[data-view=relations]{width:min(71vw,1060px);height:min(88.2vh,735px);transform:translate(1.5vw,-3.1vh)}
      .interior{padding:.02em .99em .36em .62em;grid-template-columns:20% minmax(0,1fr);gap:.52em}
      .shell[data-view=home] main{padding-top:.62em;gap:.75em}.shell[data-view=home] .cards{grid-template-rows:minmax(10.45em,auto) minmax(7.9em,auto);gap:.78em}.shell[data-view=home] .card{padding:.56em .66em}.shell[data-view=home] .card h3{margin-bottom:.16em}.shell[data-view=home] .action-targets .portrait{width:1.35em;height:1.35em}.shell[data-view=home] .cards>section:nth-child(2) input,.shell[data-view=home] .cards>section:nth-child(2) button{margin-top:.24em;min-height:2.4em}
      .shell[data-view=relations]{grid-template-rows:auto minmax(0,1fr) auto}.shell[data-view=relations] .interior{grid-template-columns:20.5% minmax(0,1fr);padding-bottom:0}.shell[data-view=relations] nav button{min-height:3.35em}.shell[data-view=relations] .relationcols .card:nth-child(2){padding:.5em .73em;grid-row:span 2;border-color:#7451a5}.shell[data-view=relations] .relation-note{margin:0;font-size:.72em}.shell[data-view=relations] footer{padding:.16em 1.15em .32em;min-height:1.15em}.shell[data-view=relations] footer::before,.shell[data-view=relations] footer button{display:none}
    }
    @media(orientation:portrait){.rel-toolbar{grid-template-columns:1fr}.rel-toolbar>span{display:none}.rel-banner{grid-template-columns:1fr}.rel-banner>small{display:none}.rel-row .portrait{width:2.4em;height:2.4em}.rel-hero .portrait{width:4.7em;height:4.35em}.modegrid::before{inset:0}.modegrid::after{display:none}nav button{gap:.3em}}
    .shell:focus{outline:none}.chips b:nth-child(2)::before{content:'';display:inline-block;width:.9em;height:.9em;border-radius:50%;background:#64cc65;margin-right:.45em;vertical-align:-.04em}
    .shell:not([data-view=relations]) nav [data-section=relations]{order:1}
    .rel-hero small{display:flex;align-items:center}.rel-actions .pict{max-width:1.4em}
    @media(orientation:landscape) and (min-height:560px){
      .shell[data-view=home] header{padding-top:.65em;padding-bottom:1.18em}
      .shell[data-view=home] nav button,.shell[data-view=relations] nav button{min-height:3.09em}
      .shell[data-view=home] nav span,.shell[data-view=relations] nav span{white-space:nowrap;font-size:.88em}nav button{gap:.82em}
      .shell[data-view=home] .mode{min-height:2.17em}.shell[data-view=home] footer button{min-height:2.6em}
      .shell[data-view=relations] header{padding-bottom:1.55em}.shell[data-view=relations] .interior{padding-right:.65em}
      .shell[data-view=relations] main{gap:.76em}.rel-banner{min-height:4.72em}.rel-toolbar input,.rel-toolbar select{min-height:2.43em}
      .rel-toolbar{grid-template-columns:minmax(0,1.6fr) .4fr minmax(0,.96fr);gap:.45em}.rel-toolbar>span{text-align:center}
      .relationcols{grid-template-columns:1.08fr 1fr;gap:1.28em}.rel-hero .portrait{width:7.4em;height:6.02em}.relationcols .card:nth-child(2){gap:.46em}.rel-row{min-height:4em}
      .rel-hero + small{margin:.6em 0 .05em}.rel-actions{margin-top:.42em}.rel-actions button{min-height:2.75em}
      .shell[data-view=relations] .relation-note{margin-left:-12em;width:calc(55% + 10em);grid-row:auto}.shell[data-view=relations] main{overflow:visible}.shell[data-view=relations] .interior{overflow:auto}
      .shell[data-view=relations] .rel-roster{max-height:22.3em;overflow:auto;padding:.16em .22em .26em .16em}
    }
    @media(orientation:landscape) and (min-height:560px){
      .shell[data-view=home] nav{transform:translateY(-.55em);overflow:visible}.shell[data-view=home] .modegrid{margin-top:.45em}.shell[data-view=home] .mode{min-height:2.34em}
      .shell[data-view=home] footer{padding-bottom:1.13em}.shell[data-view=home] footer::before{top:27%}
      .shell[data-view=relations] .interior{position:relative;overflow:auto;scrollbar-color:#6639a1 #180b37;scrollbar-width:thin}
      .shell[data-view=relations] .relation-note{position:absolute;z-index:1;left:.95em;bottom:.15em;margin:0;width:59%;padding:.53em .8em;background:#140a32;border-color:#5c3887}
      .shell[data-view=relations] .relationcols .card:nth-child(2){min-height:24.28em;grid-row:auto}.shell[data-view=relations] nav button{min-height:3.36em}.shell[data-view=relations] footer .notice{grid-column:2;text-align:center}
      .rel-banner>small{white-space:nowrap}.rel-row .rel-edit{font-size:.96em;padding:.54em .77em}.rel-value{min-width:4.7em}
    }
    .shell[data-design=old]{background:#0d0d12!important;border:1px solid #3a3a46!important}
    .shell[data-design=old] *{border-radius:.16em!important;box-shadow:none!important;text-shadow:none!important;background-image:none!important;transition:none!important;font-family:system-ui,-apple-system,sans-serif!important}
    .shell[data-design=old] header{background:#15151d!important;border-bottom:1px solid #3a3a46!important}
    .shell[data-design=old] nav button,.shell[data-design=old] .card,.shell[data-design=old] button,.shell[data-design=old] input,.shell[data-design=old] select{background:#17171f!important;border:1px solid #3a3a46!important;color:#e6e6ee!important}
    .shell[data-design=old] nav button[aria-pressed=true]{background:#2c2c3a!important;border-color:#8a8aa0!important;color:#fff!important}
    .shell[data-design=old] .chips b{background:#1d1d26!important;color:#cfcfda!important}
    .shell[data-design=old] .mode,.shell[data-design=old] .modegrid::before,.shell[data-design=old] .modegrid::after,.shell[data-design=old] footer{background:#17171f!important}
    .shell[data-design=old] h2,.shell[data-design=old] h3,.shell[data-design=old] .notice{color:#f2f2f7!important;font-weight:600!important}
    .shell[data-design=old] .shell,.shell[data-design=old] .interior{background:#0d0d12!important}
    `;
    window.PadPortAdvancedCheats=Object.freeze({open,close,back,navigate,textResult,active:()=>!!host});
})();
