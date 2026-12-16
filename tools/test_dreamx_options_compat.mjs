import assert from 'node:assert/strict';
import fs from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
const patch = fs.readFileSync(new URL('../app/src/main/assets/dreamx-options-compat.js', import.meta.url), 'utf8');
const href = 'http://127.0.0.1:20000/t0123456789abcdef0123456789abcdef/index.html';
function setup(status, response, network = false) {
    const logs = [], delegated = [];
    class XMLHttpRequest {
        open(method, url) { assert.equal(method, 'GET'); this.url = url; }
        send() { this.status = status; this.response = response; this[network ? 'onerror' : 'onload'](); }
    }
    const options = {dataFileName: () => 'data/CustomOptions.json', loadData: (...args) => delegated.push(args[0])};
    const context = vm.createContext({XMLHttpRequest, URL, location: new URL(href), document: {baseURI: href},
        DreamX: {Options: options}, PadPortHost: {log: m => logs.push(m)}});
    context.window = context;
    vm.runInContext(patch, context);
    return {options, logs, delegated};
}
test('a true 404 for the configured JSON permits stock options without changing file status', () => {
    const {options, logs} = setup(404, 'Not found');
    let value;
    options.loadData('data/CustomOptions.json', data => { value = data; });
    assert.equal(JSON.stringify(value), '{"HELP_TEXT":{},"VARIABLES":{},"LOCKS":{},"VIDEO":{}}');
    assert.match(logs[0], /absent \(404\)/);
});
test('present valid custom options are used exactly', () => {
    const {options, logs} = setup(200, '{"LOCKS":{"foo":42}}');
    options.loadData('data/CustomOptions.json', data => assert.equal(data.LOCKS.foo, 42));
    assert.deepEqual(logs, []);
});
test('present malformed data and server errors are not treated as missing', () => {
    let checked = setup(200, '<html>private body');
    assert.throws(() => checked.options.loadData('data/CustomOptions.json', () => assert.fail()), {name:'SyntaxError'});
    assert.match(checked.logs[0], /invalid JSON \(HTTP 200\)/);
    assert.doesNotMatch(checked.logs[0], /private body/);
    checked = setup(403, 'Forbidden');
    assert.throws(() => checked.options.loadData('data/CustomOptions.json', () => assert.fail()), /HTTP 403/);
});
test('other URLs and external URLs do not receive a fallback', () => {
    const {options, delegated} = setup(404, 'Not found');
    options.loadData('data/Actors.json', () => assert.fail());
    options.loadData('https://example.com/data/CustomOptions.json', () => assert.fail());
    assert.equal(delegated.length, 2);
});
test('network errors preserve plugin readiness behavior', () => {
    const {options} = setup(0, '', true);
    options.loadData('data/CustomOptions.json', () => assert.fail());
    assert.equal(options.loaded, true);
});
