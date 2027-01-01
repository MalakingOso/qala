/* Qala pull-up themes. The drawer's layout and motion are a port of TodayLayout.kt and TodayDrawer.kt; a theme only changes what is drawn. */
'use strict';

const W = 390, H = 844, STATUS = 36, NAV = 24, TAB = 72;
const LOOP = 10600;

// ---------- sample day ----------
const AM = [
  { n: 'Squat', s: 4, reps: '6–8', aim: 6, lb: 245, last: 235, lr: '8 8 8 8', hist: [215, 225, 235, 245], side: [45, 45, 10] },
  { n: 'Romanian deadlift', s: 4, reps: '8–10', aim: 8, lb: 205, last: 195, lr: '10 10 10 10', hist: [175, 185, 195, 205], side: [45, 35] },
];
const PM = [
  { n: 'Belt squat', s: 3, reps: '10–12', aim: 12, lb: 140, last: 140, lr: '11 11 10', hist: [120, 130, 140, 140], side: [45, 25] },
  { n: 'Leg curl', s: 3, reps: '12–14', aim: 12, lb: 90, last: 85, lr: '14 14 14', hist: [75, 80, 85, 90] },
  { n: 'Standing calf raise', s: 3, reps: '12–15', aim: 14, lb: 50, last: 50, lr: '13 13 12', hist: [40, 45, 50, 50] },
];
const RUN = { mi: '3.0', last: '2.75' };
const STAGES = [
  { l: 'Check-in', st: 'done', time: '6:48' }, { l: 'Warm-up', st: 'done', time: '7:05' },
  { l: 'AM lift', st: 'now', time: 'now' }, { l: 'PM lift', st: 'later' }, { l: 'Run', st: 'later' },
];

const PLATE_COLOR = { 45: 'blue', 35: 'yellow', 25: 'green', 10: 'white', 5: 'charcoal', 2.5: 'silver' };
const face = (w, px) => `<img class="face" src="plates/face_${w}_${PLATE_COLOR[w]}.webp" width="${px}" height="${px}" alt="${w} pound plate">`;
const faces = (side, px) => `<span class="faces">${side.map(w => face(w, w === 10 ? px * 0.98 : px)).join('')}</span>`;
const gain = x => x.lb > x.last ? `+${x.lb - x.last}` : 'same';

// The runner sheet: ten frames a row, 113 by 150, 40 running and then one standing.
const runnerAt = (el, frame) => { const h = el.offsetHeight; return `${-(frame % 10) * h * 113 / 150}px ${-Math.floor(frame / 10) * h}px`; };

// ---------- themes ----------
const THEMES = [
  {
    id: 'fight', name: 'Fight card', group: 'punk',
    blurb: 'The session billed like a golden-era gym poster: lift names and loads in giant condensed type on bone stock.',
    ink: { card: [237, 227, 207], cardAccent: [255, 122, 51], sheet: [42, 28, 18], rowCard: [237, 227, 207], rowMuted: [168, 151, 124] },
    list() {
      const row = x => `<div class="f-row"><div><b>${x.n}</b><small>${x.s} sets of ${x.reps}</small></div><div class="f-load"><b>${x.lb}</b><small>${x.lb > x.last ? 'up from ' + x.last : 'chasing ' + x.aim + ' reps'}</small></div></div>`;
      return `<div class="f-sec"><b>Morning</b><span>week 3 of 6</span></div>${AM.map(row).join('')}
        <div class="f-sec"><b>Evening</b><span>${PM.length} lifts</span></div>${PM.map(row).join('')}
        <div class="f-run"><b>Easy run ${RUN.mi} mi</b><small>up from ${RUN.last} last week</small></div>`;
    },
  },
  {
    id: 'readout', name: 'Readout', group: 'punk',
    blurb: 'The 80s idea of the future: amber mono readouts, cut-corner panels, segmented bars for sets and block weeks.',
    ink: { film: [255, 204, 122], card: [255, 196, 102], cardAccent: [255, 120, 40], sheet: [255, 190, 90], rowCard: [255, 196, 102], rowMuted: [156, 118, 70] },
    list() {
      const seg = (n, on) => `<span class="seg">${Array.from({ length: n }, (_, i) => `<i class="${i < on ? 'on' : ''}"></i>`).join('')}</span>`;
      const panel = x => `<div class="cut"><div class="r-row"><div class="r-name"><b>${x.n}</b>${seg(x.s, 0)}<small>${x.s} × ${x.reps}, last ${x.lr}</small></div>
        <div class="r-load"><b>${x.lb}</b><small>${gain(x)}</small></div></div></div>`;
      return `<div class="r-block"><span>Block</span>${[1, 2, 3, 4, 5, 6].map(i => `<i class="${i < 3 ? 'done' : i === 3 ? 'on' : i === 6 ? 'dl' : ''}">${i === 6 ? 'D' : i}</i>`).join('')}</div>
        <h4>Morning</h4>${AM.map(panel).join('')}<h4>Evening</h4>${PM.map(panel).join('')}
        <div class="cut"><div class="r-row"><div class="r-name"><b>Easy run</b>${seg(12, 0)}<small>last week ${RUN.last} mi</small></div><div class="r-load"><b>${RUN.mi}</b><small>mi</small></div></div></div>`;
    },
  },
  {
    id: 'rack', name: 'Rack', group: 'punk',
    blurb: 'Every lift drawn as its loaded bar. The squat ramp gets heavier down the list, lettering stamped like a plate.',
    ink: { card: [239, 227, 204], cardAccent: [255, 122, 51], sheet: [225, 212, 188], rowCard: [239, 227, 204], rowMuted: [156, 140, 118] },
    list() {
      const bar = (label, sub, side, cls = '') => `<div class="k-row ${cls}"><div class="k-text"><b>${label}</b><small>${sub}</small></div><canvas class="bar" data-side="${side.join(',')}" width="220" height="96"></canvas></div>`;
      return `<h4>Squat, warming up to 245</h4>
        ${bar('45', '× 10', [])}${bar('135', '× 5', [45])}${bar('225', '× 3', [45, 45])}${bar('245', '× 6, four sets', [45, 45, 10], 'work')}
        <h4>Romanian deadlift</h4>${bar('205', 'up 10, 4 × 8–10', [45, 35], 'work')}
        <h4>Evening</h4>
        ${PM.map(x => `<div class="k-small"><div class="k-text"><b>${x.lb}</b></div><div><b>${x.n}</b><small>${x.s} × ${x.reps}, ${gain(x)}</small></div>${x.side ? faces(x.side, 34) : ''}</div>`).join('')}
        <div class="k-small"><div class="k-text"><b>${RUN.mi}</b></div><div><b>Easy run</b><small>miles, up from ${RUN.last}</small></div></div>`;
    },
  },
  {
    id: 'smoked', name: 'Smoked glass', group: 'punk',
    blurb: 'Hard-edged dark glass over the grainy film, so the movie keeps running behind your day. Numbers glow ember.',
    ink: { card: [246, 236, 220], cardAccent: [255, 122, 51], sheet: [240, 228, 210], rowCard: [246, 236, 220], rowMuted: [180, 160, 138] },
    list() {
      const row = x => `<div class="g-row"><div><b>${x.n}</b><small>${x.s} × ${x.reps}</small></div><small class="g-was">was ${x.last}</small><b class="g-num">${x.lb}</b></div>`;
      return `<div class="pane"><h4>Morning</h4>${AM.map(row).join('')}</div>
        <div class="pane"><h4>Evening</h4>${PM.map(row).join('')}</div>
        <div class="pane g-run"><i class="runner"></i><div><b>Easy run</b><small>up from ${RUN.last} mi</small></div><b class="g-num">${RUN.mi}</b></div>`;
    },
  },
  {
    id: 'climb', name: 'Climb', group: 'punk',
    blurb: 'Growth first. Each load is the top step of your last four sessions, and the block is a staircase you are three steps up.',
    ink: { card: [250, 240, 224], cardAccent: [255, 122, 51], sheet: [240, 228, 210], rowCard: [250, 240, 224], rowMuted: [172, 148, 122] },
    list() {
      const steps = h => { const lo = Math.min(...h) - (Math.max(...h) - Math.min(...h) || 10) * 0.6, hi = Math.max(...h);
        return `<span class="steps">${h.map((v, i) => `<i class="${i === h.length - 1 ? 'on' : ''}" style="height:${Math.round(12 + 40 * (v - lo) / (hi - lo))}px"><em>${v}</em></i>`).join('')}</span>`; };
      const row = x => `<div class="c-row"><div class="c-name"><b>${x.n}</b><small>${x.s} × ${x.reps}</small></div>${steps(x.hist)}<div class="c-gain">${gain(x)}</div></div>`;
      return `<div class="c-block">${[1, 2, 3, 4, 5, 6].map(i => `<i class="${i < 3 ? 'done' : i === 3 ? 'on' : ''}" style="height:${i === 6 ? 24 : 18 + i * 9}px"><em>${i === 6 ? 'deload' : i === 3 ? 'week 3' : i}</em></i>`).join('')}</div>
        <h4>Morning</h4>${AM.map(row).join('')}<h4>Evening</h4>${PM.map(row).join('')}
        <h4>Then run</h4><div class="c-row"><div class="c-name"><b>Easy run</b><small>miles</small></div>${steps([2, 2.5, 2.75, 3])}<div class="c-gain">+0.25</div></div>`;
    },
  },
  {
    id: 'movie', name: 'Home movie', group: 'earlier',
    blurb: 'Everything takes its colour from your film: cream and warm brown, sessions as instant prints with stills, soft shadows.',
    ink: { card: [74, 46, 30], cardAccent: [190, 82, 28], sheet: [92, 62, 44], rowCard: [74, 46, 30], rowMuted: [146, 120, 98] },
    list() {
      const line = x => `<div class="m-line"><span>${x.n}</span><em>${x.s} × ${x.aim}</em><b>${x.lb}</b></div>`;
      return `<div class="print" style="--tilt:-1.3deg"><img src="assets/still-am.jpg" alt=""><div class="cap">Morning, legs</div>${AM.map(line).join('')}</div>
        <div class="print" style="--tilt:1.1deg"><img src="assets/still-pm.jpg" alt=""><div class="cap">Evening, the smaller ones</div>${PM.map(line).join('')}</div>
        <div class="print" style="--tilt:-.7deg"><img src="assets/still-run.jpg" alt=""><div class="cap">Easy run, ${RUN.mi} miles</div><div class="m-line"><span>Last week</span><em></em><b>${RUN.last}</b></div></div>`;
    },
  },
  {
    id: 'annual', name: 'Training annual', group: 'earlier',
    blurb: 'A mid-century athletics programme: ink on cream paper, your serif set large, thin rules, a film still as a printed photo.',
    ink: { card: [42, 29, 20], cardAccent: [184, 70, 20], sheet: [70, 50, 36], rowCard: [42, 29, 20], rowMuted: [130, 110, 90] },
    list() {
      const table = xs => `<table><thead><tr><th>Lift</th><th>Sets</th><th>Last</th><th>Today</th></tr></thead><tbody>${xs.map(x => `<tr><td>${x.n}</td><td>${x.s} × ${x.reps}</td><td><i>${x.last}</i></td><td class="${x.lb > x.last ? 'up' : ''}">${x.lb}</td></tr>`).join('')}</tbody></table>`;
      return `<h4>The morning session</h4>${table(AM)}
        <figure class="plate-photo"><img src="assets/still-pm.jpg" alt=""><figcaption>Lacing up between sessions.</figcaption></figure>
        <h4>The evening session</h4>${table(PM)}
        <h4>On the road</h4><p class="a-run">An easy ${RUN.mi} miles, a quarter mile more than last week. Third week of six.</p>`;
    },
  },
  {
    id: 'frost', name: 'Frosted light', group: 'earlier',
    blurb: 'Colour washed out of your footage behind soft warm glass. Round shapes, no lines. Only the real things are crisp.',
    ink: { card: [58, 37, 25], cardAccent: [196, 80, 24], sheet: [70, 46, 32], rowCard: [58, 37, 25], rowMuted: [134, 108, 90] },
    list() {
      const row = x => `<div class="glass"><div><b>${x.n}</b><small>${x.s} × ${x.reps}</small>${x.side ? faces(x.side, 24) : ''}</div><b class="w">${x.lb}<small>${gain(x)}</small></b></div>`;
      return `<h4>Morning</h4>${AM.map(row).join('')}<h4>Evening</h4>${PM.map(row).join('')}
        <div class="glass o-run"><i class="runner"></i><div><b>Easy run</b><small>up from ${RUN.last}</small></div><b class="w">${RUN.mi}<small>mi</small></b></div>`;
    },
  },
  {
    id: 'kit', name: 'Real kit', group: 'earlier',
    blurb: 'Your rendered equipment sets the style: matte surfaces, lettering stamped like a bumper plate, plate colours as the only colour.',
    ink: { card: [236, 228, 214], cardAccent: [232, 190, 60], sheet: [46, 38, 32], rowCard: [236, 228, 214], rowMuted: [156, 144, 130] },
    // The Plan's own day cards, under the same skin, so the drawer and the rest of the app are one set of parts.
    list() {
      const row = x => `<div class="q-xrow"><span><b>${x.n}</b><small>${x.s} × ${x.reps} @ ${x.lb} lb</small></span>${x.side ? faces(x.side, 28) : ''}</div>`;
      const run = `<div class="q-runrow">${svg('<circle cx="13.5" cy="4" r="1.5"/><path d="m7 21 3-5-1-4 3-3 3 3h3M10 9 7 10l-1 3M13 14l2 2v5"/>')}<span><b>Easy run</b><small>${RUN.mi} mi · up from ${RUN.last}</small></span></div>`;
      const card = (half, sub, list, extra = '', cls = '') => `<div class="q-day${cls}"><p class="eb">Wednesday · today</p><h5>Legs A ${half}</h5><p class="sub">${sub}</p>
        <p class="det">${list.length} exercises · ${list.reduce((a, x) => a + x.s, 0)} sets</p>${list.map(row).join('')}${extra}</div>`;
      return `<div class="gp k-kit kit-list">${card('AM', 'Squat day', AM, '', ' lead')}${card('PM', 'Belt Squat day', PM, run)}</div>`;
    },
  },
];

// ---------- icons ----------
const svg = d => `<svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
const ICON = {
  history: svg('<path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5M12 7v5l4 2"/>'),
  gear: svg('<circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M19.1 4.9 17 7M7 17l-2.1 2.1"/>'),
  sun: svg('<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.4 1.4M17.6 17.6 19 19M19 5l-1.4 1.4M6.4 17.6 5 19"/>'),
  cal: svg('<rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18M8 14h8M8 18h5"/>'),
  pulse: svg('<path d="M22 12h-4l-3 9L9 3l-3 9H2"/>'),
  up: svg('<path d="m22 7-8.5 8.5-5-5L2 17"/><path d="M16 7h6v6"/>'),
  chat: svg('<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/><path d="M8 8h8M8 12h5"/>'),
};

// ---------- phone ----------
const clamp = (x, a, b) => Math.min(b, Math.max(a, x));
const lerp = (a, b, t) => a + (b - a) * t;
const smooth = x => { const c = clamp(x, 0, 1); return c * c * (3 - 2 * c); };
const mix = (a, b, t) => `rgb(${a.map((v, i) => Math.round(lerp(v, b[i], t))).join(',')})`;
const WHITE = [255, 255, 255], EMBER_FILM = [251, 146, 60];

function phone(theme, live) {
  const el = document.createElement('div');
  el.className = `phone t-${theme.id} g-${theme.group}`;
  el.innerHTML = `
    <div class="film">${live ? '<video src="film.mp4" poster="assets/poster.jpg" muted loop autoplay playsinline></video>' : '<img src="assets/poster.jpg" alt="">'}</div>
    <div class="ov warm"></div><div class="ov extra"></div><div class="ov grain"></div>
    <div class="L head"><div class="eyebrow">Wednesday, Legs A, week 3 of 6</div><div class="today">Today</div></div>
    <div class="L icons"><span>${ICON.history}</span><span>${ICON.gear}</span></div>
    <div class="L sheet"></div>
    <div class="L peek"><div class="tile"><small>PM lift</small><b>Belt squat 140</b><span>then curls and calves</span></div><div class="tile"><small>Run</small><b>Easy ${RUN.mi} mi</b><span>up from ${RUN.last}</span></div></div>
    <div class="L list"><div class="list-in">${theme.list()}</div></div>
    <div class="L handle"><i></i></div>
    <div class="card day"></div><div class="card now"></div>
    <div class="L daylabel">The day</div>
    <div class="L action"><p>Short sleep: 30 s more rest on squats.</p><div class="btns"><span class="btn">Start workout</span><span class="btn2">Skip today</span></div></div>
    <div class="L tlv">${STAGES.map(s => `<div class="v ${s.st}"><i></i><b>${s.l}</b><small>${s.time || ''}</small></div>`).join('')}</div>
    <div class="L tlr"><u></u><u class="prog"></u>${STAGES.map(s => `<i class="${s.st}"></i><b>${s.l}</b><small>${s.time || ''}</small>`).join('')}</div>
    <div class="L hero kicker">Now</div>
    <div class="L hero title">Legs A, morning</div>
    <div class="L hero meta">Squat, then Romanian deadlift</div>
    <div class="L hero number">245</div>
    <div class="L hero unit">lb × 6</div>
    <div class="L hero plates">${faces([45, 45, 10], 34)}</div>
    <div class="L hero caption">45 + 45 + 10 a side</div>
    <div class="status"><span>7:12</span><span class="bat"></span></div>
    <div class="tabbar"><span class="pill">${ICON.sun}<b>Today</b></span><span>${ICON.cal}</span><span>${ICON.pulse}</span><span>${ICON.up}</span><span>${ICON.chat}</span></div>
    <div class="navshade"></div><div class="navpill"></div>`;

  const q = s => el.querySelector(s);
  const P = {
    el, theme,
    film: q('.film'), video: q('video'), extra: q('.extra'), head: q('.head'), icons: q('.icons'), sheet: q('.sheet'), peek: q('.peek'),
    list: q('.list'), listIn: q('.list-in'), handle: q('.handle'), day: q('.card.day'), now: q('.card.now'), label: q('.daylabel'), action: q('.action'),
    tlv: q('.tlv'), tlr: q('.tlr'), kicker: q('.kicker'), title: q('.title'), meta: q('.meta'), number: q('.number'), unit: q('.unit'),
    plates: q('.plates'), caption: q('.caption'),
    g: null, t: null, scroll: 0,
  };
  P.dots = [...P.tlr.querySelectorAll('i')];
  P.names = [...P.tlr.querySelectorAll('b')];
  P.times = [...P.tlr.querySelectorAll('small')];
  P.lines = [...P.tlr.querySelectorAll('u')];
  return P;
}

const CLOSED = { title: 1, number: 1, plates: 1 }, AT_HALF = { title: .867, number: .667, plates: .86 }, DOCKED = { title: .8, number: .583, plates: .8 };

function measure(P) {
  const hh = e => e.offsetHeight, ww = e => e.offsetWidth;
  const m = {
    head: hh(P.head), peek: hh(P.peek), vert: hh(P.tlv), row: 42, kicker: hh(P.kicker), title: hh(P.title), meta: hh(P.meta),
    number: hh(P.number), numberW: ww(P.number), plates: hh(P.plates), platesW: ww(P.plates), caption: hh(P.caption), captionW: ww(P.caption),
    action: hh(P.action),
  };
  const heroH = s => m.kicker + 3 + m.title * s.title + 2 + m.meta + 4 + Math.max(m.number * s.number, m.plates * s.plates + 4 + m.caption);
  const tabBar = TAB + NAV, rowTopHalf = m.head + 6, vertTop = m.head + 20, full = STATUS + 72;
  let mode = 0, closed = 0, atClosed = CLOSED, topClosed = 0;
  for (; ;) {
    const peekH = Math.min(m.peek, mode === 0 ? 110 : 76);
    closed = H - tabBar - 22 - peekH;
    atClosed = mode === 2 ? AT_HALF : CLOSED;
    const heroTop = closed - 28 - m.action - heroH(atClosed);
    const above = mode === 0 ? vertTop + m.vert : rowTopHalf + m.row;
    if (heroTop >= above + 8 || mode === 2) { topClosed = heroTop; break; }
    mode++;
  }
  const topHalf = rowTopHalf + m.row + 12, heroHalfH = heroH(AT_HALF), heroFullH = heroH(DOCKED);
  let half = Math.max(.38 * H, topHalf + heroHalfH + 14);
  const lo = full + 96, hi = closed - 96;
  half = lo <= hi ? clamp(half, lo, hi) : (full + closed) / 2;
  const nowTopHalf = topHalf - 10, nowHHalf = heroHalfH + 18, nowHFull = heroFullH + 36;
  const gapHalf = Math.max(12, half + 22 - (nowTopHalf + nowHHalf));
  const actionBottomFull = full + 132 + nowHFull + 12 + m.action;
  const listH = Math.max(120, H - (actionBottomFull + 14));
  P.list.style.height = `${listH}px`;
  P.sheet.style.height = `${H - full + 90}px`;
  // The list scrolls until its last row clears the tab bar.
  const listMax = Math.max(0, P.listIn.offsetHeight + TAB + NAV + 12 - listH);
  P.g = { m, rowOnly: mode !== 0, atClosed, topClosed, topHalf, rowTopHalf, vertTop, full, half, closed, nowTopHalf, nowHHalf, nowHFull, gapHalf, listMax };
}

const xAt = (i, n, w, dock) => { const t = i / (n - 1); return lerp(36 + (w - 73) * t, 61 + (w - 122) * t, dock); };

function render(P, t, scroll) {
  const g = P.g, m = g.m;
  P.t = t; P.scroll = scroll = clamp(scroll, 0, g.listMax);
  const q1 = clamp((g.closed - t) / Math.max(1, g.closed - g.half), 0, 1);
  const q2 = clamp((g.half - t) / Math.max(1, g.half - g.full), 0, 1);
  const a = smooth(q2 / .9);
  const at = (e, x, y, s) => { e.style.transform = `translate(${x}px,${y}px)` + (s !== undefined ? ` scale(${s})` : ''); };
  const c = P.theme.ink;

  P.film.style.transform = `translateY(${-.08 * (g.closed - t)}px)`;
  P.extra.style.opacity = .26 * q1 + .2 * q2;
  at(P.sheet, 0, t);
  at(P.handle, 0, t);
  at(P.peek, 16, t + 22 + 34 * q1);
  P.peek.style.opacity = 1 - smooth(q1 / .3);

  const sc = key => lerp(lerp(g.atClosed[key], AT_HALF[key], q1), DOCKED[key], a);
  const nowTop = lerp(g.nowTopHalf, t + 132, a), nowH = lerp(g.nowHHalf, g.nowHFull, a);
  const actionTop = q2 > 0 ? nowTop + nowH + lerp(g.gapHalf, 12, a) : t + lerp(-(14 + m.action), 22, q1);
  at(P.action, 16, actionTop);
  P.action.style.setProperty('--ink', mix(WHITE, c.sheet, q1));

  const shownList = smooth((q1 - .35) / .4);
  at(P.list, 16, actionTop + m.action + 14);
  P.list.style.opacity = shownList;
  P.list.style.visibility = shownList <= .02 ? 'hidden' : 'visible';
  P.listIn.style.transform = `translateY(${-scroll}px)`;
  P.list.classList.toggle('scrolled', scroll > 2);

  const shownCards = smooth((q2 - .02) / .3);
  const x = lerp(12, 16, a);
  const box = (e, top, height) => { e.style.transform = `translate(${x}px,${top}px)`; e.style.width = `${W - 2 * x}px`; e.style.height = `${height}px`; e.style.opacity = shownCards; };
  box(P.day, lerp(g.rowTopHalf - 10, t + 16, a), lerp(m.row + 24, 104, a));
  box(P.now, nowTop, nowH);
  at(P.label, 30, lerp(g.rowTopHalf - 10, t + 16, a) + 12);
  P.label.style.opacity = smooth((q2 - .55) / .35);

  at(P.tlv, 20, g.vertTop - 24 * q1);
  P.tlv.style.opacity = g.rowOnly ? 0 : 1 - smooth(q1 / .45);
  at(P.tlr, 0, lerp(g.rowTopHalf + (g.rowOnly ? 0 : (1 - q1) * 14), t + 54, a));
  P.tlr.style.opacity = g.rowOnly ? 1 : smooth((q1 - .5) / .5);
  const ink = smooth((q2 - .02) / .4);
  const n = STAGES.length;
  P.dots.forEach((d, i) => {
    const cx = xAt(i, n, W, a);
    d.style.left = `${cx}px`;
    P.names[i].style.left = `${cx}px`; P.times[i].style.left = `${cx}px`;
    P.names[i].style.color = mix(WHITE, c.rowCard, ink);
    P.times[i].style.color = mix([201, 196, 189], c.rowMuted, ink);
  });
  const now = STAGES.findIndex(s => s.st === 'now');
  [n - 1, now].forEach((end, k) => { P.lines[k].style.left = `${xAt(0, n, W, a)}px`; P.lines[k].style.width = `${xAt(end, n, W, a) - xAt(0, n, W, a)}px`; });

  // The hero: white on the film, the theme's card ink once it is in the now card.
  const onCard = shownCards;
  const left = lerp(20, 30, a), right = W - left;
  const st = sc('title'), sn = sc('number'), sp = sc('plates');
  const top = lerp(lerp(g.topClosed, g.topHalf, q1), t + 146, a);
  const yTitle = top + m.kicker + 3, yNum = yTitle + m.title * st + 2 + m.meta + 4;
  const platesY = yNum + Math.max(0, (m.number * sn - (m.plates * sp + 4 + m.caption)) / 2);
  at(P.kicker, left, top);
  at(P.title, left, yTitle, st);
  at(P.meta, left, yTitle + m.title * st + 2);
  at(P.number, left, yNum, sn);
  at(P.unit, left + m.numberW * sn + 8, yNum + .6875 * m.number * sn);
  at(P.plates, right - m.platesW * sp, platesY, sp);
  at(P.caption, right - m.captionW, platesY + m.plates * sp + 4);
  const main = mix(c.film || WHITE, c.card, onCard);
  [P.title, P.number].forEach(e => { e.style.color = main; });
  [P.meta, P.unit, P.caption].forEach(e => { e.style.color = main; });
  P.kicker.style.color = mix(EMBER_FILM, c.cardAccent, onCard);
  P.el.style.setProperty('--docked', onCard);
}

// ---------- loaded bar (PlateLayout.kt) ----------
const SPR = {
  bar_collar: [141, 77, 133, 40], knurl_tile: [38, 34, .05, 14.14], sleeve_tile: [39, 55, .47, 24.43], sleeve_end: [257, 70, -.06, 24.42],
  p45: [313, 432, 129, 212], p35: [302, 431, 129, 212], p25: [290, 429, 129, 212], p10: [276, 426, 129, 212], p5: [148, 219, 67, 108], 'p2.5': [108, 160, 48, 79],
};
const THICK = { 45: 2.9, 35: 2.3, 25: 1.67, 10: .94, 5: .75, 2.5: .6 };
const AXIS_X = 18.912, AXIS_Y = 3.072, TILE = 2, END_IN = 7;
const images = {};
function img(name) {
  return images[name] || (images[name] = new Promise(res => { const i = new Image(); i.onload = () => res(i); i.onerror = () => res(null); i.src = `plates/${name}.webp`; }));
}
async function drawBar(canvas, anchors) {
  const side = canvas.dataset.side ? canvas.dataset.side.split(',').map(Number) : [];
  const w = +(canvas.dataset.w ||= canvas.getAttribute('width')), h = +(canvas.dataset.h ||= canvas.getAttribute('height'));
  const names = ['bar_collar', 'knurl_tile', 'sleeve_tile', 'sleeve_end', ...side.map(p => `plate_${p}_${PLATE_COLOR[p]}`)];
  const got = Object.fromEntries(await Promise.all(names.map(async k => [k, await img(k)])));
  // A newer load may have been asked for while the pictures arrived; that call draws.
  if ((canvas.dataset.side || '') !== side.join(',')) return;
  canvas.style.width = `${w}px`; canvas.style.height = `${h}px`; canvas.width = w * 2; canvas.height = h * 2;
  const ctx = canvas.getContext('2d');
  ctx.scale(2, 2);
  // One scale for every bar, so a heavier load reads as a longer stack and not as a smaller drawing.
  const s = .19;
  const starts = []; let u = 0;
  side.forEach(p => { starts.push(u); u += THICK[p]; });
  const uEnd = u + (side.length ? 4.2 : 6);
  const p0x = 118, p0y = 212 * s + 3;
  const at = uu => [p0x + uu * AXIS_X * s, p0y + uu * AXIS_Y * s];
  const draw = (name, uu) => {
    const i = got[name]; if (!i) return;
    const key = name.startsWith('plate_') ? 'p' + name.split('_')[1] : name;
    const [, , ox, oy] = anchors[key];
    const [x, y] = at(uu);
    ctx.drawImage(i, x - ox * s, y - oy * s, i.naturalWidth * s, i.naturalHeight * s);
  };
  for (let uu = -TILE; at(uu)[0] > -20; uu -= TILE) draw('knurl_tile', uu);
  draw('bar_collar', 0);
  for (let uu = 0; uu < u + .1; uu += TILE) draw('sleeve_tile', uu);
  side.forEach((p, i) => draw(`plate_${p}_${PLATE_COLOR[p]}`, starts[i]));
  if (side.length) {
    const [x, y] = at(u), ry = .985 * 24 * s, rx = ry * Math.cos(52 * Math.PI / 180);
    ctx.save();
    const clip = new Path2D();
    clip.ellipse(x, y, rx, ry, 0, 0, Math.PI * 2);
    clip.rect(x, 0, w, h);
    ctx.clip(clip);
    draw('sleeve_end', uEnd - END_IN);
    ctx.restore();
  } else draw('sleeve_end', uEnd - END_IN);
}

// ---------- motion ----------
const W0 = Math.sqrt(187), Z = .9, WD = W0 * Math.sqrt(1 - Z * Z);
function spring(from, to, v, s) {
  const A = from - to, B = (v + Z * W0 * A) / WD;
  return to + Math.exp(-Z * W0 * s) * (A * Math.cos(WD * s) + B * Math.sin(WD * s));
}
const ease = x => x < .5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2;
const SCRIPT = [[0, 'closed'], [1300, 'half'], [3600, 'full'], [9100, 'closed']];
function scripted(P, T) {
  let i = SCRIPT.length - 1;
  while (i > 0 && SCRIPT[i][0] > T) i--;
  const to = P.g[SCRIPT[i][1]], from = i ? P.g[SCRIPT[i - 1][1]] : to;
  const t = i ? spring(from, to, 0, (T - SCRIPT[i][0]) / 1000) : to;
  const max = P.g.listMax;
  const scroll = T < 5200 ? 0 : T < 7800 ? max * ease((T - 5200) / 2600) : T < 8600 ? max : T < 9100 ? max * (1 - ease((T - 8600) / 500)) : 0;
  return [t, scroll];
}

// ---------- player ----------
const $ = id => document.getElementById(id);
const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
let current = null, T = 0, playing = !reduced, manual = false, last = null, fling = null;

function saveState() { try { localStorage.setItem('qala-theme', current.theme.id); } catch (e) { /* private browsing */ } }

function fit() {
  const stage = $('stage'), box = $('fit');
  const s = Math.min(stage.clientWidth / W, Math.max(520, innerHeight - 40) / H, 1);
  box.style.width = `${W * s}px`; box.style.height = `${H * s}px`;
  if (current) { current.el.style.transform = `scale(${s})`; current.scale = s; }
}

function show(id) {
  const theme = THEMES.find(x => x.id === id) || THEMES[0];
  $('fit').innerHTML = '';
  current = phone(theme, true);
  $('fit').appendChild(current.el);
  $('blurb').textContent = theme.blurb;
  document.querySelectorAll('.chips button').forEach(b => b.setAttribute('aria-pressed', b.dataset.id === theme.id));
  fit();
  measure(current);
  current.el.querySelectorAll('canvas.bar').forEach(c => drawBar(c, SPR));
  T = reduced ? 4900 : 0; manual = false; fling = null;
  if (reduced) playing = false;
  render(current, ...scripted(current, T));
  drag(current);
  if (current.video) current.video.play().catch(() => {});
  setPlay(playing);
  saveState();
}

function setPlay(on) { playing = on; $('play').textContent = on ? 'Pause' : 'Play'; }

function tick(now) {
  const dt = last === null ? 0 : Math.min(64, now - last);
  last = now;
  if (current && current.g) {
    if (fling) {
      fling.s += dt / 1000;
      render(current, spring(fling.from, fling.to, fling.v, fling.s), current.scroll);
      if (fling.s > 1.2) fling = null;
    } else if (playing && !manual) {
      T = (T + dt) % LOOP;
      $('scrub').value = T;
      render(current, ...scripted(current, T));
    }
  }
  // Only the runners that move: the player's and the Run frame's, not the nine stills.
  const frame = Math.floor(now / 1000 * 60) % 40;
  document.querySelectorAll('#fit .runner, #f-run .runner').forEach(r => r.style.backgroundPosition = runnerAt(r, frame));
  requestAnimationFrame(tick);
}

// A finger on the drawer, as DrawerState has it: a rubber band past the ends, and a release that goes to the stop its speed is carrying it to.
function drag(P) {
  let y = null, raw = 0, samples = [], moved = 0;
  const band = x => {
    const { full, closed } = P.g;
    if (x < full) return full - 90 * (1 - 1 / ((full - x) * .55 / 90 + 1));
    if (x > closed) return closed + 90 * (1 - 1 / ((x - closed) * .55 / 90 + 1));
    return x;
  };
  const settle = (to, v) => { fling = { from: P.t, to: P.g[to], v, s: 0 }; };
  P.el.addEventListener('pointerdown', e => {
    if (e.pointerType !== 'mouse' && !e.target.closest('.sheet, .peek, .handle, .list, .card, .action, .daylabel, .tlr')) return;
    y = e.clientY; raw = P.t; moved = 0; fling = null; samples = [[e.timeStamp, P.t]];
    manual = true; setPlay(false);
    P.el.setPointerCapture(e.pointerId);
  });
  P.el.addEventListener('pointermove', e => {
    if (y === null) return;
    const dy = (e.clientY - y) / P.scale; y = e.clientY; moved += Math.abs(dy);
    if (P.t <= P.g.full + .5 && (dy < 0 || P.scroll > 0)) { render(P, P.t, P.scroll - dy); raw = P.t; samples = [[e.timeStamp, P.t]]; return; }
    raw += dy;
    render(P, band(raw), P.scroll);
    samples.push([e.timeStamp, P.t]);
    while (samples.length > 2 && e.timeStamp - samples[0][0] > 100) samples.shift();
  });
  const up = e => {
    if (y === null) return;
    y = null;
    const stops = ['closed', 'half', 'full'];
    const nearest = x => stops.reduce((a, b) => Math.abs(P.g[b] - x) < Math.abs(P.g[a] - x) ? b : a);
    const handle = e.target && e.clientY !== undefined && moved < 4 && Math.abs((e.clientY - P.el.getBoundingClientRect().top) / P.scale - P.t - 16) < 30;
    if (handle) { const i = stops.indexOf(nearest(P.t)); settle(stops[(i + 1) % 3], 0); return; }
    const [t0, x0] = samples[0];
    const v = e.timeStamp > t0 ? (P.t - x0) / (e.timeStamp - t0) * 1000 : 0;
    settle(nearest(P.t + v * .17), v);
  };
  P.el.addEventListener('pointerup', up);
  P.el.addEventListener('pointercancel', up);
}

// ---------- the Workout and Run frames ----------
function frames() {
  const chrome = body => `<div class="ov grain"></div><div class="status"><span>7:12</span><span class="bat"></span></div>${body}<div class="navpill"></div>`;
  $('f-workout').innerHTML = chrome(`<div class="w-head"><span>AM lift, 1 of 2</span><b>Squat</b></div>
    <div class="w-bar"><canvas class="bar" data-side="45,45,10" width="240" height="96"></canvas></div>
    <div class="w-now"><div class="w-big"><b>245</b><span>lb<br>× 6</span></div><p>Last time 235 × 8. Today goes up 10.</p><span class="w-done">Done</span></div>
    <div class="w-sets">${[1, 2, 3, 4].map(i => `<div class="${i === 1 ? 'open' : ''}"><i></i><span>Set ${i}</span><b>245 × 6</b></div>`).join('')}</div>
    <div class="w-rest"><span>Rest after this set</span><b>3:30</b></div>`);
  $('f-run').innerHTML = chrome(`<div class="w-head"><span>Easy run, conversational</span><b>Run</b></div>
    <div class="n-dist"><b>1.84</b><span>of ${RUN.mi} mi</span></div>
    <div class="n-seg">${Array.from({ length: 24 }, (_, i) => `<i class="${i < 15 ? 'on' : i === 22 ? 'was' : ''}"></i>`).join('')}</div>
    <p class="n-note">The notch is last week's ${RUN.last} mi.</p>
    <div class="n-road"><i class="runner"></i></div>
    <div class="n-cells"><div><span>Pace</span><b>10'12"</b></div><div><span>Time</span><b>18:46</b></div></div>
    <span class="w-done">Pause</span>`);
  $('f-workout').querySelectorAll('canvas.bar').forEach(c => drawBar(c, SPR));
}

// ---------- start ----------
async function start() {
  try { await document.fonts.ready; await Promise.all(['900 40px "Big Shoulders Display"', 'italic 900 40px "Sofia Sans Extra Condensed"', '700 20px "Chakra Petch"', '700 20px QalaTest', '500 20px DMMono', '700 20px Faustina', '600 20px Recursive'].map(f => document.fonts.load(f))); } catch (e) { /* fall back to system faces */ }
  THEMES.forEach(th => {
    const b = document.createElement('button');
    b.type = 'button'; b.textContent = th.name; b.dataset.id = th.id;
    b.addEventListener('click', () => { setPlay(!reduced); show(th.id); });
    $(`chips-${th.group}`).appendChild(b);
  });
  let saved = null;
  try { saved = localStorage.getItem('qala-theme'); } catch (e) { /* private browsing */ }
  show(location.hash.slice(1) || saved || 'fight');

  THEMES.forEach(th => {
    const fig = document.createElement('figure');
    fig.innerHTML = `<button type="button" class="thumb" aria-label="Play ${th.name}"></button><figcaption>${th.name}</figcaption>`;
    $('grid').appendChild(fig);
    const P = phone(th, false);
    fig.firstChild.appendChild(P.el);
    measure(P);
    P.el.querySelectorAll('canvas.bar').forEach(c => drawBar(c, SPR));
    render(P, P.g.full, 0);
    const size = () => { P.el.style.transform = `scale(${fig.firstChild.clientWidth / W})`; };
    size(); addEventListener('resize', size);
    fig.firstChild.addEventListener('click', () => { setPlay(!reduced); show(th.id); $('stage').scrollIntoView({ behavior: 'smooth', block: 'center' }); });
  });
  frames();
  const frameSize = () => document.querySelectorAll('.framefit').forEach(f => { f.firstElementChild.style.transform = `scale(${f.clientWidth / W})`; });
  frameSize();

  $('play').addEventListener('click', () => { manual = false; fling = null; setPlay(!playing); if (current.video) current.video.play().catch(() => {}); });
  $('scrub').addEventListener('input', e => { setPlay(false); manual = false; fling = null; T = +e.target.value; render(current, ...scripted(current, T)); });
  document.querySelectorAll('.stops button').forEach(b => b.addEventListener('click', () => { setPlay(false); manual = false; fling = null; T = +b.dataset.at; $('scrub').value = T; render(current, ...scripted(current, T)); }));
  addEventListener('resize', () => { fit(); frameSize(); });
  addEventListener('hashchange', () => { if (THEMES.some(t => '#' + t.id === location.hash)) show(location.hash.slice(1)); });
  requestAnimationFrame(tick);
}
start();
