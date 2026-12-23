/* Infer only from declared runtime input tables loaded from the selected game. */
;(() => {
    'use strict';
    const actions = [['ok'], ['escape','cancel'], ['up'], ['down'], ['left'], ['right']];
    const priority = [[13,90,32], [27,88], [38,87], [40,83], [37,65], [39,68]];
    const ordinaryPad = [[0,'ok'],[1,'cancel'],[12,'up'],[13,'down'],[14,'left'],[15,'right']];
    const validCode = n => n === 13 || n === 27 || n === 32 || (n >= 37 && n <= 40) ||
        (n >= 48 && n <= 57) || (n >= 65 && n <= 90);
    const value = (table,n) => Object.getOwnPropertyDescriptor(table,String(n))?.value;
    function infer(keys, pad) {
        if (!keys || typeof keys !== 'object' || (pad && typeof pad !== 'object')) return null;
        // Do not second-guess a game that explicitly set up its own gamepad mappings.
        if (pad && Object.keys(pad).length && !ordinaryPad.every(([i, a]) => value(pad,i) === a)) return null;
        const mapped = actions.map((aliases, i) => {
            const matches = n => aliases.includes(value(keys,n));
            return priority[i].find(matches) ?? Object.keys(keys).map(Number).filter(n => Number.isInteger(n) && validCode(n) && matches(n)).sort((a,b)=>a-b)[0];
        });
        if (mapped.some(n => !validCode(n)) || new Set(mapped).size !== mapped.length) return null;
        if (pad && Object.keys(pad).length && mapped.every((n,i) => n === priority[i][0])) return null;
        return mapped;
    }
    window.PadPortAutoControls = Object.freeze({infer});
    if (!['MV','MZ'].includes(window.__PADPORT_CONFIG__?.engine)) return;
    let observed = '', last = '', steady = 0;
    // Watch the tables after ordinary engine/plugin loading. Ignore temporary and hard-coded maps.
    window.setInterval?.(() => {
        if (!window.Input || !window.PadPortHost?.autoControls) return;
        try {
            const candidate = JSON.stringify(infer(Input.keyMapper,Input.gamepadMapper) || []);
            if (candidate !== observed) { observed = candidate; steady = 0; return; }
            if (++steady >= 2 && candidate !== last) {
                last = candidate;
                window.PadPortHost.autoControls(candidate);
            }
        } catch (_) { /* Unknown tables keep the existing control mode. */ }
    }, 220);
})();
