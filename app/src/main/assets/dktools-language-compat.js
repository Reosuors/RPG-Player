/* DKTools on the web can report a shipped language absent if its desktop stamp
 * is missing or stale. Confirm that exact file with the player's read-only server. */
;(() => {
    'use strict';
    const io = typeof DKTools === 'undefined' ? null : DKTools.IO;
    if (!io || typeof io.absolutePathExists !== 'function' || io.__padportLanguageProbe) return;
    const original = io.absolutePathExists;
    const root = new URL('.', location.href);
    const logged = new Set();
    const log = (path, status) => {
        if (logged.size >= 8 || logged.has(path)) return;
        logged.add(path);
        try { if (window.PadPortHost) window.PadPortHost.log('DKTools language: ' + path + ' HTTP ' + status); } catch (_) {}
    };
    Object.defineProperty(io, '__padportLanguageProbe', {value:true});
    io.absolutePathExists = function(path) {
        if (original.apply(this, arguments)) return true;
        if (Utils.isNwjs() || typeof path !== 'string') return false;
        // Do not enable NW.js or let a desktop path leave this selected game.
        // DKTools produces backslash-separated game-relative paths in browsers.
        const relative = path.replace(/\\/g, '/');
        if (!/^languages\/(?:[a-z0-9_-]+\/)*[a-z0-9_-]+\.json$/i.test(relative)) return false;
        const asset = new URL(relative, root);
        let status = 0;
        try {
            const request = new XMLHttpRequest();
            request.open('HEAD', asset.href, false);
            request.send();
            status = request.status;
        } catch (_) {}
        log(relative, status);
        return status === 200;
    };
})();
