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
