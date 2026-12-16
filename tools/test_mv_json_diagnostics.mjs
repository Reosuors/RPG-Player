import assert from 'node:assert/strict';
import fs from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const script = fs.readFileSync(new URL('../app/src/main/assets/mv-json-diagnostics.js', import.meta.url), 'utf8');
const url = 'http://127.0.0.1:27500/t0123456789abcdef0123456789abcdef/index.html';
function setup(engine = 'MV') {
    const logs = [];
    class XMLHttpRequest {
        static DONE = 4;
        readyState = 4;
        status = 200;
        responseURL = new URL('data/Actors.json?sensitive=abc', url).href;
        get responseText() { return this.raw; }
        get response() { return this.raw; }
        getResponseHeader() { return this.type; }
    }
    class Response {
        constructor(path, status) { this.url = new URL(path, url).href; this.status = status; this.headers = {get: () => 'text/plain'}; }
        json() { return Promise.reject(new SyntaxError('DO NOT LOG THE RAW BODY')); }
    }
    const context = vm.createContext({URL, XMLHttpRequest, Response, location: new URL(url), __PADPORT_CONFIG__: {engine}, PadPortHost: {log: s => logs.push(s)}});
    context.window = context;
    vm.runInContext(script, context, {filename: 'host/bridge.js'});
    return {logs, context, run: body => vm.runInContext(body, context)};
}
test('valid JSON and revivers work unchanged, with no diagnostic', () => {
    const {logs, run} = setup();
    assert.equal(run(`const req = new XMLHttpRequest(); req.raw = '{"n":1}'; JSON.parse(req.responseText, (k, v) => k ? v + 2 : v).n`), 3);
    assert.deepEqual(logs, []);
});
test('XHR parse error preserves the exception and identifies metadata without content or credentials', () => {
    const {logs, run} = setup();
    assert.throws(() => run(`const req = new XMLHttpRequest(); req.type = 'text/html'; req.raw = '<html>PRIVATE BODY'; JSON.parse(req.response)`), {name: 'SyntaxError'});
    assert.equal(logs.length, 1);
    assert.match(logs[0], /data\/Actors\.json HTTP 200 type text\/html, 18 chars, HTML or XML/);
    assert.doesNotMatch(logs[0], /PRIVATE|sensitive|012345/);
});
test('unmatched parse and BOM diagnostics retain no inputs', () => {
    const {logs, run} = setup('MZ');
    assert.throws(() => run(`JSON.parse('\uFEFF{"n":1}')`), {name: 'SyntaxError'});
    assert.match(logs[0], /not tied.*BOM/);
    assert.doesNotMatch(logs[0], /"n"/);
});
test('fetch JSON error shows status and redacts cross-origin path and payload', async () => {
    const {logs, run} = setup();
    await assert.rejects(run(`new Response('https://outside.example/private?key=secret', 404).json()`), {name: 'SyntaxError'});
    assert.match(logs[0], /external URL.*HTTP 404.*fetch JSON/);
    assert.doesNotMatch(logs[0], /outside|private|secret|RAW BODY/);
});
test('does not install for non-MV/MZ games', () => {
    const {logs, run} = setup('XP');
    assert.throws(() => run(`JSON.parse('not JSON')`), {name: 'SyntaxError'});
    assert.deepEqual(logs, []);
});
