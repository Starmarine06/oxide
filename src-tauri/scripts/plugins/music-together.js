// Music Together: the Jam panel. The Rust half owns the session; this draws it
// and sends clicks back as plugin menu actions.
pear.plugin('music-together', {
  start(ctx) {
    const ACTION = (a) => pear.invoke('menu_click', { id: 'action:music-together:' + a });
    let state = { active: false };
    let open = false;
    let tab = 'queue'; // 'queue' | 'people' | 'settings'

    ctx.style(`
      .jam-panel { position: fixed; right: 16px; bottom: 96px; z-index: 2147482000; width: 340px; max-height: 70vh;
        display: none; flex-direction: column; border-radius: 16px; overflow: hidden; color: #f1f1f1;
        background: rgba(24,24,24,.97); box-shadow: 0 12px 40px rgba(0,0,0,.55); border: 1px solid rgba(255,255,255,.08);
        font: 14px/1.35 Roboto, sans-serif; }
      .jam-panel.open { display: flex; }
      .jam-head { display: flex; align-items: center; gap: 10px; padding: 12px 16px; border-bottom: 1px solid rgba(255,255,255,.1); }
      .jam-head h2 { margin: 0; font-size: 16px; font-weight: 700; }
      .jam-badge { margin-right: auto; font-size: 12px; color: #aaa; }
      .jam-x { all: unset; cursor: pointer; margin-left: auto; width: 26px; height: 26px; display: grid; place-items: center; border-radius: 50%; }
      .jam-x:hover { background: rgba(255,255,255,.1); }
      .jam-tabs { display: flex; gap: 8px; padding: 10px 16px 0; }
      .jam-tab { all: unset; cursor: pointer; padding: 6px 12px; border-radius: 8px; background: rgba(255,255,255,.1); font-weight: 500; font-size: 13px; }
      .jam-tab.on { background: #fff; color: #111; }
      .jam-foot { display: flex; gap: 8px; padding: 12px 16px; border-top: 1px solid rgba(255,255,255,.1); }
      .jam-foot > :first-child { flex: 1; }
      .jam-add { all: unset; box-sizing: border-box; display: flex; width: 100%; align-items: center; gap: 16px; cursor: pointer;
        padding: 0 16px; height: 48px; color: #f1f1f1; font: 14px Roboto, sans-serif; white-space: nowrap; }
      .jam-add:hover, .jam-add:focus-visible { background: rgba(255,255,255,.1); }
      .jam-add span:first-child { width: 24px; text-align: center; font-size: 20px; }
      .jam-body { overflow-y: auto; min-height: 120px; padding: 14px 16px 16px; display: flex; flex-direction: column; gap: 14px; }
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
      .jam-switch.on .track { background: #3ea6ff; }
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

    const canAdd = () => state.active && !state.connecting && (state.host || !!state.rules?.guests_add);

    const queueView = (body) => {
      const q = state.queue || [];
      if (!q.length) {
        body.append(pear.el('div', { class: 'jam-empty', text: canAdd()
          ? 'Nothing queued yet. Right-click any song and pick "Add to Jam queue".'
          : 'Nothing queued yet.' }));
        return;
      }
      const list = pear.el('ul', { class: 'jam-queue' });
      q.forEach((t, i) => {
        list.append(pear.el('li', { class: 'jam-item' }, [
          pear.el('span', { class: 'n', text: String(i + 1) }),
          pear.el('div', { class: 't' }, [pear.el('b', { text: t.title || t.v }), pear.el('span', { text: t.by ? 'Added by ' + t.by : '' })]),
          state.host ? pear.el('button', { title: 'Play now', 'aria-label': 'Play now', onclick: () => ACTION('play:' + i), text: '▶' }) : null,
          state.host ? pear.el('button', { title: 'Remove', 'aria-label': 'Remove', onclick: () => ACTION('remove:' + i), text: '✕' }) : null,
        ]));
      });
      body.append(list);
    };

    const peopleView = (body) => {
      const people = pear.el('div', { class: 'jam-people' });
      if (state.host) people.append(person(state.name || 'You', true));
      else people.append(person('Host', true), person(state.name || 'You', false));
      for (const m of state.members || []) if (m !== state.name) people.append(person(m, false));
      body.append(people);
    };

    const settingsView = (body) => {
      const rules = state.rules || {};
      body.append(
        pear.el('div', {}, [
          pear.el('p', { class: 'jam-label', text: state.host ? 'Rules' : 'Rules set by the host' }),
          toggle('Everyone controls playback', rules.control === 'all', !!state.host, 'toggle-control'),
          toggle('Guests can add songs', !!rules.guests_add, !!state.host, 'toggle-add'),
        ]),
        pear.el('div', {}, [
          pear.el('p', { class: 'jam-label', text: 'Jam code' }),
          pear.el('div', { class: 'jam-code' }, [
            pear.el('code', { text: state.code }),
            btn('Copy', () => copy(state.code, 'Jam code copied'), 'ghost small'),
          ]),
        ]),
      );
    };

    const draw = () => {
      panel.classList.toggle('open', open);
      if (!open) return;
      panel.replaceChildren();
      panel.append(pear.el('div', { class: 'jam-head' }, [
        pear.el('h2', { text: 'Jam' }),
        state.active ? pear.el('span', { class: 'jam-badge', text: state.host ? 'Host' : 'Guest' }) : null,
        pear.el('button', { class: 'jam-x', title: 'Close', 'aria-label': 'Close', onclick: () => { open = false; draw(); }, text: '✕' }),
      ]));
      const body = pear.el('div', { class: 'jam-body' });

      if (!state.active) {
        body.append(
          pear.el('p', { class: 'jam-sub', text: 'Listen together. You all hear the same thing at the same time.' }),
          btn('Start a Jam', () => ACTION('host')),
          btn('Join with a code or link', () => ACTION('join'), 'ghost'),
          btn('Relay address…', () => ACTION('set-relay'), 'ghost small'),
        );
        panel.append(body);
        return;
      }

      const count = (state.queue || []).length;
      const tabButton = (id, label) => pear.el('button', {
        class: 'jam-tab' + (tab === id ? ' on' : ''), 'aria-pressed': String(tab === id), text: label,
        onclick: () => { tab = id; draw(); },
      });
      panel.append(pear.el('div', { class: 'jam-tabs' }, [
        tabButton('queue', count ? 'Queue (' + count + ')' : 'Queue'),
        tabButton('people', 'People'),
        tabButton('settings', 'Settings'),
      ]));

      if (state.connecting) body.append(pear.el('p', { class: 'jam-sub', text: 'Connecting to the host…' }));
      else ({ queue: queueView, people: peopleView, settings: settingsView })[tab](body);

      panel.append(body, pear.el('div', { class: 'jam-foot' }, [
        btn('Copy invite link', () => copy(state.link, 'Jam link copied'), 'small'),
        btn('Leave', () => ACTION('leave'), 'ghost small'),
      ]));
    };

    // ---- the Jam queue lives in YouTube Music's own Up next --------------
    // BEGIN up-next
    // Songs go right after the playing one, so Next and a song ending move to
    // them with no page load. This uses the page's own queue store.
    const wait = (ms) => new Promise((r) => setTimeout(r, ms));
    const upNext = () => {
      const el = document.querySelector('#queue');
      const store = el?.queue?.store?.store;
      const app = document.querySelector('ytmusic-app');
      const player = document.querySelector('#movie_player');
      if (!store || !el.dispatch || !app?.networkManager?.fetch || !player?.getVideoData) return null;
      const q = () => store.getState().queue;
      const idOf = (it) => (it.playlistPanelVideoRenderer
        || it.playlistPanelVideoWrapperRenderer?.primaryRenderer?.playlistPanelVideoRenderer)?.videoId;
      return {
        player,
        ids: () => q().items.map(idOf),
        // What plays after this song, autoplay included.
        coming: () => q().items.slice(q().selectedItemIndex + 1).concat(q().automixItems || []).map(idOf).filter(Boolean),
        selected: () => q().selectedItemIndex,
        current: () => player.getVideoData()?.video_id,
        remove: (index) => el.dispatch({ type: 'REMOVE_ITEM', payload: index }),
        async insert(v, index) {
          const res = await app.networkManager.fetch('music/get_queue', { queueContextParams: q().queueContextParams, videoIds: [v] });
          const items = (res?.queueDatas || []).map((d) => d.content).filter(Boolean);
          if (!items.length) return false;
          el.dispatch({ type: 'ADD_ITEMS', payload: { nextQueueItemId: q().nextQueueItemId, index, items, shuffleEnabled: false, shouldAssignIds: true } });
          return true;
        },
      };
    };

    // The songs this panel put in Up next, so only those are ever taken out.
    let mirrored = [];
    const unplayable = new Set();
    let wanted = [];
    let hostNext = []; // guests only: what the host plays after this song
    let reported = ''; // host only: the upcoming songs last sent
    let syncing = false;
    let again = false;
    const mirror = async () => {
      if (syncing) { again = true; return; }
      syncing = true;
      try {
        do {
          again = false;
          const u = upNext();
          if (!u || u.selected() < 0 || !u.ids().length) break;
          // The front song has started; the host hasn't dropped it yet.
          const queued = wanted[0] === u.current() ? wanted.slice(1) : wanted;
          // The host's list may be a song or two old.
          const ahead = hostNext.slice(hostNext.indexOf(u.current()) + 1);
          const coming = [...new Set([...queued, ...ahead])];
          const want = coming.filter((v) => !unplayable.has(v));
          const after = () => u.ids().slice(u.selected() + 1);
          // Take out what left the Jam queue.
          for (const v of mirrored) {
            if (wanted.includes(v) || coming.includes(v)) continue;
            const i = after().indexOf(v);
            if (i >= 0) u.remove(u.selected() + 1 + i);
          }
          for (let i = 0; i < want.length; i++) {
            const list = after();
            if (list[i] === want[i]) continue;
            const old = mirrored.includes(want[i]) ? list.indexOf(want[i], i + 1) : -1;
            if (old >= 0) u.remove(u.selected() + 1 + old);
            if (!(await u.insert(want[i], u.selected() + 1 + i))) { unplayable.add(want[i]); again = true; break; }
          }
          mirrored = want;
        } while (again);
        const host = state.active && state.host ? upNext() : null;
        const list = host ? host.coming().slice(0, 5).join(',') : '';
        if (list && list !== reported) { reported = list; ACTION('upnext:' + list); }
      } catch (e) {
        console.error('[oxide] jam up next', e);
      } finally {
        syncing = false;
      }
    };

    // Play a song the Jam asked for, without loading a new page if possible.
    // True while the Jam itself is changing songs.
    let following = false;
    let last = null;
    const play = async ({ v, t = 0, paused = false }) => {
      following = true;
      const asked = Date.now();
      const url = 'https://music.youtube.com/watch?v=' + v + (t >= 1 ? '&t=' + Math.floor(t) : '');
      try {
        const u = upNext();
        if (!u || u.selected() < 0 || !u.ids().length) { location.href = url; return; }
        if (u.current() !== v) {
          const next = u.selected() + 1;
          if (u.ids()[next] !== v && !(await u.insert(v, next))) { location.href = url; return; }
          u.player.nextVideo();
          for (let i = 0; i < 40 && u.current() !== v; i++) await wait(250);
          if (u.current() !== v) { location.href = url; return; }
        }
        // A seek sent while the song is still loading is dropped, so check it.
        for (let i = 0; t >= 1 && i < 20; i++) {
          const target = t + (paused ? 0 : (Date.now() - asked) / 1000);
          if (Math.abs(u.player.getCurrentTime() - target) < 2) break;
          if (u.player.getDuration() > 0) u.player.seekTo(target, true);
          await wait(300);
        }
        if (paused) u.player.pauseVideo(); else u.player.playVideo();
      } catch (e) {
        console.error('[oxide] jam play', e);
        location.href = url;
      } finally {
        following = false;
        last = null;
      }
    };

    // Notice a guest leaving the host's song: Next lands on the song that was
    // next in line, anything else is a song of their own.
    const watchSong = () => {
      const u = upNext();
      if (!u || following || u.player.classList?.contains('ad-showing')) return;
      const id = u.current();
      if (!id) return;
      if (last && id !== last.id && state.active && !state.host && !state.connecting) {
        const ranOut = last.duration > 0 && last.time >= last.duration - 3;
        if (!ranOut) ACTION(id === last.next ? 'skip' : 'strayed');
      }
      last = { id, time: u.player.getCurrentTime(), duration: u.player.getDuration(), next: u.ids()[u.selected() + 1] };
    };
    // END up-next
    ctx.command('jam-play', play);
    // YouTube Music rebuilds Up next when the listener starts something else.
    ctx.interval(mirror, 2000);
    ctx.interval(watchSong, 500);

    // ---- "Add to Jam queue" in a song's own menu -------------------------

    // The song whose menu was last asked for (right-click or its menu button).
    let picked = null;
    const ROWS = 'ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer, ytmusic-player-queue-item';
    const idFrom = (href) => {
      try { return new URL(href, location.href).searchParams.get('v'); } catch (_) { return null; }
    };
    const songAt = (target) => {
      const row = target.closest?.(ROWS);
      if (!row) return null;
      const link = row.querySelector('a[href*="watch?v="]');
      const v = (link && idFrom(link.getAttribute('href'))) || row.data?.videoId || row.data?.playlistItemData?.videoId;
      if (!v) return null;
      const title = row.querySelector('.title-column .title, .song-title, .title')?.textContent?.trim() || '';
      return { v, title };
    };

    const offer = () => {
      for (const popup of document.querySelectorAll('ytmusic-menu-popup-renderer')) {
        popup.querySelector('.jam-add')?.remove();
        const list = popup.querySelector('tp-yt-paper-listbox');
        if (!list || !picked || !canAdd()) continue;
        const { v, title } = picked;
        list.prepend(pear.el('button', {
          class: 'jam-add', role: 'menuitem',
          onclick: () => {
            ACTION('add-id:' + v + ':' + title);
            document.body.click(); // closes the menu
          },
        }, [pear.el('span', { text: '+' }), pear.el('span', { text: 'Add to Jam queue' })]));
      }
    };
    const asked = (e) => {
      if (e.target.closest?.('.jam-add')) return;
      if (e.type === 'click' && !e.target.closest?.('ytmusic-menu-renderer')) return;
      picked = songAt(e.target);
      // YouTube Music fills the menu after this event, sometimes slowly.
      for (const ms of [50, 250, 700]) ctx.timeout(offer, ms);
    };
    ctx.listen(document, 'contextmenu', asked, true);
    ctx.listen(document, 'click', asked, true);
    ctx.cleanup(() => document.querySelectorAll('.jam-add').forEach((n) => n.remove()));

    ctx.on('jam', (s) => {
      const wasActive = state.active;
      state = s || { active: false };
      wanted = state.active ? (state.queue || []).map((t) => t.v) : [];
      hostNext = state.active && !state.host ? state.next || [] : [];
      if (!state.active) reported = '';
      if (!state.connecting) mirror();
      // Open the panel when a Jam begins; close it when it ends.
      if (state.active && !wasActive) { open = true; tab = 'queue'; }
      if (!state.active && wasActive) open = false;
      draw();
    });
    ctx.command('jam-panel', () => { open = !open; draw(); });
    ctx.playerButton('Jam', 'M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4zM20 8h-2v2h-2v2h2v2h2v-2h2v-2h-2V8z', () => { open = !open; draw(); });

    // Ask for the current state, in case the page was reloaded mid-Jam.
    ACTION('sync');
  },
});
