// The record player view: a picture disc (the cover pressed into the vinyl)
// on a small turntable. Shared by the on-screen display, the offline player
// and the "Record player" plugin on YouTube Music (which enforces Trusted
// Types, so nodes are built one by one). It's all drawn on a 100×100 grid, so
// it looks the same at 100px and filling a window.
//
// `set(deck, playing, progress)` turns the record and moves the arm. Built
// with controls it can also be played by hand: click the record or the speed
// knob to play and pause, turn the record to seek, flick it sideways to skip,
// and drag the arm to drop the needle somewhere else (or lift it off).
(function () {
  if (window.oxideRecord) return;
  // The arm's angle: 0 is parked, then from the first groove to the last.
  const FIRST = 4, LAST = 27;
  const SECONDS_PER_TURN = 20;
  const css = `
    .oxr { position: relative; width: 100%; aspect-ratio: 1; user-select: none; }
    .oxr > svg, .oxr-disc, .oxr-turn, .oxr-turn > svg { position: absolute; display: block; fill: none; overflow: visible; }
    .oxr > svg, .oxr-turn > svg { inset: 0; width: 100%; height: 100%; pointer-events: none; }
    /* A turn is stepped 30 times a second: smooth to the eye, and far cheaper
       than redrawing at a fast screen's full rate. */
    /* The record: centred at (46, 52) on the deck, 81 across. */
    .oxr-disc { left: 5.5%; top: 11.5%; width: 81%; height: 81%; border-radius: 50%; animation: oxr-spin 1.8s steps(54) infinite; animation-play-state: paused; }
    .oxr.on > .oxr-disc { animation-play-state: running; }
    .oxr-turn { inset: 0; border-radius: 50%; }
    .oxr-art { position: absolute; inset: 1.5%; border-radius: 50%; overflow: hidden; background: #6b5a48; }
    .oxr-art > * { width: 100% !important; height: 100% !important; object-fit: cover; display: block; margin: 0; border-radius: 0 !important; pointer-events: none; -webkit-user-drag: none; }
    /* Light on the grooves: it stays put while the record turns under it. */
    .oxr-shine { position: absolute; left: 5.5%; top: 11.5%; width: 81%; height: 81%; border-radius: 50%; pointer-events: none; mix-blend-mode: screen;
      background: conic-gradient(from 0deg, transparent 20deg, rgba(255,255,255,.24) 48deg, transparent 82deg, transparent 200deg, rgba(255,255,255,.18) 228deg, transparent 262deg);
      -webkit-mask: radial-gradient(closest-side, transparent 22%, #000 27%, #000 97%, transparent 99%); mask: radial-gradient(closest-side, transparent 22%, #000 27%, #000 97%, transparent 99%); }
    .oxr-arm { transform-origin: 87px 17px; transition: transform .9s cubic-bezier(.45, .05, .25, 1); }
    /* By hand. */
    .oxr.live .oxr-disc { cursor: grab; touch-action: none; }
    .oxr.live.held .oxr-disc { cursor: grabbing; animation-play-state: paused; }
    .oxr.live .oxr-grip { pointer-events: all; cursor: grab; touch-action: none; }
    .oxr.live .oxr-knob { pointer-events: all; cursor: pointer; }
    .oxr.live.lifting .oxr-arm { transition: none; }
    .oxr.live.lifting .oxr-grip { cursor: grabbing; }
    .oxr-tip { position: absolute; left: 46%; top: 52%; transform: translate(-50%, -50%); padding: 6px 12px; border-radius: 999px; pointer-events: none;
      background: rgba(10,10,12,.85); color: #fff; font: 700 14px/1.2 system-ui, sans-serif; font-variant-numeric: tabular-nums; white-space: nowrap; }
    .oxr-tip:empty { display: none; }
    @keyframes oxr-spin { to { transform: rotate(360deg); } }
    @media (prefers-reduced-motion: reduce) { .oxr-disc { animation: none; } .oxr-arm { transition: none; } }
  `;
  const div = (cls, kids = []) => {
    const n = document.createElement('div');
    n.className = cls;
    n.append(...kids);
    return n;
  };
  const shape = (tag, attrs = {}, kids = []) => {
    const n = document.createElementNS('http://www.w3.org/2000/svg', tag);
    for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, v);
    n.append(...kids);
    return n;
  };
  const svg = (kids) => shape('svg', { viewBox: '0 0 100 100', 'aria-hidden': 'true' }, kids);
  const circle = (cx, cy, r, attrs) => shape('circle', { cx, cy, r, ...attrs });
  // Gradients are looked up by id, so each deck gets its own.
  let decks = 0;
  const gradient = (tag, id, attrs, stops) => shape(tag, { id, ...attrs },
    stops.map(([offset, color, opacity = 1]) => shape('stop', { offset, 'stop-color': color, 'stop-opacity': opacity })));

  // The wooden plinth, the platter's metal rim and the controls.
  const base = (n) => svg([
    shape('defs', {}, [
      gradient('linearGradient', `oxr-wood${n}`, { x1: 0, y1: 0, x2: 1, y2: 1 }, [[0, '#6e4630'], [0.45, '#4a2d1f'], [1, '#24140d']]),
      gradient('linearGradient', `oxr-rim${n}`, { x1: 0, y1: 0, x2: 1, y2: 1 }, [[0, '#f4f5f7'], [0.35, '#7c7f87'], [0.65, '#c9cbd1'], [1, '#44464d']]),
    ]),
    shape('rect', { x: 0.5, y: 0.5, width: 99, height: 99, rx: 7, fill: `url(#oxr-wood${n})` }),
    // Grain, and a lit top edge.
    ...[9, 23, 38, 61, 77, 90].map((y, i) => shape('path', { d: `M2 ${y}C28 ${y - 3 + (i % 3) * 2} 64 ${y + 4 - (i % 2) * 5} 98 ${y + 1}`, stroke: '#000', 'stroke-opacity': 0.13, 'stroke-width': 0.7 })),
    shape('rect', { x: 1.2, y: 1.2, width: 97.6, height: 97.6, rx: 6.4, stroke: '#fff', 'stroke-opacity': 0.16, 'stroke-width': 0.6 }),
    // Platter: shadow, rim and its strobe dots.
    circle(46.8, 53.6, 43.4, { fill: '#000', 'fill-opacity': 0.4 }),
    circle(46, 52, 43, { fill: `url(#oxr-rim${n})` }),
    circle(46, 52, 41.8, { stroke: '#17181b', 'stroke-width': 1.4, 'stroke-dasharray': '0.7 1.1' }),
    circle(46, 52, 40.9, { fill: '#0c0c0e' }),
    // Arm base, and the speed knob with its lamp.
    circle(87.6, 18.2, 9, { fill: '#000', 'fill-opacity': 0.35 }),
    circle(87, 17, 8.6, { fill: `url(#oxr-rim${n})` }),
    circle(87, 17, 6.4, { fill: '#26272c' }),
    circle(91, 91, 4.2, { fill: `url(#oxr-rim${n})` }),
    shape('path', { d: 'M91 91L91 87.6', stroke: '#26272c', 'stroke-width': 1.1, 'stroke-linecap': 'round' }),
    circle(91, 82.6, 1.1, { fill: '#e8642c' }),
    circle(91, 91, 6, { class: 'oxr-knob', fill: 'transparent' }),
  ]);

  // Over the cover: fine grooves, the gaps between tracks, a dark rim.
  const grooves = () => {
    const kids = [];
    for (let r = 14, i = 0; r < 47.5; r += 0.8, i++) {
      kids.push(circle(50, 50, r, { stroke: i % 2 ? '#fff' : '#000', 'stroke-opacity': i % 2 ? 0.07 : 0.16, 'stroke-width': 0.28 }));
    }
    for (const r of [24, 34, 42]) kids.push(circle(50, 50, r, { stroke: '#000', 'stroke-opacity': 0.4, 'stroke-width': 0.6 }));
    kids.push(circle(50, 50, 48.9, { stroke: '#000', 'stroke-opacity': 0.55, 'stroke-width': 2.2 }));
    kids.push(circle(50, 50, 49.7, { stroke: '#fff', 'stroke-opacity': 0.22, 'stroke-width': 0.5 }));
    // The plain centre and the spindle.
    kids.push(circle(50, 50, 11.5, { fill: '#141417' }));
    kids.push(circle(50, 50, 11.5, { stroke: '#c9cbd1', 'stroke-opacity': 0.55, 'stroke-width': 0.6 }));
    kids.push(circle(50, 50, 7.5, { stroke: '#fff', 'stroke-opacity': 0.09, 'stroke-width': 0.4 }));
    kids.push(circle(50, 50, 2.8, { fill: '#c9cbd1', stroke: '#3a3b40', 'stroke-width': 0.8 }));
    kids.push(circle(49.2, 49.2, 0.9, { fill: '#fff' }));
    return svg(kids);
  };

  // Pivot at (87, 17); lowered, the needle rides the grooves.
  const arm = () => {
    const tube = 'M87 17L88.2 56Q88.4 62 85.6 66.5L84.6 68';
    const line = (d, stroke, width, extra = {}) => shape('path', { d, stroke, 'stroke-width': width, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', ...extra });
    return svg([shape('g', { class: 'oxr-arm' }, [
      shape('g', { transform: 'translate(1.8 2.4)', opacity: 0.35 }, [line(tube, '#000', 2.6), line('M84.4 68.4L81.6 74', '#000', 5)]),
      line('M87 17L86.7 7.5', '#9a9da5', 2),
      shape('rect', { x: 83.4, y: 4, width: 6.6, height: 7.6, rx: 2, fill: '#3b3d43', stroke: '#c9cbd1', 'stroke-width': 0.7 }),
      line(tube, '#8a8d95', 2.4),
      line(tube, '#f1f2f5', 1, { transform: 'translate(-0.4 0)' }),
      line('M84.4 68.4L81.6 74', '#1b1c20', 5.2),
      line('M83.9 69.4L82.4 72.4', '#e8642c', 2),
      circle(87, 17, 4, { fill: '#d5d7dd', stroke: '#55575e', 'stroke-width': 0.8 }),
      circle(87, 17, 1.4, { fill: '#55575e' }),
      // A wider, unseen handle along the arm.
      line('M88 38L88.2 56Q88.4 62 85.6 66.5L81.6 74', 'transparent', 10, { class: 'oxr-grip' }),
    ])]);
  };

  const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
  const armAt = (deck, degrees) => { deck.querySelector('.oxr-arm').style.transform = `rotate(${degrees}deg)`; };
  // Turn the record and put the arm where the song is (progress 0 to 1).
  const set = (deck, playing, progress) => {
    deck.classList.toggle('on', !!playing);
    if (deck.classList.contains('lifting')) return;
    const p = Number.isFinite(progress) ? clamp(progress, 0, 1) : 0;
    // Half-degree steps: the arm eases to each new spot, and moving it on every
    // call would keep that easing (and the redrawing) going without a break.
    armAt(deck, playing ? Math.round((FIRST + (LAST - FIRST) * p) * 2) / 2 : 0);
  };

  // `controls`: toggle(), play(), pause(), next(), previous(), seekBy(seconds),
  // seekTo(fraction).
  const interact = (deck, controls) => {
    const disc = deck.querySelector('.oxr-disc'), turn = deck.querySelector('.oxr-turn');
    const tip = deck.querySelector('.oxr-tip');
    let turned = 0;           // how far the record has been turned by hand
    const middle = (el) => { const r = el.getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; };
    const drag = (el, start, move, end) => el.addEventListener('pointerdown', (e) => {
      if (e.button !== 0) return;
      e.preventDefault();
      e.stopPropagation();
      el.setPointerCapture(e.pointerId);
      const state = start(e);
      const onMove = (ev) => move(ev, state);
      const done = (ev) => {
        el.removeEventListener('pointermove', onMove);
        el.removeEventListener('pointerup', done);
        el.removeEventListener('pointercancel', done);
        end(ev, state, ev.type === 'pointercancel');
      };
      el.addEventListener('pointermove', onMove);
      el.addEventListener('pointerup', done);
      el.addEventListener('pointercancel', done);
    });

    // The record: a click, a turn or a flick. Nothing seeks or skips until
    // it's let go, so the two aren't mistaken for each other half way.
    const angle = (e) => { const [cx, cy] = middle(disc); return Math.atan2(e.clientY - cy, e.clientX - cx) * 180 / Math.PI; };
    drag(disc,
      (e) => { deck.classList.add('held'); return { x: e.clientX, y: e.clientY, t: performance.now(), a: angle(e), total: 0, path: 0, px: e.clientX, py: e.clientY }; },
      (e, s) => {
        const a = angle(e);
        s.total += ((a - s.a + 540) % 360) - 180;
        s.a = a;
        s.path += Math.hypot(e.clientX - s.px, e.clientY - s.py);
        s.px = e.clientX; s.py = e.clientY;
        turn.style.transform = `rotate(${turned + s.total}deg)`;
        const secs = Math.round(s.total / 360 * SECONDS_PER_TURN);
        tip.textContent = secs && performance.now() - s.t > 200 ? `${secs > 0 ? '+' : '−'}${Math.abs(secs)}s` : '';
      },
      (e, s, cancelled) => {
        deck.classList.remove('held');
        tip.textContent = '';
        const dx = e.clientX - s.x, dy = e.clientY - s.y, far = Math.hypot(dx, dy), ms = performance.now() - s.t;
        // A flick is quick, sideways and straight; a turn is a curve.
        const flick = ms < 350 && Math.abs(dx) > deck.clientWidth * 0.25 && Math.abs(dy) < Math.abs(dx) * 0.5 && s.path < far * 1.1;
        if (cancelled || flick || s.path < 6) turn.style.transform = `rotate(${turned}deg)`;
        else turned = (turned + s.total) % 360;
        if (cancelled) return;
        if (s.path < 6) controls.toggle();
        else if (flick) dx < 0 ? controls.next() : controls.previous();
        else if (Math.abs(s.total) > 5) controls.seekBy(s.total / 360 * SECONDS_PER_TURN);
      });

    // The arm: follow the pointer round the pivot; drop it on a groove.
    const grip = deck.querySelector('.oxr-grip');
    const swing = (e) => {
      const r = deck.getBoundingClientRect();
      const px = r.left + r.width * 0.87, py = r.top + r.height * 0.17;
      return Math.atan2(e.clientY - py, e.clientX - px) * 180 / Math.PI;
    };
    drag(grip,
      (e) => {
        deck.classList.add('lifting');
        const now = /rotate\(([-\d.]+)deg\)/.exec(deck.querySelector('.oxr-arm').style.transform);
        return { from: swing(e), at: now ? Number(now[1]) : 0, to: now ? Number(now[1]) : 0, moved: false };
      },
      (e, s) => {
        const d = ((swing(e) - s.from + 540) % 360) - 180;
        if (Math.abs(d) > 1) s.moved = true;
        s.to = clamp(s.at + d, -2, LAST);
        armAt(deck, s.to);
        tip.textContent = s.to < FIRST / 2 ? 'Lift off to pause' : `${Math.round(clamp((s.to - FIRST) / (LAST - FIRST), 0, 1) * 100)}%`;
      },
      (e, s, cancelled) => {
        deck.classList.remove('lifting');
        tip.textContent = '';
        if (cancelled || !s.moved) { armAt(deck, s.at); return; }
        if (s.to < FIRST / 2) { armAt(deck, 0); controls.pause(); return; }
        armAt(deck, s.to);
        controls.seekTo(clamp((s.to - FIRST) / (LAST - FIRST), 0, 0.99));
        controls.play();
      });

    deck.querySelector('.oxr-knob').addEventListener('click', (e) => { e.stopPropagation(); controls.toggle(); });
    // The page underneath has its own click-to-pause; once is enough.
    deck.addEventListener('click', (e) => e.stopPropagation());
  };

  // A turntable with `art` (an image or any element) pressed into the record.
  const build = (art, controls) => {
    const n = ++decks;
    const deck = div('oxr', [
      base(n),
      div('oxr-disc', [div('oxr-turn', [div('oxr-art', art ? [art] : []), grooves()])]),
      div('oxr-shine'),
      arm(),
      div('oxr-tip'),
    ]);
    if (controls) {
      deck.classList.add('live');
      deck.title = 'Click: play or pause · Turn: seek · Flick: skip · Drag the arm: jump';
      interact(deck, controls);
    }
    return deck;
  };
  window.oxideRecord = { css, build, set };
})();
