// Record player: the song's artwork on a spinning vinyl, in place of the
// still cover on the player page. Music videos are left alone.
pear.plugin('record-player', {
  start(ctx) {
    ctx.style(window.oxideRecord.css + `
      .oxide-record { position: absolute; inset: 0; z-index: 2; display: grid; place-items: center;
        background: var(--ytmusic-background, #030303); container-type: size; }
      .oxide-record > .oxr { width: min(100cqw, 100cqh); }
    `);
    const art = pear.el('img', { alt: '' });
    const deck = window.oxideRecord.build(art, {
      toggle: () => { const v = pear.video; if (v) v.paused ? pear.command('play') : pear.command('pause'); },
      play: () => pear.command('play'),
      pause: () => pear.command('pause'),
      next: () => pear.command('next'),
      previous: () => pear.command('previous'),
      seekBy: (d) => pear.command('seekBy', d),
      seekTo: (f) => { if (pear.duration() > 0) pear.command('seek', f * pear.duration()); },
    });
    const box = pear.el('div', { class: 'oxide-record' }, [deck]);
    const song = (s) => { if (s?.artUrl && art.getAttribute('src') !== s.artUrl) art.src = s.artUrl; };
    ctx.on('song', song);
    ctx.on('time', song);
    song(pear.song);
    ctx.watch('ytmusic-player#player #song-image', (host) => {
      if (getComputedStyle(host).position === 'static') host.style.position = 'relative';
      host.append(box);
    });
    const state = () => window.oxideRecord.set(deck, !!pear.video && !pear.video.paused, pear.duration() > 0 ? pear.position() / pear.duration() : 0);
    for (const ev of ['play', 'playing', 'pause', 'seeked']) ctx.listen(document, ev, state, true);
    ctx.interval(state, 500);
    ctx.cleanup(() => box.remove());
  },
});
