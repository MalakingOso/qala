// Gym-punk Run: start, live map, treadmill, finish, saved runs. Follows StartRun, LiveMapRun, LiveRun,
// RunSummary and RunDetail. The town is drawn, not real. Ghost runner and the bests are new ideas (.x-new).
(() => {
const G = window.GP, { IC, sq, statusBar, esc, clock } = G;
const i24 = d => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;
const I = {
  pause: i24('<path d="M8 4v16M16 4v16"/>'), play: IC.play,
  vol: i24('<path d="M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"/>'),
  mute: i24('<path d="M11 5 6 9H2v6h4l5 4zM22 9l-6 6M16 9l6 6"/>'),
  locate: i24('<circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="2.5"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3"/>'),
  flag: i24('<path d="M4 22V4a1 1 0 0 1 .5-.9C6 2 7.5 2 9 2.6s3 1.4 4.5 1.4S16 3.4 19 3v12c-3 .4-4 1-5.5 1s-3-.8-4.5-1.400-3-.6-5 .400"/>'),
  shoe: IC.run, walk: i24('<circle cx="13" cy="4" r="1.500"/><path d="m9 21 3-6 3 3v3M12 15l-1-5 3-1 2 3 3 1M11 10l-3 2v3"/>'),
  skip: i24('<path d="m5 4 10 8-10 8zM19 5v14"/>'), signal: i24('<path d="M2 20h.01M7 20v-4M12 20v-8M17 20V8M22 4v16"/>'),
};

// ---------- the numbers ----------
const MILE = 1609.344, SPEED = 2.75, GHOST = 2.70;
const mi = m => (m / MILE).toFixed(2);
const pace = secPerMile => secPerMile > 0 && isFinite(secPerMile) ? clock(Math.round(secPerMile)) : '—';
const STEPS = [['Warm-up', 300, 'walk'], ['Run', 180, 'run'], ['Walk', 90, 'walk'], ['Run', 180, 'run'], ['Walk', 90, 'walk'], ['Run', 180, 'run'], ['Walk', 90, 'walk'], ['Cool-down', 300, 'walk']];
const SPLITS = [581, 571], LAST_SPLITS = [592, 590, 600];
const RUNS = () => [
  { title: 'Easy run', day: 'Tue, Jan 5', m: 4828, sec: 1790, effort: 4, week: true },
  { title: 'Walk-run', day: 'Mon, Jan 4', m: 4828, sec: 1900, effort: 3, week: true },
  { title: 'Easy run', day: 'Thu, Dec 31', m: 4830, sec: 1812, effort: 5 },
];
const fresh = () => ({ view: 'start', indoor: false, free: false, cues: true, denied: false, blocked: false, plan: 'easy', paused: false, muted: false, following: true, pan: [0, 0], note: null,
  base: 0, since: null, step: 0, stepAt: 0, ghost: true, done: null, effort: null, outcome: 'passed', table: false, treadmill: '', runs: RUNS(), detail: 0, autopause: true, stopped: false, toast: null });
let R = fresh();

const elapsed = () => R.base + (R.since ? (Date.now() - R.since) / 1000 : 0);
const dist = () => elapsed() * SPEED;
const hr = () => Math.round(146 + 5 * Math.sin(elapsed() / 23));
const paceNow = () => MILE / (SPEED * (1 + .04 * Math.sin(elapsed() / 9)));
const stepLeft = () => Math.max(0, Math.ceil(STEPS[R.step][1] - (elapsed() - R.stepAt)));
const guided = () => R.plan === 'intervals';
const title = () => R.free ? 'Run' : guided() ? 'Walk-run · 24 min' : 'Easy run · 3.0 mi';

function begin(at = 0, step = 0) {
  Object.assign(R, { view: 'live', paused: false, stopped: false, following: true, pan: [0, 0], base: at, since: Date.now(), step, stepAt: at - (step ? 40 : 0), done: null, effort: null, table: false, treadmill: '' });
}
function freeze() { R.base = elapsed(); R.since = null; }
function advance() { if (R.step < STEPS.length - 1) { R.step++; R.stepAt = elapsed(); } else R.plan = 'done'; }
function finish(pain) {
  freeze();
  const sec = Math.max(1, Math.round(R.base)), m = R.indoor ? 0 : sec * SPEED;
  R.done = { sec, m, indoor: R.indoor, title: title(), planned: !R.free, pain };
  R.outcome = pain ? 'repeat' : 'passed'; R.view = 'summary';
}

// ---------- the town ----------
const LOOP = [[480, 1280], [480, 800], [960, 800], [960, 320], [320, 320], [320, 1280], [480, 1280]];
const LEN = LOOP.slice(1).reduce((a, p, i) => a + Math.abs(p[0] - LOOP[i][0]) + Math.abs(p[1] - LOOP[i][1]), 0);
const STREETS = ['Fifth Ave', 'Liberty St', 'State St', 'Huron St', 'Main St', 'William St'];
const UNIT = 1.5; // metres to a map unit
function at(u) {
  let d = ((u % LEN) + LEN) % LEN;
  for (let i = 1; i < LOOP.length; i++) {
    const [ax, ay] = LOOP[i - 1], [bx, by] = LOOP[i], l = Math.abs(bx - ax) + Math.abs(by - ay);
    if (d <= l) return { x: ax + (bx - ax) * d / l, y: ay + (by - ay) * d / l, seg: i - 1 };
    d -= l;
  }
  return { x: LOOP[0][0], y: LOOP[0][1], seg: 0 };
}
// Turns ease in: the heading is taken between a point behind and a point ahead.
function heading(u) { const a = at(u - 34), b = at(u + 34); return Math.atan2(b.x - a.x, -(b.y - a.y)) * 180 / Math.PI; }
const linePts = pts => pts.map(p => p.join(',')).join(' ');
function routeTo(u) {
  const out = []; let d = 0;
  for (let i = 0; i < LOOP.length; i++) {
    if (i) d += Math.abs(LOOP[i][0] - LOOP[i - 1][0]) + Math.abs(LOOP[i][1] - LOOP[i - 1][1]);
    if (d < u) out.push(LOOP[i]);
  }
  const e = at(Math.min(u, LEN - .1)); out.push([e.x, e.y]);
  return linePts(out);
}
const TOWN = (() => {
  const vx = [160, 320, 480, 640, 800, 960, 1120, 1280], hy = [160, 320, 480, 640, 800, 960, 1120, 1280, 1440];
  let s = '<rect class="m-land" x="-600" y="-600" width="2800" height="2800"/>';
  s += '<rect class="m-park" x="500" y="820" width="280" height="280"/><rect class="m-park" x="60" y="80" width="200" height="220"/><rect class="m-park" x="1140" y="660" width="120" height="280"/>';
  for (let x = 0; x < 9; x++) for (let y = 0; y < 10; y++) {
    const bx = x * 160 + 20, by = y * 160 + 20;
    if ((x * 7 + y * 3) % 4 === 1 || (bx > 480 && bx < 780 && by > 800 && by < 1100)) continue;
    s += `<rect class="m-block" x="${bx}" y="${by}" width="${(x + y) % 3 ? 62 : 118}" height="${(x * y) % 2 ? 118 : 56}"/>`;
  }
  s += '<path class="m-water" d="M-600 150 C 200 60, 420 260, 760 170 S 1300 40, 2200 130"/>';
  const lines = cls => vx.map(x => `<line class="${cls}${x === 320 ? ' major' : ''}" x1="${x}" y1="-600" x2="${x}" y2="2200"/>`).join('') + hy.map(y => `<line class="${cls}${y === 800 ? ' major' : ''}" x1="-600" y1="${y}" x2="2200" y2="${y}"/>`).join('');
  s += lines('m-casing') + lines('m-road');
  s += [['Liberty St', 720, 794, 0], ['Fifth Ave', 486, 1040, -90], ['State St', 966, 560, -90], ['Huron St', 640, 314, 0], ['Main St', 326, 640, -90], ['William St', 400, 1274, 0], ['Washington St', 640, 634, 0], ['Division St', 806, 1040, -90]]
    .map(([t, x, y, a]) => `<text class="m-label" x="${x}" y="${y}" transform="rotate(${a} ${x} ${y})" text-anchor="middle">${t}</text>`).join('');
  return s;
})();
function mapSvg() {
  return `<div class="q-map" data-drag="map" aria-label="Map, following your run"><div class="q-pan"><div class="q-tilt"><svg width="900" height="1700" viewBox="0 0 900 1700"><g class="cam">${TOWN}
    <polyline class="m-case" points=""/><polyline class="m-route" points=""/><circle class="m-start" cx="480" cy="1280" r="10"/>
    <g class="m-ghost x-new"><circle r="15"/><path d="M-6 6 L0 -8 L6 6 Z"/></g></g></svg></div></div></div>`;
}
// A still of the whole route, for Summary and a saved run.
function routeMap(m) {
  const u = Math.min(LEN - .1, m / UNIT);
  const miles = [1, 2].filter(k => k * MILE < m).map(k => { const p = at(k * MILE / UNIT); return `<circle class="m-mile" cx="${p.x}" cy="${p.y}" r="30"/><text class="m-miletext" x="${p.x}" y="${p.y + 13}" text-anchor="middle">${k}</text>`; }).join('');
  return `<div class="q-still x-map"><svg viewBox="200 200 880 1180" preserveAspectRatio="xMidYMid slice" aria-label="Your route">${TOWN}<polyline class="m-case" points="${routeTo(u)}"/><polyline class="m-route" points="${routeTo(u)}"/><circle class="m-start" cx="480" cy="1280" r="20"/>${miles}</svg></div>`;
}

// ---------- screens ----------
const runner = cls => `<i class="runner ${cls}" aria-hidden="true"></i>`;
const card = (inner, cls = '') => `<div class="q-box ${cls}">${inner}</div>`;
const head = (kicker, t) => `${statusBar()}<div class="q-head">${sq('rback', 'back', 'Back')}<div class="q-clock"><small>${kicker}</small><b>${t}</b></div></div>`;

function startView() {
  const planned = !R.free;
  const gps = R.indoor ? 'Treadmill timer, no GPS needed' : R.denied ? 'Allow location to record' : 'GPS good, within 5 m';
  return `${head(planned ? 'Next run' : 'Run', title())}
  <div class="q-full" data-keep="rstart">
    ${planned ? `<div class="q-bill x-new">${runner('big')}<div><b>${guided() ? '6 × 3:00' : '3.0'}</b><span>${guided() ? 'run, walk 1:30 between' : 'miles, easy'}</span></div></div>` : ''}
    ${card(`<header><span>Where are you running?</span></header><div class="q-chips"><button data-a="where" data-v="0" aria-pressed="${!R.indoor}">Outdoor (GPS)</button><button data-a="where" data-v="1" aria-pressed="${R.indoor}">Indoor (treadmill)</button></div>`)}
    ${card(`<button class="q-line" data-a="gps">${I.signal}<span>${gps}</span></button>
      <div class="q-line">${I.vol}<span>${!R.cues ? 'Cues off' : R.indoor ? 'Guided and 5 min cues' : 'Cue every 1 mi'}</span><button class="q-switch" role="switch" aria-checked="${R.cues}" aria-label="Audio cues" data-a="cues"><i></i></button></div>
      ${R.indoor ? '' : `<div class="q-line">${I.pause}<span>${R.autopause ? 'Auto-pause when you stop' : 'Auto-pause off'}</span><button class="q-switch" role="switch" aria-checked="${R.autopause}" aria-label="Auto-pause" data-a="autopause"><i></i></button></div>`}
      ${planned ? `<div class="q-line top">${IC.run}<span><small>${guided() ? 'Conversational pace, talk-test effort.' : 'Easy effort, zone 2.'}</small>${guided() ? 'Warm up 5 min, then 6 rounds of 3 min run and 1:30 walk, cool down 5 min.' : '3.0 miles at a pace you can talk at.'}</span></div>` : ''}
      ${R.blocked ? '<p class="q-warn">Qala needs precise location to record an outdoor run. Allow precise location in settings, or switch to Indoor (treadmill).</p><button class="q-link left" data-a="appsettings">Open app settings</button>' : ''}`)}
    <div class="q-links">${`<button class="q-link" data-a="free">${R.free ? "Use today's planned run" : 'Free run instead'}</button>`}<button class="q-link" data-a="cant">Couldn't make it today</button></div>
    <button class="q-link left" data-a="runs">Saved runs</button>
  </div>
  <div class="q-foot"><button class="q-go" data-a="startrun">${I.play}<span>${R.indoor ? 'Start indoor run' : 'Start run'}</span></button></div>`;
}

function banner() {
  if (guided()) {
    const [name, , kind] = STEPS[R.step], next = STEPS[R.step + 1];
    const same = STEPS.filter(s => s[0] === name).length, nth = STEPS.slice(0, R.step + 1).filter(s => s[0] === name).length;
    return `<div class="q-hang"><div class="q-banner"><div class="line"><span class="ico ${kind}">${kind === 'run' ? I.shoe : I.walk}</span><div><b data-r="step">${clock(stepLeft())}</b><small>${name}${same > 1 ? ` · ${nth} of ${same}` : ''}</small></div></div>
      <div class="q-bar-steps" aria-label="Step ${R.step + 1} of ${STEPS.length}">${STEPS.map((s, i) => `<i style="flex:${s[1]}" class="${i < R.step ? 'was' : i === R.step ? 'on' : ''}"></i>`).join('')}</div></div>
      <div class="q-strip">${next ? `<i class="${next[2]}"></i><span>Then ${next[0].toLowerCase()} ${clock(next[1])}</span>` : '<span>Last step</span>'}<button data-a="nextstep">Next step ${I.skip}</button></div>${ghostTag()}</div>`;
  }
  const done = dist() / MILE, whole = Math.floor(done), part = done - whole;
  const note = R.plan === 'done' ? 'Intervals done. Pause to finish.' : whole >= 1 ? `Mile ${whole} took ${clock(SPLITS[Math.min(whole, 2) - 1])}` : '';
  return `<div class="q-hang"><div class="q-banner"><div class="line"><span class="ico">${I.flag}</span><div><b data-r="tomile">${(1 - part).toFixed(2)} mi</b><small>to mile ${whole + 1}</small></div></div>
    <div class="q-bar-mile"><i data-r="milebar" style="width:${part * 100}%"></i></div></div>
    ${note ? `<div class="q-strip"><span>${note}</span>${whole === 2 ? '<strong class="q-stamp x-new">Best in 4 weeks</strong>' : ''}</div>` : ''}${ghostTag()}</div>`;
}
const ghostTag = () => R.ghost ? `<div class="q-ghost x-new" data-r="ghost">${ghostText()}</div>` : '';
const ghostText = () => { const s = Math.round((dist() - elapsed() * GHOST) / GHOST); return `${clock(Math.abs(s))} ${s >= 0 ? 'ahead of' : 'behind'} last Tuesday`; };

function bottomCard() {
  const figs = [['time', clock(Math.floor(elapsed())), 'time']];
  if (!guided()) figs.push(['pace now', pace(paceNow()), 'now'], ['average', pace(MILE / SPEED), 'avg']);
  figs.push(['heart rate', hr(), 'hr']);
  return `<div class="q-bottom">
    <div class="line"><p><b data-r="dist">${mi(dist())}</b><small>mi</small></p>${R.paused ? '' : `<button class="q-pause" data-a="pause" aria-label="Pause">${I.pause}</button>`}</div>
    <div class="figs">${figs.map(([l, v, k]) => `<div><b data-r="${k}">${v}</b><small>${l}</small></div>`).join('')}</div>
    ${R.paused ? `<button class="q-go" data-a="resume">${I.play}<span>Resume</span></button><button class="q-alt wide" data-a="finish">Finish run</button><button class="q-link" data-a="pain">Stop, something hurts</button>` : ''}
  </div>`;
}

function mapView() {
  const note = { waiting: 'Waiting for GPS', nomap: 'No map for this location. Download it in settings', downloading: 'Downloading the map… 40%' }[R.note];
  return `${R.note === 'nomap' || R.note === 'downloading' ? '<div class="q-map plain"></div>' : mapSvg()}${R.paused ? '<div class="q-dim"></div>' : ''}
  <div class="q-puck${R.paused ? ' up' : ''}" role="img" aria-label="You"><i class="tick"></i><span>${runner('small')}</span><em data-r="street">Fifth Ave</em></div>
  ${statusBar()}
  <div class="q-top">${R.paused ? `<div class="q-pausedpill">${I.pause}<b>Paused</b></div>` : `${banner()}
    <div class="q-side"><button data-a="mute" aria-label="${R.muted ? 'Unmute cues' : 'Mute cues'}">${R.muted ? I.mute : I.vol}</button><button data-a="recenter" aria-label="Re-center">${I.locate}</button>
      <button class="x-new${R.ghost ? ' on' : ''}" data-a="ghost" aria-pressed="${R.ghost}" aria-label="Race last week's run">${IC.run}</button></div>`}</div>
  <div class="q-under">${R.stopped && !R.paused ? `<button class="q-pausedpill auto" data-a="move">${I.pause}<b>Auto-paused until you move</b></button>` : ''}${note ? `<button class="q-mapnote" data-a="mapnote">${note}</button>` : ''}${bottomCard()}</div>`;
}

function treadView() {
  const [name, , kind] = STEPS[R.step], next = STEPS[R.step + 1], g = guided();
  return `${statusBar()}<div class="q-head">${sq('rback', 'back', 'Back')}<div class="q-clock"><small><i class="q-dot${R.paused ? ' quiet' : ''}"></i>${R.paused ? 'Paused' : 'Indoor · treadmill'}</small><b>${title()}</b></div></div>
  <div class="q-full tread" data-keep="rtread">
    ${g ? card(`<header><span><em class="badge ${kind}">${name}</em> Step ${R.step + 1} of ${STEPS.length}</span><b data-r="step">${clock(stepLeft())}</b></header><div class="q-line"><span>${next ? `Next: ${next[0]} ${clock(next[1])}` : 'Final step'}</span><button class="q-link" data-a="nextstep">Next step</button></div>`)
      : R.plan === 'done' ? card('<header><span>Workout complete</span></header><p>All intervals finished. Tap Finish run whenever you\'re ready.</p>') : ''}
    <div class="q-hero-fig"><b data-r="${g ? 'step' : 'time'}">${g ? clock(stepLeft()) : clock(Math.floor(elapsed()))}</b><small>${g ? `${name.toLowerCase()} remaining` : 'treadmill time'}</small></div>
    <div class="q-segs" data-r="belt">${Array.from({ length: 24 }, (_, i) => `<i class="${i < (elapsed() / 60 % 1) * 24 ? 'on' : ''}"></i>`).join('')}</div>
    <div class="q-figs2"><div><small>Elapsed</small><b data-r="time">${clock(Math.floor(elapsed()))}</b></div>${g ? `<div><small>Step</small><b>${R.step + 1} / ${STEPS.length}</b></div>` : ''}<div><small>HR</small><b data-r="hr">${hr()}</b></div></div>
    <button class="q-link" data-a="pain">Stop, something hurts</button>
  </div>
  <div class="q-foot two tread"><button class="q-go" data-a="${R.paused ? 'resume' : 'pause'}" aria-label="${R.paused ? 'Resume' : 'Pause'}">${R.paused ? I.play : I.pause}</button><button class="q-alt" data-a="finish">Finish run</button></div>`;
}

function splitsCard(m, ghostly) {
  const full = Math.min(2, Math.floor(m / MILE)), rows = [];
  for (let i = 0; i < full; i++) rows.push([i + 1, MILE, SPLITS[i], 144 + i * 4]);
  if (m - full * MILE > 30) rows.push([full + 1, m - full * MILE, (m - full * MILE) / SPEED, 151]);
  if (!rows.length) return '';
  return card(`<header><span>Splits</span>${ghostly ? '<em class="x-new">against last Tuesday</em>' : ''}</header>${rows.map(([n, d, s, h], i) => {
    const per = s / d * MILE, diff = Math.round(LAST_SPLITS[i] - per);
    return `<div class="split"><span>${n}</span><span>${mi(d)}</span><b>${pace(per)} / mi</b>${ghostly ? `<u class="x-new ${diff >= 0 ? 'up' : 'down'}">${diff >= 0 ? '▲' : '▼'} ${Math.abs(diff)}s</u>` : ''}<span>${h}</span></div>`;
  }).join('')}`, 'ledger');
}

const figGrid = figs => `<div class="q-figs3">${figs.map(([v, l]) => `<div><small>${l}</small><b>${v}</b></div>`).join('')}</div>`;

function chartCard(sec) {
  const at = Array.from({ length: 40 }, (_, i) => i);
  const paces = at.map(i => Math.round(585 - 2 * i + 14 * Math.sin(i / 3) + 8 * Math.sin(i * 1.7)));
  const beats = at.map(i => Math.round(138 + i * .45 + 4 * Math.sin(i / 2)));
  const climb = at.map(i => Math.round(262 + 12 * Math.sin(i / 7)));
  let body;
  if (R.table) body = Array.from({ length: 6 }, (_, k) => k * 39 / 5 | 0).map(i => `<div><span>${clock(Math.round(sec * i / 39))}</span><b>${pace(paces[i])} · ${beats[i]} bpm · ${climb[i]} m</b></div>`).join('');
  else {
    const panels = [['Pace', paces, true, 1], ['Heart rate', beats, false, 2], ['Elevation', climb, false, 3]].map(([name, values, invert, o]) => ({ name, o, g: G.graph({ lines: [{ values, cls: 'l-w' }], h: 56, invert }) }));
    const out = at.map(i => [`${mi(sec * SPEED * i / 39)} mi`, `${pace(paces[i])} /mi`, `${beats[i]} bpm`, `${climb[i]} m`]);
    body = G.scrub(panels.map(p => p.g), out, 20, `<p class="q-read"><b data-o="0"></b><span>drag to read</span></p>${panels.map(p => `<p class="q-panel"><small>${p.name}</small><b data-o="${p.o}"></b></p>${p.g.svg}`).join('')}`);
  }
  return card(`<header><span>Pace, heart rate and elevation</span><button data-a="table">${R.table ? 'Chart' : 'Table'}</button></header>${body}`, 'ledger charts');
}

function summaryView() {
  const d = R.done, moving = Math.max(1, d.sec - 14), miles = d.m / MILE;
  const best = d.m >= MILE * 2;
  return `${statusBar()}<div class="q-head"><div class="q-clock"><small>${d.pain ? 'Stopped early' : 'Run done'}</small><b>${d.title}</b></div></div>
  <div class="q-full" data-keep="rsum">
    ${best && !d.indoor ? '<div class="q-result x-new"><strong class="q-stamp">Beat your ghost</strong><p>Mile 2 in 9:31 is your fastest in four weeks.</p></div>' : ''}
    ${figGrid([[clock(d.sec), 'time'], [d.indoor ? '0.00' : mi(d.m), 'miles'], [d.indoor ? '—' : pace(moving / miles), 'avg pace'], [clock(moving), 'moving'], ['147', 'avg HR'], [d.indoor || d.m < MILE ? '—' : '9:31', 'fastest split']])}
    ${d.indoor ? '' : routeMap(d.m) + chartCard(d.sec) + splitsCard(d.m, true)}
    ${d.indoor ? card(`<header><span>Treadmill distance (optional)</span></header><div class="q-line"><input class="q-search short" data-field="treadmill" inputmode="decimal" placeholder="0.0" aria-label="Treadmill distance in miles" value="${esc(R.treadmill)}"><span>mi</span></div>`) : ''}
    ${d.planned ? card(`<header><span>Plan progress</span></header><p>${d.pain ? 'Good call stopping early. Rest up, this week waits for you.' : 'All steps finished. Count this run toward advancing, or repeat the week if it felt rough.'}</p>
      <div class="q-chips"><button data-a="outcome" data-v="passed" aria-pressed="${R.outcome === 'passed'}">I got through it</button><button data-a="outcome" data-v="repeat" aria-pressed="${R.outcome !== 'passed'}">Repeat this week</button></div>`) : ''}
    ${card(`<header><span>How hard was it?</span></header><div class="q-scale" role="group" aria-label="Run effort, 0 rest to 10 max">${Array.from({ length: 11 }, (_, i) => `<button data-a="effort" data-v="${i}" aria-pressed="${R.effort === i}">${i}</button>`).join('')}</div>
      <button class="q-go" data-a="save"><span>Save run</span></button>`)}
    <button class="q-link" data-a="discard">Discard run</button>
  </div>`;
}

function runsView() {
  const week = R.runs.reduce((a, r) => a + (r.week ? r.m : 0), 0);
  return `${head('Your runs', 'Runs')}
  <div class="q-full" data-keep="rruns">
    <div class="q-odo x-new"><b>${mi(week)}</b><span>miles this week</span><u>${Array.from({ length: 12 }, (_, i) => `<i class="${i < week / MILE ? 'on' : ''}"></i>`).join('')}</u><small>12 planned</small></div>
    ${R.runs.length ? R.runs.map((r, i) => `<button class="q-box q-runline" data-a="detail" data-v="${i}"><span><b>${r.title}</b><small>${r.day} · ${mi(r.m)} mi · ${clock(r.sec)}</small></span>${IC.next}</button>`).join('') : card('<p>No runs yet. Finish a run and it lands here.</p>')}
  </div>`;
}
function detailView() {
  const r = R.runs[R.detail];
  return `${head(r.day, r.title)}
  <div class="q-full" data-keep="rdetail">
    ${figGrid([[clock(r.sec), 'time'], [`${mi(r.m)} mi`, 'distance'], [r.m ? pace(r.sec / (r.m / MILE)) : '—', 'avg pace'], ...(r.effort == null ? [] : [[r.effort, 'effort']])])}
    ${r.m > 100 ? routeMap(r.m) + splitsCard(r.m, false) : ''}
  </div>`;
}

// ---------- controls ----------
const actions = {
  rback: () => {
    if (R.view === 'start') G.toast('Back goes to where you came from.');
    else if (R.view === 'runs') R.view = 'start';
    else if (R.view === 'detail') R.view = 'runs';
    else G.toast('Back goes to Today, and the run keeps recording.');
  },
  where: v => { R.indoor = v === '1'; R.blocked = false; }, cues: () => R.cues = !R.cues, autopause: () => R.autopause = !R.autopause,
  move: () => { R.stopped = false; R.since = Date.now(); G.toast('Moving again, the clock runs.'); },
  gps: () => { if (R.denied) { R.denied = false; R.blocked = false; } },
  appsettings: () => G.toast("Opens the phone's app settings."),
  free: () => { R.free = !R.free; R.plan = 'easy'; },
  cant: () => G.toast('Today is marked skipped.'),
  runs: () => R.view = 'runs', detail: v => { R.detail = +v; R.view = 'detail'; },
  startrun: () => { if (R.denied && !R.indoor) R.blocked = true; else begin(0, 0); },
  pause: () => { freeze(); R.paused = true; }, resume: () => { R.since = Date.now(); R.paused = false; },
  finish: () => finish(false), pain: () => finish(true),
  nextstep: advance, mute: () => { R.muted = !R.muted; G.toast(R.muted ? 'Cues muted.' : 'Cues on.'); },
  recenter: () => { R.following = true; R.pan = [0, 0]; }, ghost: () => R.ghost = !R.ghost,
  mapnote: () => { if (R.note === 'nomap') G.toast('Opens Settings, Running.'); },
  table: () => R.table = !R.table, outcome: v => R.outcome = v, effort: v => R.effort = +v,
  save: () => {
    const d = R.done, typed = parseFloat(R.treadmill);
    R.runs = [{ title: d.planned ? d.title.split(' · ')[0] : 'Run', day: 'Wed, Jan 6', week: true, m: d.indoor ? (typed > 0 ? typed * MILE : 0) : d.m, sec: d.sec, effort: R.effort }, ...R.runs];
    R.view = 'runs'; G.toast('Saved.');
  },
  discard: () => { const runs = R.runs; R = fresh(); R.runs = runs; G.toast('Run discarded.'); },
};

// ---------- states and the demo ----------
const reset = () => { const toast = R.toast; R = fresh(); R.toast = toast; };
const live = (extra = {}, at = 1122) => { reset(); Object.assign(R, extra); begin(at, R.plan === 'intervals' ? 3 : 0); };
const jump = {
  'Start': () => {}, 'No location': () => { R.denied = true; R.blocked = true; },
  'Running': () => live(), 'Intervals': () => live({ plan: 'intervals' }, 640), 'Paused': () => { live(); actions.pause(); },
  'Auto-paused': () => { live(); stop(); }, 'Waiting for GPS': () => live({ note: 'waiting' }, 2), 'No map': () => live({ note: 'nomap' }),
  'Treadmill': () => live({ indoor: true, plan: 'intervals' }, 640),
  'Finished': () => { live({}, 1785); finish(false); }, 'Saved runs': () => R.view = 'runs', 'One run': () => actions.detail(0),
};
const stop = () => { freeze(); R.stopped = true; };
const story = [
  ["Today's run, billed, with a ghost to beat", () => reset()],
  ['Start: the map takes the screen', () => { actions.startrun(); R.base = 1122; }],
  ['Past mile two, ahead of last week', () => { R.base = 2 * MILE / SPEED + 20; R.since = Date.now(); }],
  ['Stop at a light and it pauses by itself', () => stop()],
  ['Move and it carries on', () => actions.move()],
  ['Intervals count down on the same map', () => live({ plan: 'intervals' }, 640)],
  ['Skip to the next step', () => advance()],
  ['Pause shows Resume and Finish', () => actions.pause()],
  ['Finish: your route and splits', () => { live({}, 1785); finish(false); }],
  ['Rate it and save', () => { actions.effort(4); requestAnimationFrame(() => G.shown('run').forEach(r => { const s = r.querySelector('[data-keep="rsum"]'); if (s) s.scrollTop = s.scrollHeight; })); }],
  ['It lands in your runs', () => actions.save()],
  ['Open one', () => actions.detail(0)],
  ['On the treadmill the numbers take over', () => live({ indoor: true, plan: 'intervals' }, 640)],
];

G.SCREENS.run = {
  state: () => R, view: () => R.view === 'live' ? (R.indoor ? 'tread' : 'map') : R.view, actions, story, jump, reset,
  html: () => R.view === 'live' ? (R.indoor ? treadView() : mapView()) : ({ start: startView, summary: summaryView, runs: runsView, detail: detailView })[R.view](),
  shot: () => 'run-' + (R.view === 'live' ? (R.indoor ? 'tread' : R.paused ? 'paused' : 'live') : { start: 'start', summary: 'summary', runs: 'list', detail: 'detail' }[R.view]),
  after: root => draw(root),
  drag: (dx, dy) => { R.following = false; R.pan = [R.pan[0] + dx, R.pan[1] + dy]; },
};

// Puts the town where the runner is. Called after each redraw and then on every frame while the map is up.
function draw(root) {
  const cam = root.querySelector('.q-map .cam');
  const u = dist() / UNIT, p = at(u), turn = heading(u);
  const pan = root.querySelector('.q-pan'), puck = root.querySelector('.q-puck');
  if (pan) pan.style.transform = `translate(${R.pan[0]}px, ${R.pan[1]}px)`;
  if (puck) { puck.style.translate = `${R.pan[0]}px ${R.pan[1]}px`; puck.querySelector('[data-r="street"]').textContent = STREETS[p.seg]; }
  if (!cam) return;
  cam.setAttribute('transform', `translate(450 1300) scale(1.25) rotate(${-turn}) translate(${-p.x} ${-p.y})`);
  cam.parentElement.parentElement.classList.toggle('up', R.paused);
  const line = routeTo(Math.min(u, LEN - .1));
  cam.querySelector('.m-case').setAttribute('points', line); cam.querySelector('.m-route').setAttribute('points', line);
  const g = at(elapsed() * GHOST / UNIT), ghost = cam.querySelector('.m-ghost');
  ghost.style.display = R.ghost ? '' : 'none';
  ghost.setAttribute('transform', `translate(${g.x} ${g.y}) rotate(${heading(elapsed() * GHOST / UNIT)})`);
}

let lastDraw = 0, lastText = 0;
function tick(now) {
  if (G.tab === 'run') {
    const roots = G.shown('run');
    const still = R.paused || R.stopped, frame = still ? 40 : Math.floor(now / 1000 * 60) % 40;
    for (const root of roots) root.querySelectorAll('.runner').forEach(r => r.style.backgroundPosition = runnerAt(r, frame));
    if (R.view === 'live' && !still) {
      if (now - lastDraw > 60 && !R.indoor) { lastDraw = now; roots.forEach(draw); }
      if (now - lastText > 250) { lastText = now; text(roots); }
    }
  }
  requestAnimationFrame(tick);
}
function text(roots) {
  if (guided() && stepLeft() === 0) { advance(); G.render(); return; }
  const done = dist() / MILE, part = done % 1;
  // A new mile changes the card's wording, so it is redrawn whole.
  if (!R.indoor && !guided() && Math.floor(done) !== text.mile) { const first = text.mile === undefined; text.mile = Math.floor(done); if (!first) { G.render(); return; } }
  const values = { dist: mi(dist()), time: clock(Math.floor(elapsed())), now: pace(paceNow()), hr: hr(), step: clock(stepLeft()), tomile: `${(1 - part).toFixed(2)} mi`, ghost: ghostText() };
  for (const root of roots) {
    for (const [k, v] of Object.entries(values)) root.querySelectorAll(`[data-r="${k}"]`).forEach(n => n.textContent = v);
    const bar = root.querySelector('[data-r="milebar"]'); if (bar) bar.style.width = `${part * 100}%`;
    root.querySelectorAll('[data-r="belt"] i').forEach((n, i) => n.classList.toggle('on', i < (elapsed() / 60 % 1) * 24));
  }
}
requestAnimationFrame(tick);
})();
