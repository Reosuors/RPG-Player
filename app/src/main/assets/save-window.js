/* In-game save window: five "ملف" rows over the running game, drawn as page UI.
   It only reads the engine's slot list and reports the player's pick back to the caller,
   so the engine still performs the save or the load itself. Nothing here writes a save file. */
;(() => {
    'use strict';
    if (window.PadPortSaveWindow) return;

    const ID = 'padport-save-window';
    const style = document.createElement('style');
    style.textContent = `
#${ID}{position:fixed;inset:0;z-index:2147483000;display:flex;align-items:center;justify-content:center;
  background:rgba(6,4,14,.18);font-family:"Noto Naskh Arabic","Droid Arabic Naskh",system-ui,sans-serif;
  -webkit-user-select:none;user-select:none;touch-action:manipulation}
#${ID} .panel{width:min(80vw,1600px);max-height:86vh;background:rgba(16,13,30,.86);
  border:1px solid rgba(220,205,255,.38);border-radius:10px;box-shadow:0 18px 48px rgba(0,0,0,.55);
  overflow:hidden;direction:ltr}
#${ID} .head{padding:10px 16px;text-align:center;color:#efe6ff;font-size:clamp(15px,2.4vw,24px);
  background:rgba(46,36,80,.55);border-bottom:1px solid rgba(220,205,255,.18);white-space:nowrap;
  overflow:hidden;text-overflow:ellipsis}
#${ID} .rows{padding:4px 0 8px}
#${ID} .row{display:flex;align-items:center;gap:12px;min-height:clamp(40px,7.4vh,64px);padding:0 16px;
  color:#f2ecff;font-size:clamp(14px,2.2vw,22px);border-bottom:1px solid rgba(220,205,255,.08);cursor:pointer}
#${ID} .row:last-child{border-bottom:0}
#${ID} .row.sel{background:rgba(58,166,158,.46);box-shadow:inset 0 0 0 1px rgba(160,240,232,.35)}
#${ID} .row .label{flex:0 0 auto;min-width:5.2em;text-align:left;direction:rtl;unicode-bidi:isolate}
#${ID} .row .title{flex:1 1 auto;text-align:center;opacity:.95;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
#${ID} .row .time{flex:0 0 auto;font-variant-numeric:tabular-nums;opacity:.9}
#${ID} .row.empty .title{opacity:.35}
`;
    document.head.appendChild(style);

    function safe(value, limit) {
        return typeof value === 'string'
            ? value.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, limit || 80)
            : '';
    }
    function playtimeText(info) {
        if (!info) return '';
        if (typeof info.playtime === 'string') return safe(info.playtime, 12);
        if (typeof info.playtimeText === 'string') return safe(info.playtimeText, 12);
        const frames = Number(info.playtime);
        if (!Number.isFinite(frames) || frames <= 0) return '';
        const total = Math.floor(frames / 60), h = Math.floor(total / 3600),
            m = Math.floor((total % 3600) / 60), s = total % 60;
        const pad = n => String(n).padStart(2, '0');
        return pad(h) + ':' + pad(m) + ':' + pad(s);
    }
    /* Reads the engine's own slot list. Read-only: no save file is created or changed. */
    function engineSlots(w) {
        const list = [];
        let max = 5;
        try {
            if (w.DataManager && typeof w.DataManager.maxSavefiles === 'function') max = w.DataManager.maxSavefiles() || 5;
        } catch (_) { }
        max = Math.max(1, Math.min(20, max));
        for (let i = 0; i < max; i++) {
            let info = null;
            try {
                if (w.DataManager && typeof w.DataManager.loadSavefileInfo === 'function') info = w.DataManager.loadSavefileInfo(i + 1);
                else if (w.DataManager && typeof w.DataManager.savefileInfo === 'function') info = w.DataManager.savefileInfo(i + 1);
            } catch (_) { info = null; }
            list.push({ index: i, title: safe(info && info.title, 60), playtime: playtimeText(info), empty: !info });
        }
        return list;
    }
    function gameTitle(w) {
        try {
            if (w.$dataSystem && typeof w.$dataSystem.gameTitle === 'string') return safe(w.$dataSystem.gameTitle, 70);
        } catch (_) { }
        return '';
    }

    let root = null, state = null;

    function paint() {
        if (!root || !state) return;
        const rows = state.slots.map((slot, i) => {
            const cls = 'row' + (i === state.selected ? ' sel' : '') + (slot.empty ? ' empty' : '');
            return '<div class="' + cls + '" data-i="' + i + '">'
                + '<span class="label">ملف ' + (slot.index + 1) + '</span>'
                + '<span class="title">' + (slot.empty ? '—' : escapeHtml(slot.title)) + '</span>'
                + '<span class="time">' + escapeHtml(slot.playtime) + '</span>'
                + '</div>';
        }).join('');
        root.innerHTML = '<div class="panel"><div class="head">' + escapeHtml(state.title) + '</div>'
            + '<div class="rows">' + rows + '</div></div>';
        root.querySelectorAll('.row').forEach(row => {
            row.addEventListener('click', () => pick(Number(row.dataset.i)));
        });
    }
    function escapeHtml(text) {
        return String(text).replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));
    }
    function pick(index) {
        if (!state) return;
        state.selected = index;
        paint();
        if (typeof state.onPick === 'function') { try { state.onPick(index); } catch (_) { } }
    }

    window.PadPortSaveWindow = {
        /** Shows the window. Options: {title, slots, selected, onPick(index), onClose()}. */
        render(options) {
            const o = options || {};
            state = {
                title: safe(o.title, 70),
                slots: Array.isArray(o.slots) && o.slots.length ? o.slots.map((s, i) => ({
                    index: Number.isInteger(s.index) ? s.index : i,
                    title: safe(s.title, 60),
                    playtime: safe(s.playtime, 12),
                    empty: !!s.empty
                })) : [],
                selected: Number.isInteger(o.selected) ? o.selected : 0,
                onPick: o.onPick, onClose: o.onClose
            };
            if (!state.slots.length) {
                for (let i = 0; i < 5; i++) state.slots.push({ index: i, title: '', playtime: '', empty: true });
            }
            if (!root) {
                root = document.createElement('div');
                root.id = ID;
                document.body.appendChild(root);
            }
            paint();
            return true;
        },
        /** Reads the running game's slots and shows the window. */
        open(options) {
            const o = options || {};
            const slots = engineSlots(window);
            return this.render({ title: o.title || gameTitle(window), slots, selected: o.selected || 0, onPick: o.onPick, onClose: o.onClose });
        },
        hide() {
            if (root) { root.remove(); root = null; }
            const s = state; state = null;
            if (s && typeof s.onClose === 'function') { try { s.onClose(); } catch (_) { } }
        },
        slots() { return engineSlots(window); }
    };
})();
