/* Diagnose an MV/MZ JSON failure without changing what the engine reads or parses. */
(() => {
    'use strict';
    const config = window.__PADPORT_CONFIG__ || {};
    const host = window.PadPortHost;
    if (!host || !host.log || (config.engine !== 'MV' && config.engine !== 'MZ')) return;
    const gamePrefix = location.pathname.replace(/[^/]*$/, '');
    const recent = [], reported = new Set();
    const cleanPath = value => {
        try {
            const url = new URL(value, location.href);
            if (url.origin !== location.origin) return '(external URL)';
            let path = url.pathname;
            if (path.startsWith(gamePrefix)) path = path.slice(gamePrefix.length);
            return path.replace(/^\/?t[\da-f]{32}\//i, '').replace(/[\r\n\t]/g, '').slice(0, 220);
        } catch (_) { return '(unknown path)'; }
    };
    const fingerprint = text => {
        let hash = 2166136261;
        for (const slice of [text.slice(0, 48), text.slice(-48)]) {
            for (let i = 0; i < slice.length; ++i) hash = Math.imul(hash ^ slice.charCodeAt(i), 16777619);
        }
        return text.length + ':' + (hash >>> 0);
    };
    const shape = text => {
        if (/^\uFEFF/.test(text)) return 'BOM';
        const start = text.slice(0, 64).replace(/^[ \n\r\t]+/, '');
        if (!start) return text.length <= 64 ? 'empty/whitespace' : 'starts with whitespace';
        if (start.includes('\u0000') || /^[\x00-\x08\x0E-\x1F\uFFFD]/.test(start)) return 'binary or invalid encoding';
        if (start[0] === '<') return 'HTML or XML';
        if (/^[\[\{"\dntf-]/.test(start)) return 'JSON-like';
        return 'non-JSON text';
    };
    function report(message) {
        if (reported.size >= 12 || reported.has(message)) return;
        reported.add(message);
        host.log('JSON diagnostic: ' + message);
    }
    function metadata(url, status, type) {
        const mime = String(type || '').split(';')[0];
        return cleanPath(url) + ' HTTP ' + Number(status) + ' type ' + (/^[\w.+/-]+$/.test(mime) ? mime : '(unknown)');
    }
    function caller(error) {
        // Never include the browser's error message or a source line: some
        // engines include input snippets in them. Log only JS file paths/lines.
        const lines = String(error.stack || '').split('\n');
        const frames = [];
        for (const line of lines) {
            const found = line.match(/(https?:\/\/[^\s)]+?\.js)(?::(\d+))(?::\d+)?\)?$/i);
            if (!found) continue;
            const path = cleanPath(found[1]);
            if (path.includes('__padport__/')) continue;
            frames.push(path + ':' + found[2]);
            if (frames.length === 2) break;
        }
        return frames.length ? ' @ ' + frames.join(' <- ') : '';
    }
    if (window.XMLHttpRequest) {
        for (const property of ['responseText', 'response']) {
            const descriptor = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, property);
            if (!descriptor || !descriptor.configurable || !descriptor.get) continue;
            Object.defineProperty(XMLHttpRequest.prototype, property, {...descriptor, get() {
                const value = descriptor.get.call(this);
                try {
                    if (typeof value === 'string' && this.readyState === XMLHttpRequest.DONE && this.responseURL) {
                        const info = metadata(this.responseURL, this.status, this.getResponseHeader('Content-Type'));
                        const key = fingerprint(value);
                        if (!recent.some(item => item.key === key && item.info === info)) recent.push({key, info});
                        while (recent.length > 12) recent.shift();
                    }
                } catch (_) {} // Diagnostics must never change a response.
                return value;
            }});
        }
    }
    const nativeParse = JSON.parse;
    JSON.parse = function parse(text, reviver) {
        try { return nativeParse.apply(this, arguments); }
        catch (error) {
            try {
                if (error && error.name === 'SyntaxError' && typeof text === 'string' && typeof reviver !== 'function') {
                    const key = fingerprint(text);
                    const matches = recent.filter(item => item.key === key);
                    const from = matches.length === 1 ? matches[0].info : matches.length > 1 ? '(multiple matching responses)' : '(not tied to a recent XHR response)';
                    report(from + ', ' + text.length + ' chars, ' + shape(text) + caller(error));
                }
            } catch (_) {} // Preserve the original exception.
            throw error;
        }
    };
    if (window.Response && typeof Response.prototype.json === 'function') {
        const json = Response.prototype.json;
        Response.prototype.json = function () {
            const response = this;
            const stack = new Error();
            return json.apply(this, arguments).catch(error => {
                try {
                    if (error && error.name === 'SyntaxError') report(metadata(response.url, response.status,
                        response.headers.get('Content-Type')) + ' (fetch JSON parse failure)' + caller(stack));
                } catch (_) {}
                throw error;
            });
        };
    }
})();
