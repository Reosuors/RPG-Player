import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const script=fs.readFileSync(new URL('../app/src/main/assets/folder-saves.js',import.meta.url),'utf8');
function runtime(failIndex=false) {
 const existing={title:'Example',playtime:'02:00:00',timestamp:123};
 const records=new Map([['global',JSON.stringify([null,existing])],['file1','keep-the-progress'],['file4','orphan-progress']]);
 const context={window:null,__PADPORT_CONFIG__:{engine:'MZ'},$dataSystem:{gameTitle:'Example'},atob,DataManager:{maxSavefiles:()=>20,makeSavename:id=>`file${id}`},StorageManager:{isLocalMode:()=>false,
  loadZip:async key=>records.get(key)??null, zipToJson:async z=>z, saveZip:async(k,v)=>records.set(k,v),
  saveObject:async(k,v)=>{if(failIndex)throw new Error('limit');records.set(k,JSON.stringify(v));}, remove:async k=>records.delete(k)
 }};
 context.window=context; vm.runInNewContext(script,context); return {context,records,existing};
}
const {context,records,existing}=runtime();
const meta={title:'Example',playtime:'01:23:45',timestamp:42};
const batch={title:'Example',slots:[1,2,4].map(id=>({id,metadata:meta,zip:btoa('new-progress')}))};
assert.equal(JSON.stringify(await context.PadPortFolderSaves.merge(batch)),JSON.stringify({added:1,skipped:2}));
assert.equal(records.get('file1'),'keep-the-progress');assert.equal(records.get('file4'),'orphan-progress');assert.equal(records.get('file2'),'new-progress');
assert.deepEqual(JSON.parse(records.get('global')), [null,existing,meta]);
assert.equal(JSON.stringify(await context.PadPortFolderSaves.merge(batch)),JSON.stringify({added:0,skipped:3}));
await assert.rejects(context.PadPortFolderSaves.merge({...batch,title:'Different title'}));
const failed=runtime(true);
await assert.rejects(failed.context.PadPortFolderSaves.merge(batch));
assert.equal(failed.records.get('file2'),undefined);
assert.deepEqual(JSON.parse(failed.records.get('global')),[null,existing]);
console.log('Native slot merge keeps live metadata, skips occupied and orphan slots, is repeat-safe, and rolls back new slots if index write fails.');
const launched=runtime();let gameReady=false, report=null;
launched.context.__PADPORT_CONFIG__.folderSaves=batch;
launched.context.Scene_Boot=function(){};
launched.context.Scene_Boot.prototype.isReady=()=>gameReady;
launched.context.PadPortHost={folderSaveResult:json=>{report=JSON.parse(json);}};
launched.context.PadPortFolderSaves.installAuto();
const boot=new launched.context.Scene_Boot();
assert.equal(boot.isReady(),false);assert.equal(launched.records.has('file2'),false);
gameReady=true;assert.equal(boot.isReady(),false);
await new Promise(resolve=>setImmediate(resolve));
assert.equal(boot.isReady(),true);assert.deepEqual(report,{added:1,skipped:2});
assert.equal(launched.records.get('file2'),'new-progress');assert.equal(launched.records.get('file1'),'keep-the-progress');
console.log('MZ boot gates title readiness until eligible folder saves land without a manual action.');
const mvPacked=(s)=>Buffer.from(s).toString('base64');
function mvRuntime(option={}){
 const mvMeta={title:'Example',globalId:'RPGMV',playtime:'01:23:45'};
 const prior=mvPacked(JSON.stringify([null,mvMeta,null,null,null,null,mvMeta]));
 const local=new Map([['RPG Global',prior],['RPG File1','keep'],['RPG File4','orphan'],['RPG File5bak','backup'],['RPG File7','']]);
 const key=id=>id===0?'RPG Global':`RPG File${id}`;
 const codec={compressToBase64:mvPacked,decompressFromBase64:s=>s?Buffer.from(s,'base64').toString():''};
 const ctx={window:null,__PADPORT_CONFIG__:{engine:'MV'},$dataSystem:{gameTitle:'Example'},LZString:codec,
   DataManager:{_globalId:'RPGMV',maxSavefiles:()=>8},
   StorageManager:{isLocalMode:()=>false,webStorageKey:key,load:id=>codec.decompressFromBase64(local.get(key(id))),exists:id=>!!local.get(key(id)),backupExists:id=>!!local.get(key(id)+'bak')},
   localStorage:{getItem:k=>local.get(k)??null,removeItem:k=>local.delete(k),setItem:(k,v)=>{if(k==='RPG Global'&&option.fail)throw Error('storage full');local.set(k,v);}}
 };
 ctx.window=ctx;vm.runInNewContext(script,ctx);
 const batch={engine:'MV',title:'Example',slots:[0,1,2,4,5,6,7,9].map(id=>({id,metadata:mvMeta,mv:mvPacked('imported synthetic progress')}))};
 return {ctx,batch,local,prior};
}
const mv=mvRuntime();let mvReport=null;
mv.ctx.__PADPORT_CONFIG__.folderSaves=mv.batch;mv.ctx.Scene_Boot=function(){};mv.ctx.Scene_Boot.prototype.isReady=()=>true;
mv.ctx.PadPortHost={folderSaveResult:r=>{mvReport=JSON.parse(r);}};
mv.ctx.PadPortFolderSaves.installAuto();mv.ctx.PadPortFolderSaves.installAuto();
assert.equal(new mv.ctx.Scene_Boot().isReady(),false);
await new Promise(r=>setImmediate(r));assert.equal(new mv.ctx.Scene_Boot().isReady(),true);
assert.deepEqual(mvReport,{added:1,skipped:7});assert.equal(mv.ctx.StorageManager.load(2),'imported synthetic progress');
assert.equal(mv.local.get('RPG File1'),'keep');assert.equal(mv.local.get('RPG File4'),'orphan');assert.equal(mv.local.get('RPG File5bak'),'backup');assert.equal(mv.local.get('RPG File7'),'');
assert.equal(JSON.parse(mv.ctx.StorageManager.load(0))[6].title,'Example');
assert.equal(JSON.stringify(await mv.ctx.PadPortFolderSaves.merge(mv.batch)),JSON.stringify({added:0,skipped:8}));
assert.equal(mv.local.has('RPG File0'),false);assert.equal(mv.local.has('RPG File9'),false);
await assert.rejects(mv.ctx.PadPortFolderSaves.merge({...mv.batch,engine:'MZ'}));
const mvBad=mvRuntime({fail:true});await assert.rejects(mvBad.ctx.PadPortFolderSaves.merge(mvBad.batch));assert.equal(mvBad.local.get('RPG Global'),mvBad.prior);assert.equal(mvBad.local.has('RPG File2'),false);
const mvInvalid=mvRuntime();mvInvalid.local.set('RPG Global','corrupt');await assert.rejects(mvInvalid.ctx.PadPortFolderSaves.merge(mvInvalid.batch));assert.equal(mvInvalid.local.has('RPG File2'),false);
console.log('MV boot imports safely; preserves occupied, orphan, metadata-only and backup slots; rejects corrupt or wrong indexes; rolls back on quota failure.');
