import assert from 'node:assert/strict';
import fs from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
const patch = fs.readFileSync(new URL('../app/src/main/assets/dktools-language-compat.js', import.meta.url), 'utf8');
const href = 'http://127.0.0.1:27500/tabc123/index.html';
function setup({status=200, desktop=false, stamp=[]}={}) {
    const logs=[], requests=[];
    class XMLHttpRequest {
        open(method,url,async) { requests.push({method,url,async}); }
        send() { this.status=status; }
    }
    const io={absolutePathExists(path){return stamp.includes(path);}};
    const context=vm.createContext({DKTools:{IO:io}, Utils:{isNwjs:()=>desktop}, URL, XMLHttpRequest,
        location:new URL(href), PadPortHost:{log: s=>logs.push(s)}});
    context.window=context;
    vm.runInContext(patch,context);
    return {exists:path=>io.absolutePathExists(path), requests, logs};
}
test('unstamped shipped English file is found with read-only HEAD under current game',()=>{
    const {exists, requests, logs}=setup();
    assert.equal(exists('languages\\en.json'),true);
    assert.deepEqual(requests,[{method:'HEAD',url:'http://127.0.0.1:27500/tabc123/languages/en.json',async:false}]);
    assert.deepEqual(logs,['DKTools language: languages/en.json HTTP 200']);
});
test('404, forbidden and server errors are never disguised as present',()=>{
    for(const status of [404,403,500,0]) assert.equal(setup({status}).exists('languages/en.json'),false);
});
test('localization probe does not affect traversal, absolute/external paths, or other assets',()=>{
    const {exists,requests}=setup();
    for (const path of ['../languages/en.json','languages/../en.json','https://example.test/languages/en.json',
        'C:\\languages\\en.json','/languages/en.json','data/Actors.json','languages/en.json?token=x','languages/%2e%2e/en.json']) assert.equal(exists(path),false);
    assert.deepEqual(requests,[]);
});
test('native desktop and valid original stamp entries stay unchanged',()=>{
    const desktop=setup({desktop:true}); assert.equal(desktop.exists('languages/en.json'),false); assert.deepEqual(desktop.requests,[]);
    const stamped=setup({stamp:['languages/en.json']}); assert.equal(stamped.exists('languages/en.json'),true); assert.deepEqual(stamped.requests,[]);
});
