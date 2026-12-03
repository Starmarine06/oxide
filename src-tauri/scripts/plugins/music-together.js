// Music Together: the Jam panel. The Rust half owns the session; this draws it
// and sends clicks back as plugin menu actions.
pear.plugin('music-together', {
  start(ctx) {
    const ACTION = (a) => pear.invoke('menu_click', { id: 'action:music-together:' + a });
    let state = { active: false };
    let open = false;

    ctx.style(`
      .jam-panel { position: fixed; right: 16px; bottom: 96px; z-index: 2147482000; width: 340px; max-height: 70vh;
        display: none; flex-direction: column; border-radius: 16px; overflow: hidden; color: #f1f1f1;
        background: rgba(24,24,24,.97); box-shadow: 0 12px 40px rgba(0,0,0,.55); border: 1px solid rgba(255,255,255,.08);
        font: 14px/1.35 Roboto, sans-serif; }
      .jam-panel.open { display: flex; }
      .jam-head { display: flex; align-items: center; gap: 10px; padding: 14px 16px; background: linear-gradient(135deg, #e8642c, #b83f9e); }
      .jam-head h2 { margin: 0; font-size: 18px; font-weight: 700; flex: 1; }
      .jam-badge { font-size: 11px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase;
        padding: 3px 8px; border-radius: 99px; background: rgba(0,0,0,.28); }
      .jam-x { all: unset; cursor: pointer; width: 26px; height: 26px; display: grid; place-items: center; border-radius: 50%; }
      .jam-x:hover { background: rgba(0,0,0,.25); }
      .jam-body { overflow-y: auto; padding: 14px 16px 16px; display: flex; flex-direction: column; gap: 14px; }
      .jam-sub { margin: 0; color: #aaa; }
      .jam-btn { all: unset; box-sizing: border-box; cursor: pointer; text-align: center; padding: 10px 14px; border-radius: 99px;
        font-weight: 600; background: #fff; color: #111; }
      .jam-btn:hover { background: #e9e9e9; }
      .jam-btn.ghost { background: rgba(255,255,255,.1); color: #fff; }
      .jam-btn.ghost:hover { background: rgba(255,255,255,.18); }
      .jam-btn.small { padding: 6px 12px; font-size: 13px; }
      .jam-row { display: flex; gap: 8px; }
      .jam-row > * { flex: 1; }
      .jam-code { display: flex; align-items: center; gap: 8px; padding: 10px 12px; border-radius: 12px; background: rgba(255,255,255,.07); }
      .jam-code code { flex: 1; font: 600 13px ui-monospace, monospace; word-break: break-all; }
      .jam-label { margin: 0 0 6px; font-size: 12px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase; color: #9a9a9a; }
      .jam-people { display: flex; flex-wrap: wrap; gap: 8px; }
      .jam-person { display: flex; align-items: center; gap: 6px; padding: 3px 10px 3px 3px; border-radius: 99px; background: rgba(255,255,255,.07); font-size: 13px; }
      .jam-avatar { width: 24px; height: 24px; border-radius: 50%; display: grid; place-items: center; font-weight: 700; font-size: 12px; color: #111; }
      .jam-switch { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 8px 0; cursor: pointer; }
      .jam-switch .track { width: 38px; height: 22px; border-radius: 99px; background: #555; position: relative; flex: none; transition: background .15s; }
      .jam-switch .track::after { content: ''; position: absolute; top: 3px; left: 3px; width: 16px; height: 16px; border-radius: 50%; background: #fff; transition: transform .15s; }
      .jam-switch.on .track { background: #e8642c; }
      .jam-switch.on .track::after { transform: translateX(16px); }
      .jam-switch.locked { cursor: default; opacity: .75; }
      .jam-queue { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 2px; }
      .jam-item { display: flex; align-items: center; gap: 10px; padding: 7px 4px; border-radius: 10px; }
      .jam-item:hover { background: rgba(255,255,255,.06); }
      .jam-item .n { width: 18px; color: #888; text-align: right; font-size: 12px; }
      .jam-item .t { flex: 1; min-width: 0; }
      .jam-item .t b { display: block; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
      .jam-item .t span { color: #999; font-size: 12px; }
      .jam-item button { all: unset; cursor: pointer; width: 26px; height: 26px; display: grid; place-items: center; border-radius: 50%; color: #ccc; }
      .jam-item button:hover { background: rgba(255,255,255,.14); color: #fff; }
      .jam-empty { color: #888; padding: 6px 0; }
    `);

    const COLORS = ['#ffb74d', '#81c784', '#64b5f6', '#ba68c8', '#e57373', '#4dd0e1', '#fff176'];
    const colorFor = (name) => COLORS[[...name].reduce((a, c) => a + c.charCodeAt(0), 0) % COLORS.length];
    const person = (name, host) => pear.el('span', { class: 'jam-person' }, [
      pear.el('span', { class: 'jam-avatar', style: { background: colorFor(name) }, text: (name[0] || '?').toUpperCase() }),
      pear.el('span', { text: host ? name + ' (host)' : name }),
    ]);
    const btn = (label, onclick, cls = '') => pear.el('button', { class: 'jam-btn ' + cls, onclick, text: label });
    const copy = (text, done) => {
      (navigator.clipboard ? navigator.clipboard.writeText(text) : Promise.reject()).then(() => pear.toast(done, 3000), () => pear.toast(text, 8000));
    };
    const toggle = (label, on, canEdit, action) => {
      const row = pear.el('div', { class: 'jam-switch' + (on ? ' on' : '') + (canEdit ? '' : ' locked'),
        onclick: canEdit ? () => ACTION(action) : null }, [pear.el('span', { text: label }), pear.el('span', { class: 'track' })]);
      return row;
    };

    const panel = pear.el('div', { class: 'jam-panel', role: 'dialog', 'aria-label': 'Jam' });
    ctx.mount(panel);

    const draw = () => {
      panel.classList.toggle('open', open);
      if (!open) return;
      panel.replaceChildren();
      const head = pear.el('div', { class: 'jam-head' }, [
        pear.el('h2', { text: 'Jam' }),
        state.active ? pear.el('span', { class: 'jam-badge', text: state.host ? 'Host' : 'Guest' }) : null,
        pear.el('button', { class: 'jam-x', title: 'Close', 'aria-label': 'Close', onclick: () => { open = false; draw(); }, text: '✕' }),
      ]);
      const body = pear.el('div', { class: 'jam-body' });
      panel.append(head, body);

      if (!state.active) {
        body.append(
          pear.el('p', { class: 'jam-sub', text: 'Listen together. Everyone can add songs to the queue, and you all hear the same thing at the same time.' }),
          btn('Start a Jam', () => ACTION('host')),
          btn('Join with a code or link', () => ACTION('join'), 'ghost'),
          btn('Relay address…', () => ACTION('set-relay'), 'ghost small'),
        );
        return;
      }

      if (state.connecting) {
        body.append(pear.el('p', { class: 'jam-sub', text: 'Connecting to the host…' }));
      }

      if (state.code) {
        body.append(pear.el('div', {}, [
          pear.el('p', { class: 'jam-label', text: 'Invite friends' }),
          pear.el('div', { class: 'jam-code' }, [pear.el('code', { text: state.code })]),
          pear.el('div', { class: 'jam-row', style: { marginTop: '8px' } }, [
            btn('Copy code', () => copy(state.code, 'Jam code copied'), 'ghost small'),
            btn('Copy link', () => copy(state.link, 'Jam link copied'), 'ghost small'),
          ]),
        ]));
      }

      const people = pear.el('div', { class: 'jam-people' });
      if (state.host) people.append(person(state.name || 'You', true));
      else people.append(person('Host', true), person(state.name || 'You', false));
      for (const m of state.members || []) if (m !== state.name) people.append(person(m, false));
      body.append(pear.el('div', {}, [pear.el('p', { class: 'jam-label', text: 'In this Jam' }), people]));

      const rules = state.rules || {};
      body.append(pear.el('div', {}, [
        pear.el('p', { class: 'jam-label', text: state.host ? 'Rules' : 'Rules set by the host' }),
        toggle('Everyone controls playback', rules.control === 'all', !!state.host, 'toggle-control'),
        toggle('Guests can add songs', !!rules.guests_add, !!state.host, 'toggle-add'),
      ]));

      const q = state.queue || [];
      const list = pear.el('ul', { class: 'jam-queue' });
      q.forEach((t, i) => {
        list.append(pear.el('li', { class: 'jam-item' }, [
          pear.el('span', { class: 'n', text: String(i + 1) }),
          pear.el('div', { class: 't' }, [pear.el('b', { text: t.title || t.v }), pear.el('span', { text: t.by ? 'Added by ' + t.by : '' })]),
          state.host ? pear.el('button', { title: 'Play now', 'aria-label': 'Play now', onclick: () => ACTION('play:' + i), text: '▶' }) : null,
          state.host ? pear.el('button', { title: 'Remove', 'aria-label': 'Remove', onclick: () => ACTION('remove:' + i), text: '✕' }) : null,
        ]));
      });
      body.append(pear.el('div', {}, [
        pear.el('p', { class: 'jam-label', text: 'Up next' }),
        q.length ? list : pear.el('div', { class: 'jam-empty', text: 'Nothing queued yet. Play a song, then add it here.' }),
      ]));

      body.append(
        btn('Add the current song', () => ACTION('add')),
        btn('Leave the Jam', () => ACTION('leave'), 'ghost'),
      );
    };

    ctx.on('jam', (s) => {
      const wasActive = state.active;
      state = s || { active: false };
      // Open the panel when a Jam begins; close it when it ends.
      if (state.active && !wasActive) open = true;
      if (!state.active && wasActive) open = false;
      draw();
    });
    ctx.command('jam-panel', () => { open = !open; draw(); });
    ctx.playerButton('Jam', 'M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4zM20 8h-2v2h-2v2h2v2h2v-2h2v-2h-2V8z', () => { open = !open; draw(); });

    // Ask for the current state, in case the page was reloaded mid-Jam.
    ACTION('sync');
  },
});
