// Gym-punk Progress, Body, History and Settings, and the charts they share with the exercise and run screens.
// Follows ProgressScreen, BodyScreen, HistoryScreen, LiftDetail and SettingsScreen. The data is made up.
// New in these: plate marks on the strength chart, the bar that loads as you drag it, and the rack of stamped plates.
(() => {
const G = window.GP, { IC, statusBar, headLine, esc, num, e1rm, perSide } = G;

// ---------- a chart you can drag ----------
// Each line's points are worked out here and ride on the element, so a drag moves the marker without a redraw.
function graph({ lines, h = 120, left = 6, marks = [], invert = false }) {
  const n = lines[0].values.length;
  const xs = Array.from({ length: n }, (_, i) => +(left + i * (312 - left) / (n - 1 || 1)).toFixed(1));
  const all = lines.flatMap(l => l.values).concat(marks), a = Math.min(...all), b = Math.max(...all), pad = (b - a || 1) * .08;
  const y = v => { const f = (v - a + pad) / (b - a + 2 * pad); return +(invert ? 7 + f * (h - 14) : h - 7 - f * (h - 14)).toFixed(1); };
  const ys = lines.map(l => l.values.map(y));
  const svg = `<svg class="q-graph" viewBox="0 0 320 ${h}">
    ${marks.map(m => `<line class="mk" style="stroke:${MARK_INK[m]}" x1="${left - 4}" x2="316" y1="${y(m)}" y2="${y(m)}"/><text class="mkt" style="fill:${MARK_INK[m]}" x="0" y="${y(m) + 3.500}">${m}</text>`).join('')}
    ${lines.map((l, k) => `<polyline class="${l.cls}" points="${xs.map((x, i) => `${x},${ys[k][i]}`).join(' ')}"/>${l.dots ? xs.map((x, i) => `<circle class="${l.cls}" cx="${x}" cy="${ys[k][i]}" r="2.800"/>`).join('') : ''}`).join('')}
    <line class="cur" y1="3" y2="${h - 3}"/>${lines.map((l, k) => `<circle class="cd ${l.cls}" r="5.500"/>`).join('')}</svg>`;
  return { svg, xs, ys };
}
// `parts` are graphs over the same points; `out[i]` is what the readouts say at point i.
const scrub = (parts, out, at, inner, extra = {}) =>
  `<div class="q-scrub" data-at="${at}" data-chart="${esc(JSON.stringify({ x: parts[0].xs, y: parts.map(p => p.ys), o: out, ...extra }))}">${inner}</div>`;
function place(c, i) {
  const d = c.chart || (c.chart = JSON.parse(c.dataset.chart));
  c.dataset.at = i;
  c.querySelectorAll('svg.q-graph').forEach((s, p) => {
    const cur = s.querySelector('.cur'); cur.setAttribute('x1', d.x[i]); cur.setAttribute('x2', d.x[i]);
    s.querySelectorAll('.cd').forEach((dot, l) => { dot.setAttribute('cx', d.x[i]); dot.setAttribute('cy', d.y[p][l][i]); });
  });
  c.querySelectorAll('[data-o]').forEach(n => n.textContent = d.o[i][+n.dataset.o]);
  if (d.side) {
    const bar = c.querySelector('canvas.q-bar');
    if (bar && bar.dataset.side !== d.side[i]) { bar.dataset.side = d.side[i]; bar.setAttribute('aria-label', d.o[i][1] + ' pounds'); drawBar(bar, SPR); }
  }
}
let held = null;
function follow(e) {
  const svg = held.querySelector('svg.q-graph'), box = svg.getBoundingClientRect(), x = (e.clientX - box.left) / box.width * 320;
  const xs = (held.chart || JSON.parse(held.dataset.chart)).x;
  place(held, xs.reduce((best, v, i) => Math.abs(v - x) < Math.abs(xs[best] - x) ? i : best, 0));
}
document.addEventListener('pointerdown', e => { const s = e.target.closest?.('svg.q-graph'); if (!s) return; held = s.closest('[data-chart]'); follow(e); });
document.addEventListener('pointermove', e => { if (held) follow(e); });
['pointerup', 'pointercancel'].forEach(t => document.addEventListener(t, () => held = null));

// ---------- the strength record and the plate marks ----------
const DATES = ['Oct 28', 'Nov 4', 'Nov 11', 'Nov 18', 'Nov 25', 'Dec 2', 'Dec 16', 'Dec 23', 'Dec 30'];
const RECORDS = {
  'Squat': { key: 'squat', w: [195, 205, 215, 185, 215, 225, 225, 235, 245], r: [8, 8, 7, 8, 8, 7, 8, 8, 7], rack: [135, 185, 225, 275, 315] },
  'Bench Press': { key: 'bench', w: [115, 120, 125, 110, 125, 130, 130, 135, 140], r: [8, 8, 7, 8, 8, 8, 7, 8, 8], rack: [95, 135, 185, 225] },
  'Deadlift': { key: 'deadlift', w: [255, 265, 275, 245, 275, 285, 295, 305, 315], r: [5, 5, 5, 5, 5, 5, 5, 5, 5], rack: [225, 275, 315, 365, 405] },
  'Overhead Press': { key: 'press', w: [75, 80, 85, 75, 90, 95, 95, 100, 105], r: [6, 6, 5, 6, 6, 5, 6, 6, 6], rack: [95, 135, 185, 225] },
};
const STAMPED = { squat: [135, 185, 225], bench: [95, 135], deadlift: [225, 275, 315], press: [95] };
const MARKS = [95, 135, 185, 225, 275, 315, 365, 405];
const MARK_INK = { 95: '#e4e6ec', 135: '#36b266', 185: '#f0bd25', 225: '#5b8cf0', 275: '#96929c', 315: '#ea5a55', 365: '#96929c', 405: '#ea5a55' };
const MARK_NAME = { 95: 'a 25 a side', 135: 'one plate', 185: 'a plate and a 25', 225: 'two plates', 275: 'two plates and a 25', 315: 'three plates', 365: 'three plates and a 25', 405: 'four plates' };
// A main lift has its own record; anything else gets its last three sessions and no marks.
function record(name) {
  if (RECORDS[name]) return { dates: DATES, ...RECORDS[name] };
  const w = { 'Romanian Deadlift': [185, 195, 205], 'Belt Squat': [130, 140, 140], 'Leg Curl': [80, 85, 90], 'Standing Calf Raise': [50, 50, 50] }[name] || [105, 115, 125];
  return { dates: DATES.slice(-3), w, r: [8, 8, 8], rack: null };
}
const best = r => r.w.map((w, i) => e1rm(w, r.r[i]));
const sides = w => perSide(w).join(',');

// The chart on Progress and on a lift's page: what you lifted, what it says you could, against the plates.
function strength(name, full, extra = '') {
  const r = record(name), est = best(r), now = est.at(-1);
  const next = r.rack && MARKS.find(m => m > now);
  const marks = r.rack ? MARKS.filter(m => m >= Math.min(...r.w) - 15 && m <= next) : [];
  const g = graph({ lines: [{ values: r.w, cls: 'l-w' }, { values: est, cls: 'l-e', dots: true }], marks, left: marks.length ? 30 : 8, h: 156 });
  const out = r.dates.map((d, i) => [d, num(r.w[i]), num(est[i])]);
  const last = r.dates.length - 1;
  const inner = `${full && r.rack ? `<div class="q-sleeve">${G.bar(r.w[last], 300)}</div>` : ''}
    <p class="q-read"><b data-o="0"></b><span>lifted <b data-o="1"></b></span><span>1RM <b data-o="2"></b></span></p>
    ${g.svg}
    <p class="q-dates${marks.length ? ' in' : ''}"><span>${r.dates[0]}</span><span>${r.dates[last >> 1]}</span><span>${r.dates[last]}</span></p>`;
  return `<div class="q-box q-strength">
    <header><span>Estimated 1RM</span><b>${now} lb</b></header>${extra}
    ${scrub([g], out, last, inner, r.rack ? { side: r.w.map(sides) } : {})}
    <p class="q-key"><i class="w"></i>Weight lifted<i class="e"></i>Estimated 1RM</p>
    ${next ? `<p class="q-togo">${next - now} lb to ${MARK_NAME[next]} (${next})</p>` : ''}
  </div>`;
}

// One slot a mark: a stamped plate once you have lifted it, a ringed peg once your estimate passes it.
function rack(name) {
  const r = record(name); if (!r.rack) return '';
  const est = best(r), now = est.at(-1), done = STAMPED[r.key];
  const ready = r.rack.find(m => !done.includes(m) && m <= now);
  const slots = r.rack.map(m => {
    const state = done.includes(m) ? 'got' : m <= now ? 'ready' : 'ahead';
    const art = state === 'got'
      ? `<button class="q-mark" data-a="plate" data-v="${m}" aria-label="${m} pound plate, stamped"><img src="assets/marks/${r.key}_${m}.webp" alt=""></button>`
      : `<i style="--mk:${MARK_INK[m]}"><img src="assets/marks/peg.webp" alt="${m} pound peg, empty"></i>`;
    return `<li class="${state}">${art}<b>${m}</b><small>${state === 'got' ? 'lifted' : state === 'ready' ? 'ready' : `${m - now} to go`}</small></li>`;
  }).join('');
  return `<div class="q-box q-rackbox"><header><span>Your rack</span></header><ol class="q-rack-slots" style="--n:${r.rack.length}">${slots}</ol>
    <p>${ready ? `Your estimate passed ${ready} on ${r.dates[est.findIndex(e => e >= ready)]}.` : `A plate is stamped the first time you lift that weight. Tap one to see it.`}</p></div>`;
}

// ---------- small parts ----------
const state = (make) => { const o = make(); return { o, reset: () => { const toast = o.toast; for (const k of Object.keys(o)) delete o[k]; Object.assign(o, make(), { toast }); } }; };
const scroll = (keep, inner, tabs) => `${statusBar()}<div class="q-plan" data-keep="${keep}">${inner}</div>${G.gymTabs(tabs)}`;
const pageHead = (small, title) => `<header class="q-phead"><div><small>${small}</small><h4>${title}</h4></div></header>`;
const box = (title, inner, action = '', cls = '') => `<div class="q-box ${cls}"><header><span>${title}</span>${action}</header>${inner}</div>`;
const link = (a, text, v = '') => `<button data-a="${a}" data-v="${v}">${text}</button>`;
const columns = (items, hot) => `<div class="q-cols">${items.map(([label, v], i) => `<div class="${hot === i ? 'hot' : ''}"><b>${v}</b><i style="height:${Math.round(8 + 72 * v / Math.max(...items.map(x => x[1])))}px"></i><span>${label}</span></div>`).join('')}</div>`;
const table = rows => rows.map(([a, b]) => `<div><span>${a}</span><b>${b}</b></div>`).join('');
const add = (name, spec) => G.SCREENS[name] = { story: [], ...spec, actions: { tab: G.phoneTab, ...spec.actions } };

// ---------- Progress ----------
const LIFTS = [['Squat', 'Squat'], ['Bench Press', 'Bench'], ['Deadlift', 'Deadlift'], ['Overhead Press', 'Press']];
const MUSCLES = [['chest', 6], ['lats', 6], ['front delts', 5], ['glutes', 3], ['quads', 3], ['upper back', 3]];
const MILES = [['Nov 9', 8], ['Nov 16', 9], ['Nov 23', 9], ['Nov 30', 10], ['Dec 7', 9], ['Dec 14', 11], ['Dec 21', 10], ['Dec 28', 9]];
const pr = state(() => ({ view: 'main', lift: 'Squat', table: {}, plate: null, toast: null }));

function progressView() {
  const P = pr.o;
  if (P.view === 'lift') return `${headLine('pback', 'Progress', P.lift)}<div class="q-full" data-keep="plift">${G.infoBody(P.lift)}</div>`;
  const r = record(P.lift), est = best(r), up = est.at(-1) - est[0];
  const toggle = k => link('table', P.table[k] ? 'Chart' : 'Table', k);
  const head = `<div class="q-headline"><b>${up > 0 ? `Up ${up} lb in 9 weeks` : `Holding at ${est.at(-1)} lb`}</b><span>since ${r.dates[0]} · start ${est[0]}</span><span>${link('details', 'Details')}${toggle('lift')}</span></div>`;
  const lift = P.table.lift
    ? box('Estimated 1RM', `${head}${table(r.dates.map((d, i) => [d, `${r.w[i]} lb lifted · ${est[i]}`]).reverse())}`, `<b>${est.at(-1)} lb</b>`, 'ledger q-strength')
    : strength(P.lift, true, head);
  const runs = G.SCREENS.run.state().runs.slice(0, 3);
  const shown = P.plate && `<div class="q-scrim" data-a="shut"></div><div class="q-sheet q-bigplate" role="dialog" aria-label="${P.lift}, ${P.plate} pounds"><img src="assets/marks/${record(P.lift).key}_${P.plate}.webp" alt="${P.lift}, ${P.plate} pounds"><h5>${P.plate} lb</h5><p>${P.lift}. ${MARK_NAME[P.plate].replace(/^./, c => c.toUpperCase())}.</p><button class="q-alt" data-a="shut">Close</button></div>`;
  return scroll('progress', `${pageHead('Strength and volume', 'Progress')}<div class="q-psheet">
    <div class="q-chips q-lifts">${LIFTS.map(([n, short]) => `<button data-a="lift" data-v="${n}" aria-pressed="${P.lift === n}">${short}</button>`).join('')}</div>
    ${lift}${rack(P.lift)}
    ${box('Sets by muscle, this week', `<p class="q-meta">Hard sets, most first</p>${P.table.muscle ? table(MUSCLES) : columns(MUSCLES)}`, toggle('muscle'), 'ledger')}
    ${box('Running, per week', `<p class="q-meta">8 weeks · miles</p>${P.table.miles ? table(MILES) : columns(MILES.map(([d, v]) => [d.split(' ')[1], v]), 7)}`, toggle('miles'), 'ledger')}
    ${box('Saved runs', runs.length ? runs.map((x, i) => `<button class="q-row" data-a="run" data-v="${i}"><span><b>${x.day}</b><small>${(x.m / 1609.344).toFixed(2)} mi · ${G.clock(x.sec)}</small></span>${IC.next}</button>`).join('') : '<p>No runs yet.</p>', link('allruns', 'All runs'))}
  </div>`, 'Progress') + (shown || '');
}
add('progress', {
  state: () => pr.o, view: () => pr.o.view, reset: pr.reset, html: progressView, shot: () => 'progress',
  actions: {
    lift: v => Object.assign(pr.o, { lift: v, plate: null }), table: v => pr.o.table[v] = !pr.o.table[v], details: () => pr.o.view = 'lift', pback: () => pr.o.view = 'main',
    videos: () => G.toast('Opens a YouTube search for the lift.'),
    plate: v => pr.o.plate = +v, shut: () => pr.o.plate = null,
    run: v => { G.SCREENS.run.actions.detail(v); G.go('run'); }, allruns: () => { G.SCREENS.run.actions.runs(); G.go('run'); },
  },
  story: [
    ['Your squat, against the plates', () => pr.reset()], ['A plate you have earned', () => pr.o.plate = 225], ['Bench', () => Object.assign(pr.o, { plate: null, lift: 'Bench Press' })], ['Deadlift: the estimate has passed four plates less a 25', () => pr.o.lift = 'Deadlift'],
    ['Press', () => pr.o.lift = 'Overhead Press'], ['The lift\'s own page', () => Object.assign(pr.o, { lift: 'Squat', view: 'lift' })],
  ],
  jump: {
    'Squat': () => {}, 'Bench': () => pr.o.lift = 'Bench Press', 'Deadlift': () => pr.o.lift = 'Deadlift', 'Press': () => pr.o.lift = 'Overhead Press',
    'As a table': () => pr.o.table = { lift: true, muscle: true, miles: true }, 'Lift page': () => pr.o.view = 'lift', 'A plate': () => pr.o.plate = 225,
  },
});

// ---------- Body ----------
const WEIGHINS = [['Dec 30', 176.8], ['Dec 27', 177.7], ['Dec 24', 178.1], ['Dec 22', 179], ['Dec 19', 179.5], ['Dec 17', 180.3], ['Dec 14', 180.8], ['Dec 12', 181.7], ['Dec 9', 182.1]];
const READY = [['Fri', 85], ['Sat', 85], ['Sun', 61], ['Mon', 85], ['Tue', 63], ['Wed', 85], ['Thu', 85]];
const bo = state(() => ({ weights: WEIGHINS.map(x => [...x]), typed: '', all: false, edit: null, value: '', checked: true, table: {}, toast: null }));

function bodyView() {
  const B = bo.o, toggle = k => link('table', B.table[k] ? 'Chart' : 'Table', k);
  const last = B.weights[0];
  const weigh = box('Weigh-in', `<p class="q-meta">${last ? `Last: ${last[1]} lb on ${last[0]}` : 'Log your weight to start the trend.'}</p>
    <div class="q-entry"><input class="q-search" data-field="typed" inputmode="decimal" value="${esc(B.typed)}" placeholder="${last ? last[1] : '0.0'}" aria-label="Weight in pounds"><span>lb</span><button class="q-go" data-a="log"><span>Log</span></button></div>`);
  const today = B.checked ? 85 : 72, avg = 73;
  let ready;
  if (B.table.ready) ready = table(READY.map(([d, v]) => [d, v]));
  else {
    const g = graph({ lines: [{ values: READY.map(x => x[1]), cls: 'l-w past', dots: true }, { values: READY.map(() => avg), cls: 'l-ref' }], h: 96 });
    ready = `<div class="q-ring" style="--v:${today};--avg:${avg}"><i></i><u></u><b>${today}</b><small>of 100</small></div>
      <p class="q-meta">Readiness, last 7 days · avg ${avg}</p>
      ${scrub([g], READY.map(([d, v]) => [d, v]), 6, `<p class="q-read"><b data-o="0"></b><span>readiness <b data-o="1"></b></span></p>${g.svg}<p class="q-dates">${READY.map(([d]) => `<span>${d[0]}</span>`).join('')}</p>`)}`;
  }
  const readiness = box('Readiness today', `<div class="q-headline"><b>${today - avg > 9 ? 'Well above your average' : 'In line with your average'}</b><span>28-day average ${avg}${B.checked ? ' · checked in today' : ''}</span></div>${ready}`, toggle('ready'), 'ledger');
  const check = B.checked ? '' : box('Check-in', `<p>An estimate from your training. Check in to firm it up.</p><button class="q-go" data-a="checkin"><span>Check in</span></button>`);
  let weight;
  if (B.weights.length < 2) weight = `<p>${B.weights.length ? 'One weigh-in so far. The trend needs a few.' : 'No weigh-ins yet.'}</p>`;
  else {
    const rows = [...B.weights].reverse(), values = rows.map(x => x[1]);
    const mean = values.map((v, i) => { const span = values.slice(Math.max(0, i - 2), i + 1); return Math.round(span.reduce((a, b) => a + b, 0) / span.length * 10) / 10; });
    if (B.table.weight) weight = table(rows.map((x, i) => [x[0], `${x[1]} · avg ${mean[i]}`]).reverse());
    else {
      const g = graph({ lines: [{ values, cls: 'l-w' }, { values: mean, cls: 'l-e' }], h: 120 });
      weight = scrub([g], rows.map((x, i) => [x[0], x[1], mean[i]]), rows.length - 1, `<p class="q-read"><b data-o="0"></b><span>weighed <b data-o="1"></b></span><span>average <b data-o="2"></b></span></p>${g.svg}
        <p class="q-dates"><span>${rows[0][0]}</span><span>${rows.at(-1)[0]}</span></p><p class="q-key"><i class="w"></i>Weigh-ins<i class="e"></i>7-day average</p>`);
    }
  }
  const shown = B.all ? B.weights : B.weights.slice(0, 8);
  const past = B.weights.length ? box('Past weigh-ins', `${shown.map((x, i) => B.edit === i
    ? `<div class="q-edit-weight"><b>${x[0]}</b><input class="q-search" data-field="value" inputmode="decimal" value="${esc(B.value)}" aria-label="Weight on ${x[0]}"><button class="q-alt" data-a="saveweigh">Save</button><button class="q-alt danger" data-a="delweigh">Delete</button><button class="q-link" data-a="cancel">Cancel</button></div>`
    : `<button class="q-row" data-a="edit" data-v="${i}"><span><b>${x[0]}</b></span><em>${x[1]} lb</em></button>`).join('')}
    ${B.weights.length > 8 ? `<button class="q-link" data-a="all">${B.all ? 'Show fewer' : `Show all ${B.weights.length}`}</button>` : ''}`) : '';
  return scroll('body', `${pageHead('Recovery and weight', 'Body')}<div class="q-psheet">${weigh}${readiness}${check}
    ${box('Body weight', `<p class="q-meta">${B.weights.length} weigh-ins · lb</p>${weight}`, toggle('weight'), 'ledger')}${past}</div>`, 'Body');
}
add('body', {
  state: () => bo.o, view: () => 'body', reset: bo.reset, html: bodyView, shot: () => 'body',
  actions: {
    table: v => bo.o.table[v] = !bo.o.table[v], checkin: () => G.toast('Opens the check-in, which is not redrawn yet.'),
    log: () => { const v = parseFloat(bo.o.typed); if (v > 0) { bo.o.weights.unshift(['Dec 31', Math.round(v * 10) / 10]); bo.o.typed = ''; G.toast('Logged.'); } else G.toast('Type a weight first.'); },
    edit: v => { bo.o.edit = +v; bo.o.value = String(bo.o.weights[+v][1]); }, cancel: () => bo.o.edit = null, all: () => bo.o.all = !bo.o.all,
    saveweigh: () => { const v = parseFloat(bo.o.value); if (v > 0) { bo.o.weights[bo.o.edit][1] = Math.round(v * 10) / 10; bo.o.edit = null; } },
    delweigh: () => { bo.o.weights.splice(bo.o.edit, 1); bo.o.edit = null; },
  },
  story: [
    ['Weigh-in, readiness and the trend', () => bo.reset()], ['A day you have not checked in', () => bo.o.checked = false], ['As a table', () => bo.o.table = { ready: true }],
    ['Fix a past weigh-in', () => Object.assign(bo.o, { table: {}, checked: true, edit: 1, value: '177.7' })],
  ],
  jump: { 'Body': () => {}, 'Not checked in': () => bo.o.checked = false, 'Editing': () => Object.assign(bo.o, { edit: 0, value: '176.8' }), 'No weigh-ins': () => bo.o.weights = [] },
});

// The runner preview in Settings runs on its own.
(function run(now) {
  if (G.tab === 'settings') G.shown('settings').forEach(root => root.querySelectorAll('.runner').forEach(r => r.style.backgroundPosition = runnerAt(r, Math.floor((now || 0) / 1000 * 60) % 40)));
  requestAnimationFrame(run);
})();

// ---------- History ----------
const WEEKS = [
  ['Dec 28, 2026–Jan 3, 2027', [['lift', 'Day 3', 'Wed · 7.3k lb · 70 min', 'Wed, Dec 30'], ['run', 'Run', 'Tue · 3.00 mi · 30 min', 0], ['lift', 'Day 2', 'Mon · 9.5k lb · 66 min', 'Mon, Dec 28']]],
  ['Dec 21–27, 2026', [['lift', 'Day 1', 'Sat · 8.5k lb · 62 min', 'Sat, Dec 26'], ['lift', 'Day 4', 'Fri · 8.5k lb · 74 min', 'Fri, Dec 25'], ['run', 'Run', 'Thu · 3.00 mi · 30 min', 2], ['lift', 'Day 3', 'Wed · 7.2k lb · 70 min', 'Wed, Dec 23'], ['stub', 'Day 3 warm-up', 'Wed · Marked done · nothing logged', 'Wed, Dec 23']]],
];
const DONE = [['Squat', [[45, 5, 0, 1], [135, 5, 0, 1], [185, 3, 0, 1], [245, 7, 8], [245, 7, 8], [245, 6, 8.5], [245, 6, 9]]], ['Romanian Deadlift', [[95, 5, 0, 1], [135, 3, 0, 1], [205, 8, 7.5], [205, 8, 8], [205, 8, 8]]], ['Leg Curl', [[90, 12, 8], [90, 12, 8.5], [90, 11, 9]]]];
const hi = state(() => ({ view: 'list', session: null, lift: null, empty: false, toast: null }));
const ICONS = { lift: 'lift', stub: 'lift', run: 'run' };

function historyView() {
  const H = hi.o;
  if (H.view === 'lift') return `${headLine('hback', 'Exercise', H.lift)}<div class="q-full" data-keep="hlift">${G.infoBody(H.lift)}</div>`;
  if (H.view === 'session') {
    const [kind, , , date] = H.session;
    return `${headLine('hback', date, 'Workout')}<div class="q-full" data-keep="hsession">${kind === 'stub' ? box('Workout', '<p>Marked done. No sets were logged.</p>')
      : DONE.map(([n, sets]) => `<div class="q-box"><button class="q-row head" data-a="open" data-v="${n}"><span><b>${n}</b></span>${IC.next}</button>${sets.map(([w, r, rpe, warm]) => `<p class="q-setline">${w} lb × ${r}${rpe ? ` @ ${rpe}` : ''}${warm ? '<em>warm-up</em>' : ''}</p>`).join('')}</div>`).join('')}</div>`;
  }
  return `${headLine('hback', '', 'History')}<div class="q-full" data-keep="history">${H.empty ? box('History', '<p>No sessions yet. Finish a day and it lands here.</p>')
    : WEEKS.map(([label, rows], w) => box(label, rows.map(([kind, title, detail], i) => `<button class="q-row" data-a="session" data-v="${w}.${i}">${IC[ICONS[kind]]}<span><b>${title}</b><small>${detail}</small></span>${IC.next}</button>`).join(''))).join('') + '<p class="q-sub">History starts cold. Every session lands here and replays into the engine.</p>'}</div>`;
}
add('history', {
  state: () => hi.o, view: () => hi.o.view, reset: hi.reset, html: historyView, shot: () => hi.o.view === 'list' ? 'history' : 'history-lift',
  actions: {
    hback: () => { if (hi.o.view === 'lift') hi.o.view = 'session'; else if (hi.o.view === 'session') hi.o.view = 'list'; else G.go('pullups'); },
    session: v => { const [w, i] = v.split('.').map(Number), row = WEEKS[w][1][i]; if (row[0] === 'run') { G.SCREENS.run.actions.detail(row[3]); G.go('run'); } else Object.assign(hi.o, { view: 'session', session: row }); },
    open: v => Object.assign(hi.o, { view: 'lift', lift: v }), videos: () => G.toast('Opens a YouTube search for the lift.'),
  },
  story: [['Every session, newest first', () => hi.reset()], ['Open a lift day', () => Object.assign(hi.o, { view: 'session', session: WEEKS[0][1][0] })], ['Then one lift', () => Object.assign(hi.o, { view: 'lift', lift: 'Squat' })]],
  jump: { 'List': () => {}, 'One workout': () => Object.assign(hi.o, { view: 'session', session: WEEKS[0][1][0] }), 'Marked done': () => Object.assign(hi.o, { view: 'session', session: WEEKS[1][1][4] }), 'Empty': () => hi.o.empty = true },
});

// ---------- Settings ----------
const WEEKDAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
const CHIMES = ['Default', 'Pips', 'Bell', 'Marimba', 'Rise', 'Bowl', 'Buzzer'];
const PLATES = [[55, 'red'], [45, 'blue'], [35, 'yellow'], [25, 'green'], [10, 'white'], [5, 'charcoal'], [2.5, 'silver'], [1.25, 'silver']];
const GEAR = [['roller', 'Foam roller', 'roller'], ['gun', 'Theragun', 'theragun'], ['bike', 'Bike', 'bike'], ['rower', 'Rower', 'rower'], ['tread', 'Treadmill', 'treadmill']];
const REASONS = [['break', 'On a Break'], ['vacation', 'On Vacation'], ['sick', 'Sick'], ['injured', 'Injured'], ['scheduling', 'Scheduling']];
const SPANS = [['day', 'This day only', ''], ['3', '3 days', 'for 3 days'], ['7', '7 days', 'for 7 days'], ['open', 'Until I say so', 'until you resume']];
const INJURY = ['quads', 'hamstrings', 'glutes', 'calves', 'chest', 'upper back', 'lower back', 'lats', 'front delts', 'side delts', 'rear delts', 'biceps', 'triceps', 'forearms', 'abs'];
const SKINTONES = ['#8C93AD', '#F2D3BC', '#E0AC86', '#C68A5E', '#A56B43', '#7C4A2D', '#4E2E1E'];
const st = state(() => ({
  view: 'hub', sheet: null, status: null, skip: null, days: [true, false, true, false, true, true, false],
  warm: { on: true, soft: true, gun: true, min: 15 }, rest: { auto: true, plates: true, adjust: true, warn: 10, alert: 'Vibrate', ws: 'Default', ss: 'Default' },
  unit: 'lb', bar: 45, ez: 25, five: false, pairs: { 45: 12, 35: 12, 25: 12, 10: 12, 5: 12, 2.5: 12, 1.25: 0 },
  own: { roller: true, gun: true, bike: true, rower: false, tread: false },
  run: { plan: 'None', cues: true, every: 0, autopause: true, outfit: 'Ember', skin: 4, strap: null, regions: false, asking: false },
  theme: 'Light', font: 'Qala Test', calc: 225, toast: null,
}));

const sw = (a, on, label, v = '') => `<button class="q-switch" role="switch" aria-checked="${on}" aria-label="${label}" data-a="${a}" data-v="${v}"><i></i></button>`;
const setting = (label, hint, control) => `<div class="q-set-row"><span><b>${label}</b>${hint ? `<small>${hint}</small>` : ''}</span>${control}</div>`;
const nav = (a, v, label, hint) => `<button class="q-row" data-a="${a}" data-v="${v}"><span><b>${label}</b><small>${hint}</small></span>${IC.next}</button>`;
const seg = (a, options, on, label) => `<div class="q-seg" role="group" aria-label="${label}">${options.map(([v, t]) => `<button data-a="${a}" data-v="${v}" aria-pressed="${String(on) === String(v)}">${t}</button>`).join('')}</div>`;
const stepper = (a, value, label, v = '') => `<div class="q-mini-step" aria-label="${label}"><button data-a="${a}" data-v="${v}:-1" aria-label="Fewer">${IC.minus}</button><b>${value}</b><button data-a="${a}" data-v="${v}:1" aria-label="More">${IC.plus}</button></div>`;
const reasonName = id => REASONS.find(r => r[0] === id)[1];
const everyOptions = S => S.unit === 'kg' ? ['0.5 km', '1 km', '5 min'] : ['0.5 mi', '1 mi', '5 min'];

const PAGES = {
  status: ['Training status', S => S.status ? `${reasonName(S.status.reason)}` : 'Active · training as usual'],
  days: ['Training days', S => { const d = WEEKDAYS.filter((_, i) => S.days[i]); return `${d.length} days a week: ${d.join(', ')}`; }],
  warmup: ['Warm-up', S => S.warm.on ? `${S.warm.min} min${S.warm.soft ? ' · soft tissue' : ''}` : 'Off'],
  rest: ['Rest timer', S => `${S.rest.auto ? 'Automatic' : 'By hand'} · ${S.rest.alert}`],
  units: ['Units', S => S.unit === 'kg' ? 'kg · km · min/km' : 'lb · mi · min/mi'],
  bars: ['Bars and plates', S => `${S.bar} lb bar · EZ ${S.ez} lb`],
  plates: ['Your plates', S => `${Object.values(S.pairs).filter(n => n > 0).length} sizes${S.five ? ' · 55 lb on' : ''}`],
  equipment: ['Equipment you own', S => `${Object.values(S.own).filter(Boolean).length} of 5 owned`],
  running: ['Running', S => S.run.cues ? `Every ${everyOptions(S)[S.run.every]}${S.run.autopause ? ' · auto-pause on' : ''}` : 'Cues off'],
  appearance: ['Appearance', S => `${S.theme} · ${S.font}`],
  about: ['About', () => 'Map credits'],
};
const GROUPS = [['Training', ['status', 'days', 'warmup', 'rest']], ['Gym & gear', ['units', 'bars', 'plates', 'equipment']], ['Running & app', ['running', 'appearance', 'about']]];

const BODY = {
  status: S => box('Training status', S.status
    ? `${setting(`${reasonName(S.status.reason)}.`, effect(S.status), '')}<div class="q-two"><button class="q-alt" data-a="change">Change</button><button class="q-go" data-a="active"><span>Set active</span></button></div><p class="q-meta">Back to training</p>`
    : setting('Active.', 'training as usual', ''), link('change', 'Change')),
  days: S => box('Training days', `<p>Lifts land on these days. The rest are rest days.</p><div class="q-week">${WEEKDAYS.map((d, i) => `<button data-a="day" data-v="${i}" aria-pressed="${S.days[i]}">${d}</button>`).join('')}</div>
    <p class="q-meta">${S.days.filter(Boolean).length} days a week · ${WEEKDAYS.filter((_, i) => S.days[i]).join(', ')}</p>`),
  warmup: S => box('Warm-up', setting('Build a warm-up', '', sw('warm', S.warm.on, 'Build a warm-up', 'on')) + setting('Soft tissue', '', sw('warm', S.warm.soft, 'Soft tissue', 'soft'))
    + setting('Prefer Theragun', '', sw('warm', S.warm.gun, 'Prefer Theragun', 'gun')) + setting('Time', '', stepper('warmtime', `${S.warm.min} min`, 'Warm-up time'))),
  rest: S => box('Rest timer', setting('Automatic rest', 'Logging a set opens Rest', sw('rset', S.rest.auto, 'Automatic rest', 'auto'))
    + setting('Show plates', 'On set rows, Rest and the warm-up', sw('rset', S.rest.plates, 'Show plates', 'plates'))
    + setting('Adjust load on grinds', 'A grind lowers the sets still to come, or drops them', sw('rset', S.rest.adjust, 'Adjust load on grinds', 'adjust'))
    + setting('Warning', '', seg('warn', [[0, 'Off'], [10, '10 s'], [15, '15 s'], [30, '30 s']], S.rest.warn, 'Warning'))
    + setting('Alert', '', seg('alert', [['Vibrate', 'Vibrate'], ['Sound', 'Sound'], ['Both', 'Both']], S.rest.alert, 'Alert'))
    + [['ws', 'Warning sound', S.rest.warn ? 'A few seconds before the rest ends' : 'The warning is off'], ['ss', 'Start sound', S.rest.alert === 'Vibrate' ? 'Silent until Alert is Sound or Both' : 'When the rest is over']]
      .map(([k, label, hint]) => `${setting(label, hint, '')}<div class="q-grid4">${CHIMES.map(c => `<button data-a="chime" data-v="${k}:${c}" aria-pressed="${S.rest[k] === c}">${c}</button>`).join('')}</div>`).join('')),
  units: S => box('Units', setting('Weight', '', seg('unit', [['lb', 'lb'], ['kg', 'kg']], S.unit, 'Weight')) + setting('Distance and pace', '', `<em>${S.unit === 'kg' ? 'km · min/km' : 'mi · min/mi'}</em>`)),
  bars: S => box('Bars and plates', setting('Default bar', '', seg('bar', [[45, '45 lb'], [35, '35 lb']], S.bar, 'Default bar')) + setting('EZ bar', '', stepper('ez', `${num(S.ez)} lb`, 'EZ bar')) + setting('Collars', '', '<em>0 lb</em>')
    + (S.unit === 'kg' ? '<p class="q-meta">Bars and plates are in pounds. Plate hints are off while the unit is kg.</p>' : ''), link('calc', 'Calculator')),
  plates: S => box('Your plates', PLATES.map(([w, c]) => {
    const face = `<img src="plates/face_${w}_${c}.webp" alt="" width="34" height="34">`;
    if (w === 55) return `<div class="q-set-row">${face}<span><b>55 lb</b></span><em>${S.five ? 'on' : 'off for now'}</em>${sw('five', S.five, 'Use 55 lb plates')}</div>`;
    const n = S.pairs[w];
    return `<div class="q-set-row">${face}<span><b>${w} lb</b></span>${stepper('pairs', n > 12 ? 'plenty' : `${n} pairs`, `${w} pound pairs`, w)}</div>`;
  }).join('')),
  equipment: S => box('Equipment you own', GEAR.map(([k, label, img]) => `<div class="q-set-row"><img class="gear" src="assets/gear/gear_${img}.webp" alt=""><span><b>${label}</b></span>${sw('own', S.own[k], label, k)}</div>`).join('')),
  running: S => box('Running', nav('runplan', '', 'Run plan', S.run.plan)
    + setting('Audio cues', 'Speaks distance, time and pace', sw('run', S.run.cues, 'Audio cues', 'cues'))
    + setting('Cue every', '', seg('every', everyOptions(S).map((t, i) => [i, t]), S.run.every, 'Cue every'))
    + setting('Auto-pause', 'Pauses the clock when you stop', sw('run', S.run.autopause, 'Auto-pause', 'autopause'))
    + setting('Runner', 'You on the run map', '<i class="runner small" aria-hidden="true"></i>')
    + `<div class="q-grid4">${['Ember', 'Dune', 'Night', 'Tide'].map(o => `<button data-a="outfit" data-v="${o}" aria-pressed="${S.run.outfit === o}">${o}</button>`).join('')}</div>
      <div class="q-swatches">${SKINTONES.map((c, i) => `<button data-a="skin" data-v="${i}" aria-pressed="${S.run.skin === i}" aria-label="${['Stone', 'Porcelain', 'Light', 'Medium', 'Tan', 'Brown', 'Deep'][i]} skin" style="background:${c}"></button>`).join('')}</div>`
    + setting('Heart-rate strap', '', `<em>${S.run.strap || 'None'}</em>${link('strap', S.run.strap ? 'Change' : 'Pick')}`)
    + setting('Offline map', S.run.regions ? 'Downloaded for 1 area' : 'Not downloaded', link('getmap', 'Get for here'))
    + (S.run.regions ? setting('Around you', '38 MB', S.run.asking ? `<em>Remove this map?</em>${link('dropmap', 'Yes')}` : link('askmap', 'Remove')) : '')),
  appearance: S => box('Appearance', setting('Theme', '', seg('theme', [['Light', 'Light'], ['Dark', 'Dark'], ['System', 'System']], S.theme, 'Theme'))
    + setting('Title font', '', seg('font', [['Qala Test', 'Qala Test'], ['Faustina', 'Faustina']], S.font, 'Title font'))
    + `<p class="q-sample" style="font-family:'${S.font === 'Faustina' ? 'Faustina' : 'QalaTest'}'">Lower A · 245 × 4</p>`),
  about: () => box('Map', nav('open', 'openstreetmap.org', 'OpenStreetMap', 'Map data © OpenStreetMap contributors, ODbL') + nav('open', 'protomaps.com', 'Protomaps', 'Basemap tiles')),
};

// What a skip does, in the app's words.
function effect(k) {
  const span = SPANS.find(s => s[0] === k.span);
  if (k.reason === 'injured') return `${k.muscle ? `Direct ${k.muscle} work` : 'Direct work for the muscle you pick'} is paused ${span[2] || 'today'}, and lifts using it drop to half volume.`;
  if (k.reason === 'vacation' && k.vacationWorkout) return `Your main plan pushes back ${span[2] || 'today'} so you don't miss any sessions. Bodyweight workouts are on demand whenever you want to train.`;
  return k.span === 'day' ? "Today's workout is skipped." : k.span === 'open' ? 'Workouts are skipped until you resume.' : `Workouts are skipped ${span[2]}.`;
}

function sheetFor(S) {
  if (!S.sheet) return '';
  let title, body, foot = '<button class="q-alt" data-a="close">Close</button>';
  if (S.sheet === 'skip') {
    const k = S.skip;
    title = 'Skip today';
    body = `<div class="q-grid2">${REASONS.map(([id, label]) => `<button data-a="reason" data-v="${id}" aria-pressed="${k.reason === id}">${label}</button>`).join('')}</div>
      ${k.reason === 'injured' ? `<p class="q-meta">Which muscle?</p><div class="q-grid3">${INJURY.map(m => `<button data-a="muscle" data-v="${m}" aria-pressed="${k.muscle === m}">${m}</button>`).join('')}</div>` : ''}
      ${k.reason === 'vacation' ? setting('Bodyweight workout while away', 'Zero-equipment Full Body A/B/C on demand', sw('vacwork', k.vacationWorkout, 'Bodyweight workout while away')) : ''}
      <p class="q-happens"><b>What happens.</b> ${effect(k)}</p>
      <p class="q-meta">How long?</p><div class="q-grid4">${SPANS.map(([id, label]) => `<button data-a="span" data-v="${id}" aria-pressed="${k.span === id}">${label}</button>`).join('')}</div>
      ${k.noting ? `<input class="q-search" data-field="note" value="${esc(S.note || '')}" placeholder="e.g. left knee, flights Tuesday" aria-label="Note, optional">` : '<button class="q-link" data-a="noting">Add a note</button>'}`;
    foot = `<button class="q-go" data-a="doskip" ${k.reason === 'injured' && !k.muscle ? 'disabled' : ''}><span>Skip today</span></button><button class="q-alt" data-a="close">Keep training</button>`;
  } else if (S.sheet === 'calc') {
    const side = perSide(S.calc);
    title = 'Calculator';
    body = `<div class="q-mini-step big"><button data-a="calcw" data-v="-1" aria-label="Less weight">${IC.minus}</button><b>${num(S.calc)} lb</b><button data-a="calcw" data-v="1" aria-label="More weight">${IC.plus}</button></div>
      <div class="q-sleeve">${G.bar(S.calc, 300)}</div><p class="q-per">${side.length ? `per side ${side.map(num).join(' · ')}` : 'empty bar'}</p>`;
  } else if (S.sheet === 'strap') {
    title = 'Heart-rate strap';
    body = `<p>Pick yours.</p><div class="q-opts">${['Polar H10', 'Wahoo TICKR'].map(n => `<button class="q-opt" data-a="pickstrap" data-v="${n}" aria-pressed="${S.run.strap === n}">${n}</button>`).join('')}</div>`;
    foot = '<button class="q-alt" data-a="pickstrap" data-v="">No strap</button>';
  } else {
    title = 'Run plan';
    body = `<div class="q-opts">${['None', 'Couch to 5K', '10K builder'].map(n => `<button class="q-opt" data-a="pickrun" data-v="${n}" aria-pressed="${S.run.plan === n}">${n}</button>`).join('')}</div>`;
  }
  return `<div class="q-scrim" data-a="close"></div><div class="q-sheet" role="dialog" aria-label="${title}"><h5>${title}</h5><div class="q-sheetbody" data-keep="ssheet">${body}</div><div class="q-sfoot">${foot}</div></div>`;
}

function settingsView() {
  const S = st.o;
  const inner = S.view === 'hub' ? GROUPS.map(([g, keys]) => box(g, keys.map(k => nav('page', k, PAGES[k][0], PAGES[k][1](S))).join(''))).join('') : BODY[S.view](S);
  return `${headLine('sback', S.view === 'hub' ? '' : 'Settings', S.view === 'hub' ? 'Settings' : PAGES[S.view][0])}<div class="q-full q-settings" data-keep="${S.view}">${inner}</div>${sheetFor(S)}`;
}
const step = v => { const [k, d] = v.split(':'); return [k, +d]; };
const openSkip = () => { const S = st.o; S.skip = S.status ? { ...S.status } : { reason: 'break', span: 'day', muscle: null, vacationWorkout: false, noting: false }; S.sheet = 'skip'; };
add('settings', {
  state: () => st.o, view: () => st.o.view, reset: st.reset, html: settingsView, shot: () => st.o.sheet === 'skip' ? 'set-skip' : `set-${st.o.view}`,
  actions: {
    sback: () => { if (st.o.view === 'hub') G.go('pullups'); else st.o.view = 'hub'; }, page: v => st.o.view = v, close: () => st.o.sheet = null,
    change: openSkip, active: () => { st.o.status = null; G.toast('Back to training.'); },
    reason: v => { const k = st.o.skip; k.reason = v; if (v !== 'injured') k.muscle = null; if (v !== 'vacation') k.vacationWorkout = false; },
    muscle: v => st.o.skip.muscle = v, span: v => st.o.skip.span = v, noting: () => st.o.skip.noting = true, vacwork: () => st.o.skip.vacationWorkout = !st.o.skip.vacationWorkout,
    doskip: () => { st.o.status = st.o.skip; st.o.sheet = null; },
    day: v => { const d = st.o.days; if (d[v] && d.filter(Boolean).length === 1) G.toast('Keep at least one training day.'); else d[v] = !d[v]; },
    warm: k => st.o.warm[k] = !st.o.warm[k], warmtime: v => st.o.warm.min = clamp(st.o.warm.min + 5 * step(v)[1], 5, 30),
    rset: k => st.o.rest[k] = !st.o.rest[k], warn: v => st.o.rest.warn = +v, alert: v => st.o.rest.alert = v,
    chime: v => { const [k, c] = v.split(':'); st.o.rest[k] = c; G.toast(`Plays ${c}.`); },
    unit: v => st.o.unit = v, bar: v => st.o.bar = +v, ez: v => st.o.ez = clamp(st.o.ez + 2.5 * step(v)[1], 10, 45), calc: () => st.o.sheet = 'calc',
    calcw: v => st.o.calc = clamp(st.o.calc + 5 * v, 45, 600),
    five: () => st.o.five = !st.o.five,
    pairs: v => { const [w, d] = step(v), n = st.o.pairs[w]; st.o.pairs[w] = clamp((n > 12 ? 13 : n) + d, 0, 13); },
    own: k => st.o.own[k] = !st.o.own[k],
    run: k => st.o.run[k] = !st.o.run[k], every: v => st.o.run.every = +v, outfit: v => st.o.run.outfit = v, skin: v => st.o.run.skin = +v,
    runplan: () => st.o.sheet = 'runplan', pickrun: v => { st.o.run.plan = v; st.o.sheet = null; },
    strap: () => st.o.sheet = 'strap', pickstrap: v => { st.o.run.strap = v || null; st.o.sheet = null; },
    getmap: () => { st.o.run.regions = true; st.o.run.asking = false; G.toast('Map downloaded for around you.'); }, askmap: () => st.o.run.asking = true, dropmap: () => { st.o.run.regions = false; st.o.run.asking = false; },
    theme: v => { st.o.theme = v; G.toast(`Switches the app to ${v.toLowerCase()}.`); }, font: v => st.o.font = v,
    open: v => G.toast(`Opens ${v} in the browser.`),
  },
  story: [
    ['Everything in three groups', () => st.reset()], ['Training days', () => st.o.view = 'days'], ['Rest timer', () => st.o.view = 'rest'],
    ['Your plates', () => st.o.view = 'plates'], ['Your equipment, rendered', () => st.o.view = 'equipment'], ['Running', () => st.o.view = 'running'],
    ['Skip a day, or say why you are out', () => { st.o.view = 'status'; openSkip(); }],
  ],
  jump: {
    'All settings': () => {}, ...Object.fromEntries(Object.entries(PAGES).map(([k, [label]]) => [label, () => st.o.view = k])),
    'Skip sheet': () => { st.o.view = 'status'; openSkip(); }, 'Calculator': () => Object.assign(st.o, { view: 'bars', sheet: 'calc' }),
  },
});

Object.assign(G, { graph, scrub, place, record, strength, rack });
})();
