/* Appended only to the DreamX Options plugin. Keep real options data untouched. */
;(() => {
    'use strict';
    const options = window.DreamX && window.DreamX.Options;
    if (!options || typeof options.loadData !== 'function' || typeof options.dataFileName !== 'function' ||
        options.__padportHttpOptions) return;
    Object.defineProperty(options, '__padportHttpOptions', {value: true});
    const original = options.loadData;
    const host = window.PadPortHost;
    const log = message => { try { if (host && host.log) host.log('compat: ' + message); } catch (_) {} };
    options.loadData = function (url, callback) {
        let target, configured;
        try {
            target = new URL(url, document.baseURI);
            configured = new URL(options.dataFileName(), document.baseURI);
        } catch (_) { return original.apply(this, arguments); }
        const game = new URL('.', location.href);
        if (target.href !== configured.href || target.origin !== game.origin ||
            !target.pathname.startsWith(game.pathname) || !/\.json$/i.test(target.pathname) ||
            target.search || target.hash || typeof callback !== 'function') return original.apply(this, arguments);

        const label = target.pathname.slice(game.pathname.length).slice(0, 200);
        const request = new XMLHttpRequest();
        request.open('GET', url);
        request.onload = function () {
            if (request.status === 404) {
                log('DreamX Options: ' + label + ' absent (404); using default options');
                callback({HELP_TEXT: {}, VARIABLES: {}, LOCKS: {}, VIDEO: {}});
                return;
            }
            if (request.status < 200 || request.status >= 300) {
                log('DreamX Options: ' + label + ' failed (HTTP ' + request.status + ')');
                throw new Error('DreamX Options: ' + label + ' (HTTP ' + request.status + ')');
            }
            let data;
            try { data = JSON.parse(request.response); }
            catch (error) {
                log('DreamX Options: ' + label + ' returned invalid JSON (HTTP ' + request.status + ')');
                throw error;
            }
            callback(data);
        };
        request.onerror = function () {
            log('DreamX Options: ' + label + ' could not be read');
            options.loaded = true; // Preserve the plugin's existing network-error behavior.
        };
        request.send();
    };
})();
