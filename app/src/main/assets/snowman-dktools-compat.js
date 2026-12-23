/* Snowman's Windows export ships split language files and a desktop-only preload list. */
;(() => {
    'use strict';
    const io = typeof DKTools === 'undefined' ? null : DKTools.IO;
    if (!io || !io.Directory || typeof Utils === 'undefined' || Utils.isNwjs()) return;
    const folders = window.__PADPORT_CONFIG__?.snowmanLanguageFolders;
    if (!folders || !Array.isArray(folders.en) || !folders.en.length) return;
    const dir = io.Directory.prototype;
    const exists = dir.exists;
    const list = dir.getJsonFilesAsync;
    function selectedFolder(entity) {
        const path = entity.getFullPath().replace(/\\/g, '/').replace(/\/$/, '');
        const match = /^languages\/([a-z0-9-]+)$/.exec(path);
        return match && Object.prototype.hasOwnProperty.call(folders, match[1])
            && Array.isArray(folders[match[1]]) && folders[match[1]].length ? [path, folders[match[1]]] : null;
    }
    dir.exists = function() {
        return selectedFolder(this) ? true : exists.apply(this, arguments);
    };
    dir.getJsonFilesAsync = function() {
        const selected = selectedFolder(this);
        if (!selected) return list.apply(this, arguments);
        return Promise.resolve({status:io.OK, data:selected[1].map(name => new io.File(selected[0] + '/' + name))});
    };
    // Preserve initialization and the rest of DKTools. This desktop-only list has
    // no usable entries in the Windows export; the game loads media when needed.
    const preload = DKTools.PreloadManager;
    if (!preload || typeof preload.initialize !== 'function' || typeof DKToolsParam === 'undefined') return;
    const start = preload.initialize;
    preload.initialize = function() {
        if (io.mode !== io.MODE_NWJS || Utils.isNwjs()) return start.apply(this, arguments);
        const get = DKToolsParam.get;
        DKToolsParam.get = function(group) {
            const value = get.apply(this, arguments);
            return group === 'Initial Preloading' && value ? {...value, Enabled:false} : value;
        };
        try {return start.apply(this, arguments);}
        finally {DKToolsParam.get = get;}
    };
})();
