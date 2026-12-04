// Continue between devices: the "carry on from your phone" card and the pairing
// code. The Rust half does the rest.
pear.plugin('continue', {
  start(ctx) {
    const ACTION = (a) => pear.invoke('menu_click', { id: 'action:continue:' + a });
    // Songs to put after the one we are carrying on, once its page has loaded.
    const CARRY = 'oxide-continue-queue';

    ctx.style(`
      .cont-card { position: fixed; left: 16px; bottom: 88px; z-index: 2147482000; display: flex; align-items: center; gap: 12px;
        max-width: min(420px, calc(100vw - 32px)); padding: 10px 10px 10px 12px; border-radius: 16px; color: #f1f1f1;
        background: rgba(24,24,24,.97); border: 1px solid rgba(255,255,255,.08); box-shadow: 0 12px 40px rgba(0,0,0,.55);
        font: 14px/1.35 Roboto, sans-serif; }
      .cont-card img { width: 44px; height: 44px; border-radius: 8px; object-fit: cover; flex: none; }
      .cont-text { min-width: 0; }
      .cont-text small { display: block; color: #aaa; }
      .cont-text b { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-weight: 600; }
      .cont-go { all: unset; cursor: pointer; flex: none; padding: 8px 14px; border-radius: 99px; background: #fff; color: #111; font-weight: 600; }
      .cont-x { all: unset; cursor: pointer; flex: none; width: 28px; height: 28px; display: grid; place-items: center; border-radius: 50%; }
      .cont-x:hover { background: rgba(255,255,255,.12); }
      .cont-go:focus-visible, .cont-x:focus-visible { outline: 2px solid #fff; outline-offset: 2px; }
      .cont-panel { position: fixed; right: 16px; bottom: 96px; z-index: 2147482100; width: 300px; display: flex; flex-direction: column;
        gap: 10px; padding: 16px; border-radius: 16px; color: #f1f1f1; background: rgba(24,24,24,.98);
        border: 1px solid rgba(255,255,255,.08); box-shadow: 0 12px 40px rgba(0,0,0,.55); font: 14px/1.4 Roboto, sans-serif; }
      .cont-panel h2 { margin: 0; font-size: 16px; }
      .cont-panel p { margin: 0; color: #aaa; }
      .cont-panel button { all: unset; box-sizing: border-box; cursor: pointer; text-align: center; padding: 10px 14px; border-radius: 99px;
        font-weight: 600; background: rgba(255,255,255,.1); }
      .cont-panel button.main { background: #fff; color: #111; }
      .cont-panel button:focus-visible { outline: 2px solid #fff; outline-offset: 2px; }
      .cont-panel button.cont-device { display: flex; justify-content: space-between; gap: 12px; text-align: left; border-radius: 12px; }
      .cont-device span { font-weight: 400; opacity: .7; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
      .cont-shade { position: fixed; inset: 0; z-index: 2147482500; display: grid; place-items: center; background: rgba(0,0,0,.7); }
      .cont-pair { width: 320px; padding: 24px; border-radius: 20px; background: #1b1b1b; color: #f1f1f1; text-align: center;
        font: 14px/1.45 Roboto, sans-serif; }
      .cont-pair h2 { margin: 0 0 6px; font-size: 18px; }
      .cont-pair p { margin: 0 0 14px; color: #aaa; }
      .cont-qr { display: inline-block; background: #fff; padding: 8px; border-radius: 12px; line-height: 0; }
      .cont-pair .row { display: flex; gap: 8px; margin-top: 16px; }
      .cont-pair button { all: unset; cursor: pointer; flex: 1; padding: 10px; border-radius: 99px; background: rgba(255,255,255,.1); font-weight: 600; }
      .cont-pair button:focus-visible { outline: 2px solid #fff; }
    `);

    const time = (s) => Math.floor(s / 60) + ':' + String(Math.floor(s % 60)).padStart(2, '0');

    let card = null;
    const show = ({ offer } = {}) => {
      if (!offer && card?.getAttribute('role') === 'dialog') return;
      card?.remove();
      card = null;
      if (!offer) return;
      card = pear.el('div', { class: 'cont-card', role: 'status' }, [
        pear.el('img', { src: 'https://i.ytimg.com/vi/' + offer.v + '/default.jpg', alt: '' }),
        pear.el('div', { class: 'cont-text' }, [
          pear.el('small', { text: 'From your ' + offer.from.toLowerCase() + ' · ' + time(offer.t) }),
          pear.el('b', { text: offer.title || 'Your song' }),
        ]),
        pear.el('button', { class: 'cont-go', text: 'Continue here', onclick: () => ACTION('take') }),
        pear.el('button', { class: 'cont-x', 'aria-label': 'Not now', text: '✕', onclick: () => ACTION('dismiss') }),
      ]);
      document.body.append(card);
    };
    ctx.on('handoff', show);

    let shade = null;
    const close = () => { shade?.remove(); shade = null; };
    ctx.on('handoff-paired', close);
    ctx.on('handoff-pair', ({ svg, link }) => {
      close();
      const qr = pear.el('div', { class: 'cont-qr' });
      // As an image, so nothing in it can run.
      if (svg) qr.append(pear.el('img', { src: 'data:image/svg+xml,' + encodeURIComponent(svg), alt: 'Pairing code', width: '220' }));
      shade = pear.el('div', { class: 'cont-shade' }, [
        pear.el('div', { class: 'cont-pair', role: 'dialog', 'aria-label': 'Pair your phone' }, [
          pear.el('h2', { text: 'Pair your phone' }),
          pear.el('p', { text: 'Scan this with your phone camera. Only do this with your own devices.' }),
          qr,
          pear.el('div', { class: 'row' }, [
            pear.el('button', { text: 'Copy link', onclick: () => navigator.clipboard.writeText(link).then(() => pear.toast('Pairing link copied')) }),
            pear.el('button', { text: 'Done', onclick: close }),
          ]),
        ]),
      ]);
      document.body.append(shade);
    });

    ctx.command('handoff-play', ({ v, t = 0, q = [] }) => {
      sessionStorage.setItem(CARRY, JSON.stringify({ v, q }));
      location.href = 'https://music.youtube.com/watch?v=' + v + '&oxide_t=' + Math.floor(t);
    });

    let carrying = false;
    const carry = async () => {
      const waiting = JSON.parse(sessionStorage.getItem(CARRY) || 'null');
      const u = pear.upNext();
      // The player knows the song before Up next does. Adding now would put
      // the songs into a list that is about to be built, and leave this one out.
      if (carrying || !waiting || !u || u.current() !== waiting.v || u.ids()[u.selected()] !== waiting.v) return;
      carrying = true;
      sessionStorage.removeItem(CARRY);
      try {
        let at = u.selected() + 1;
        for (const v of waiting.q) {
          if (u.ids()[at] !== v && !(await u.insert(v, at))) continue;
          at++;
        }
      } catch (e) {
        console.error('[oxide] continue queue', e);
      } finally {
        carrying = false;
      }
    };

    // ---- the account: devices find each other through a private playlist ----
    const each = (node, fn) => {
      if (!node || typeof node !== 'object') return;
      for (const [key, value] of Object.entries(node)) { fn(key, value); each(value, fn); }
    };
    const text = (runs) => (runs?.runs || []).map((r) => r.text).join('');
    const signedIn = () => !!window.ytcfg?.get('LOGGED_IN');
    const net = () => document.querySelector('ytmusic-app')?.networkManager;

    // Our own playlists of that name. Throws rather than answer "none" when
    // the library couldn't be read, or a second playlist would be made.
    const find = async (title) => {
      const ids = new Set();
      let request = { browseId: 'FEmusic_liked_playlists' };
      for (let page = 0; request && page < 10; page++) {
        const data = await net().fetch('browse', request);
        if (!data?.contents && !data?.continuationContents && !data?.onResponseReceivedActions) throw new Error('no library');
        let more = null;
        each(data, (key, value) => {
          if (key === 'musicTwoRowItemRenderer' && text(value.title) === title) {
            const id = value.navigationEndpoint?.browseEndpoint?.browseId;
            if (id) ids.add(id);
          }
          if (key === 'nextContinuationData') more = value.continuation;
          if (key === 'continuationCommand') more = value.token;
        });
        request = more ? { continuation: more } : null;
      }
      const found = [];
      for (const id of [...ids].slice(0, 5)) {
        const data = await net().fetch('browse', { browseId: id });
        // Only the owner of a playlist is sent its edit header.
        let header = null;
        each(data, (key, value) => { if (key === 'musicPlaylistEditHeaderRenderer') header = value; });
        found.push({ id, description: text(header?.description), privacy: header?.privacy || '' });
      }
      return found;
    };

    let looking = false;
    const look = async ({ title, asked }, tries = 0) => {
      if (looking) return;
      if (!net() || !window.ytcfg) {
        if (tries < 20) ctx.timeout(() => look({ title, asked }, tries + 1), 1500);
        return;
      }
      if (!signedIn()) {
        if (asked) pear.toast('Sign in first, then try again.');
        return;
      }
      looking = true;
      try {
        ACTION('found:' + JSON.stringify(await find(title)));
      } catch (e) {
        console.error('[oxide] continue account', e);
        if (asked) pear.toast("Couldn't read your library. Try again.");
      } finally {
        looking = false;
      }
    };
    ctx.on('handoff-account', (wanted) => look(wanted));

    ctx.on('handoff-create', async ({ title, description }) => {
      try {
        const made = await net().fetch('playlist/create', { title, description, privacyStatus: 'PRIVATE' });
        if (!made?.playlistId) throw new Error('not created');
        pear.toast('Syncing is on. Added a private playlist to your library.', 6000);
      } catch (e) {
        console.error('[oxide] continue create', e);
        pear.toast("Couldn't turn on syncing. Try again.");
      }
    });

    ctx.on('handoff-ask', () => {
      card?.remove();
      const answer = (a) => () => { card?.remove(); card = null; ACTION(a); };
      card = pear.el('div', { class: 'cont-card', role: 'dialog', 'aria-label': 'Sync your devices' }, [
        pear.el('div', { class: 'cont-text' }, [
          pear.el('b', { text: 'Carry on across your devices?' }),
          pear.el('small', { text: 'Adds a private playlist to your library.' }),
        ]),
        pear.el('button', { class: 'cont-go', text: 'Turn on', onclick: answer('account-on') }),
        pear.el('button', { class: 'cont-x', 'aria-label': 'No thanks', text: '✕', onclick: answer('account-off') }),
      ]);
      document.body.append(card);
    });

    // ---- the devices button in the player bar -------------------------------
    let panel = null;
    let drawn = '';
    const shut = () => { panel?.remove(); panel = null; drawn = ''; };
    const button = (label, action) => pear.el('button', {
      text: label,
      onclick: () => { ACTION(action); if (action === 'unpair') ctx.timeout(() => ACTION('panel'), 300); else shut(); },
    });
    // One line per device; the one with the music is marked.
    const device = (name, note, on, pick) => pear.el('button', {
      class: 'cont-device' + (on ? ' main' : ''), onclick: () => { pick?.(); shut(); },
    }, [pear.el('b', { text: name }), pear.el('span', { text: note })]);
    ctx.on('handoff-panel', ({ paired, other, offer, devices = [], playing }) => {
      if (!panel) return;
      // Redrawn only on a change, so a click isn't lost mid-press.
      const now = JSON.stringify([paired, other, offer && offer.v, devices.map((d) => d.id), playing]);
      if (now === drawn) return;
      drawn = now;
      const rows = [pear.el('h2', { text: 'Your devices' })];
      if (!paired) {
        rows.push(
          pear.el('p', { text: 'Carry on from your phone where you left off.' }),
          button('Sync with my Google account', 'account-on'),
          button('Pair with a QR code', 'pair'),
        );
      } else {
        rows.push(device('This computer', playing ? 'Playing' : offer ? 'Tap to play here' : '', playing,
          offer ? () => ACTION('take') : null));
        // Not heard from lately: still listed, and whichever answers takes it.
        const others = devices.length ? devices : other ? [{ id: '', name: other }] : [];
        for (const d of others) {
          rows.push(device(d.name === 'Phone' ? 'Phone' : d.name, playing ? 'Tap to play there' : offer ? offer.title : '', false,
            () => ACTION('send:' + d.id)));
        }
        if (!others.length) rows.push(pear.el('p', { text: 'Waiting for your phone. Open Oxide on it.' }));
        rows.push(button('Show QR code', 'pair'), button('Unpair', 'unpair'));
      }
      panel.replaceChildren(...rows);
    });
    ctx.playerButton('Devices', 'M4 6h18V4H4c-1.1 0-2 .9-2 2v11H0v3h14v-3H4V6zm19 2h-6c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h6c.55 0 1-.45 1-1V9c0-.55-.45-1-1-1zm-1 9h-4v-7h4v7z', () => {
      if (panel) { shut(); return; }
      panel = pear.el('div', { class: 'cont-panel', role: 'dialog', 'aria-label': 'Your devices' });
      document.body.append(panel);
      ACTION('panel');
    });
    ctx.interval(() => { if (panel) ACTION('panel'); }, 2000);
    ctx.listen(document, 'keydown', (e) => { if (e.key === 'Escape') shut(); });
    ctx.cleanup(shut);

    // Tell the app what comes next, so the phone gets the queue too.
    let sent = '';
    const report = () => {
      const u = pear.upNext();
      if (!u || u.selected() < 0) return;
      const list = u.coming().slice(0, 20).join(',');
      if (list !== sent) { sent = list; ACTION('queue:' + list); }
    };

    ctx.interval(() => { carry(); report(); }, 2000);
    ctx.listen(window, 'focus', () => ACTION('look'));
    ACTION('sync');
  },
});
