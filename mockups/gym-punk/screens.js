// Gym-punk Workout and Plan, function for function with the app. Data is made up; behaviour follows
// WorkoutModel/ExercisePage/RestScreen/PlanScreen. Uses face(), drawBar(), SPR, clamp() from app.js.
(() => {
const el = id => document.getElementById(id);
const G = () => window.GP;
const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const i24 = d => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;
const IC = {
  back: i24('<path d="m15 18-6-6 6-6"/>'), next: i24('<path d="m9 18 6-6-6-6"/>'), down: i24('<path d="m6 9 6 6 6-6"/>'),
  heart: i24('<path d="M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.500 4-3 5.500l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.500-1.500-3-3.200-3-5.500"/><path d="M3.220 13H9.500l.500-1 2 4.500 2-7 1.500 3.500h5.270"/>'),
  grid: i24('<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/>'),
  check: i24('<path d="M20 6 9 17l-5-5"/>'),
  info: i24('<circle cx="12" cy="12" r="10"/><path d="M12 16v-4M12 8h.01"/>'),
  swap: i24('<path d="M8 3 4 7l4 4M4 7h16M16 21l4-4-4-4M20 17H4"/>'),
  minus: i24('<path d="M5 12h14"/>'), plus: i24('<path d="M12 5v14M5 12h14"/>'),
  glass: i24('<path d="M5 22h14M5 2h14M17 22v-4.2a2 2 0 0 0-.6-1.4L12 12l-4.4 4.4a2 2 0 0 0-.6 1.4V22M7 2v4.2a2 2 0 0 0 .6 1.4L12 12l4.4-4.4a2 2 0 0 0 .6-1.4V2"/>'),
  warn: i24('<path d="m21.7 18-8-14a2 2 0 0 0-3.5 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.7-3M12 9v4M12 17h.01"/>'),
  lift: i24('<path d="M14.4 14.4 9.6 9.6M18.7 21.5a2 2 0 1 1-2.8-2.8l-1.8 1.7a2 2 0 1 1-2.8-2.8l6.4-6.4a2 2 0 1 1 2.8 2.8l-1.8 1.8a2 2 0 1 1 2.8 2.8zM2.5 21.5l1.4-1.4M20.1 3.9l1.4-1.4M5.3 8.1a2 2 0 1 1 2.8-2.8l1.8-1.8a2 2 0 1 1 2.8 2.8l-6.4 6.4a2 2 0 1 1-2.8-2.8l1.8 1.8"/>'),
  run: i24('<circle cx="13.5" cy="4" r="1.5"/><path d="m7 21 3-5-1-4 3-3 3 3h3M10 9 7 10l-1 3M13 14l2 2v5"/>'),
  bed: i24('<path d="M2 4v16M2 8h18a2 2 0 0 1 2 2v10M2 17h20M6 8v9"/>'),
  play: i24('<path d="m6 3 14 9-14 9z"/>'), skip: i24('<circle cx="12" cy="12" r="9"/><path d="m5.6 5.6 12.8 12.8"/>'),
};

// ---------- plates ----------
const BAR = 45;
function perSide(w) {
  let left = (w - BAR) / 2; const out = [];
  for (const p of [45, 35, 25, 10, 5, 2.5]) while (left >= p - 1e-9 && (p !== 35 || left < 45)) { out.push(p); left -= p; }
  return out;
}
const num = x => String(Math.round(x * 10) / 10);
const sideText = w => { const s = perSide(w); return s.length ? `per side ${s.map(num).join(' · ')}` : 'empty bar'; };
const bar = (w, width = 240) => `<canvas class="q-bar" width="${width}" height="96" data-side="${perSide(w).join(',')}" aria-label="${sideText(w)}"></canvas>`;
const faceRow = (w, px) => `<span class="faces">${perSide(w).map(p => face(p, Math.round(px * (p < 10 ? .72 : 1)))).join('')}</span>`;

// ---------- the lifts ----------
const set = (w, r) => ({ w, r, target: w, targetR: r, rpe: null, done: false, pain: false, low: false, skipped: false });
const e1rm = (w, r) => Math.round(w * (1 + r / 30));
// Top of the rep range and the jump it earns, from the plan file.
const RULE = { 'Squat': [8, 10], 'Romanian Deadlift': [10, 10], 'Belt Squat': [12, 10], 'Leg Curl': [14, 5], 'Standing Calf Raise': [15, 5] };
const nextW = x => { const r = RULE[x.name]; return x.sets[0].w + (r && x.sets.every(s => s.done && s.r >= r[0]) ? r[1] : 0); };
const moved = () => S.ex.reduce((a, x) => a + x.sets.reduce((b, s) => b + (s.done ? s.w * s.r : 0), 0), 0);
const lift = (name, o) => ({ name, barbell: false, superset: null, ramps: [], rampMode: !!o.ramps, pick: null, sel: 0, past: [], swappedFrom: null, added: false, listed: false, ...o,
  sets: Array.from({ length: o.n }, () => set(o.w, o.r)), best: e1rm((o.last && o.last[0]) || o.w, parseInt(o.last && o.last[1], 10) || o.r), ramps: (o.ramps || []).map(([w, r, rest]) => ({ w, r, rest, done: false })) });
const SESSIONS = {
  AM: () => [
    lift('Squat', { eq: 'Barbell', barbell: true, n: 4, w: 245, r: 6, rest: 180, last: [235, '8 8 8 8'], past: [215, 225, 235], ramps: [[95, 5, 45], [135, 3, 60], [185, 2, 90]] }),
    lift('Romanian Deadlift', { eq: 'Barbell', barbell: true, n: 4, w: 205, r: 8, rest: 150, last: [195, '10 10 10 10'], past: [175, 185, 195], ramps: [[95, 5, 45], [135, 3, 60], [165, 2, 90]] }),
  ],
  PM: () => [
    lift('Belt Squat', { eq: 'Machine', n: 3, w: 140, r: 10, rest: 120, last: [140, '11 11 10'], past: [120, 130, 140], ramps: [[70, 8, 45], [105, 4, 60]] }),
    lift('Leg Curl', { eq: 'Machine', superset: 'A', n: 3, w: 90, r: 12, rest: 60, last: [85, '14 14 14'], past: [75, 80, 85] }),
    lift('Standing Calf Raise', { eq: 'Dumbbell', superset: 'A', n: 3, w: 50, r: 12, rest: 60, last: [50, '13 13 12'], past: [50] }),
  ],
};
const ABOUT = {
  'Squat': [['Quadriceps', 'Gluteus Maximus'], ['Adductor Magnus', 'Erector Spinae'], 'Bar across your upper back, feet about shoulder width. Sit down between your hips until your thighs pass parallel, knees over toes, then drive up through the middle of your feet.'],
  'Romanian Deadlift': [['Gluteus Maximus', 'Hamstrings'], ['Adductor Magnus', 'Erector Spinae'], 'Soft knees. Push your hips straight back and slide the bar down your legs until you feel a stretch behind your thighs, then drive your hips forward and stand tall. Keep your back flat.'],
  'Belt Squat': [['Quadriceps'], ['Gluteus Maximus'], 'The load hangs from your hips, so your back stays out of it. Squat as deep as the platform lets you.'],
  'Leg Curl': [['Hamstrings'], ['Gastrocnemius'], 'Pad just above your heels. Curl all the way, then take the weight back slowly.'],
  'Standing Calf Raise': [['Gastrocnemius'], ['Soleus'], 'Full stretch at the bottom, a pause, then up onto the balls of your feet.'],
};
const CATALOG = ['Front Squat', 'Hack Squat', 'Box Squat', 'Leg Press', 'Belt Squat', 'Goblet Squat', 'Bulgarian Split Squat', 'Deficit Deadlift', 'Stiff Leg Deadlift', 'Good Morning', 'Hip Thrust', 'Leg Extension', 'Seated Leg Curl', 'Seated Calf Raise', 'Lunge'];
const EQUIP = ['Barbell', 'Dumbbell', 'Machine', 'Smith'];

// ---------- workout state ----------
let S;
function fresh(session = 'AM', skin = S && S.skin) {
  return { skin: skin || 'fight', session, started: Date.now() - 724000, ex: SESSIONS[session](), cur: 0, rest: null, view: 'workout', sheet: null, info: 0,
    swap: { q: '', pick: null, eq: 'Barbell', step: 0, w: 135 }, add: { q: '', pick: null, sets: 3, reps: 10 }, handoff: null, toast: null, saved: null,
    auto: S ? S.auto : true, typing: null, note: null, finished: false, poured: new Set() };
}
const X = () => S.ex[S.cur];
const openSet = s => !s.done && !s.skipped;
const doneN = x => x.sets.filter(s => s.done).length;
const setN = x => x.sets.filter(s => !s.skipped).length;
const complete = x => setN(x) > 0 && x.sets.every(s => s.done || s.skipped);
const total = () => S.ex.reduce((a, x) => a + setN(x), 0);
const logged = () => S.ex.reduce((a, x) => a + doneN(x), 0);
const rampOpen = x => !x.rampMode ? null : (x.pick !== null && x.ramps[x.pick] && !x.ramps[x.pick].done ? x.pick : (i => i < 0 ? null : i)(x.ramps.findIndex(r => !r.done)));
const partners = i => { const g = S.ex[i].superset; if (!g) return []; const m = S.ex.map((x, k) => [x, k]).filter(([x]) => x.superset === g).map(([, k]) => k); const at = m.indexOf(i); return m.slice(1).map((_, k) => m[(at + k + 1) % m.length]); };
function nextOpen(e, s) {
  for (const p of partners(e)) { const k = S.ex[p].sets.findIndex(openSet); if (k >= 0) return [p, k]; }
  const h = S.ex[e].sets;
  let k = h.findIndex((t, j) => j > s && openSet(t)); if (k < 0) k = h.findIndex(openSet); if (k >= 0) return [e, k];
  for (let step = 1; step < S.ex.length; step++) { const j = (e + step) % S.ex.length, o = S.ex[j].sets.findIndex(openSet); if (o >= 0) return [j, o]; }
  return null;
}
const clock = s => `${Math.floor(s / 60)}:${String(Math.max(0, s % 60)).padStart(2, '0')}`;
const elapsed = () => clock(Math.floor((Date.now() - S.started) / 1000));
const left = () => S.rest ? Math.max(0, Math.ceil((S.rest.at + S.rest.sec * 1000 - Date.now()) / 1000)) : 0;

function logLabel() {
  const x = X(), r = rampOpen(x);
  if (r !== null) return `Log warm-up set ${r + 1}`;
  const s = x.sets[x.sel];
  if (logged() === total() && s.done) return 'Finish workout';
  if (s.done) return `Save set ${x.sel + 1}`;
  if (x.superset) {
    s.done = true; const to = nextOpen(S.cur, x.sel); const round = to && inRound(S.cur, to); s.done = false;
    if (round) return `Log · then ${S.ex[to[0]].name}`;
  }
  return `Log set ${x.sel + 1}`;
}
const inRound = (from, to) => to[0] !== from && partners(from).includes(to[0]) && doneN(S.ex[from]) > doneN(S.ex[to[0]]);

function startRest(sec, rows, next, what, ramp) {
  S.rest = { at: Date.now(), sec, rows, next, what, ramp };
}
function tickRamp(i) {
  const x = X(), r = x.ramps[i];
  r.done = !r.done;
  if (r.done) startRest(r.rest, [['Warm-up rest', r.rest]], [S.cur, x.sel], { name: x.name, n: i + 1, warm: true, line: `${r.w} lb × ${r.r}` }, true);
  if (x.pick === i) x.pick = null;
  x.rampMode = x.ramps.some(t => !t.done);
}
function log() {
  const x = X(), r = rampOpen(x);
  if (r !== null) { tickRamp(r); if (S.auto) S.view = 'rest'; return; }
  const s = x.sets[x.sel];
  if (logged() === total() && s.done) { S.sheet = 'finish'; return; }
  if (s.done) { S.saved = [S.cur, x.sel]; x.sel = Math.max(0, x.sets.findIndex(openSet)); later(1200, () => { S.saved = null; render(); }); return; }
  s.done = true; s.grind = (s.rpe || 0) >= 9.5 || s.r < s.targetR;
  const est = e1rm(s.w, s.r);
  S.pr = null;
  if (est > x.best) { S.pr = { name: x.name, est, was: x.best }; s.pr = true; x.best = est; }
  S.note = null;
  const before = x.sets.slice(0, x.sel).filter(t => t.done).pop();
  if (s.grind && before && before.grind) {
    const rest = x.sets.filter(openSet);
    if (rest.length) {
      rest.forEach(t => { t.w = Math.max(BAR, Math.floor(t.w * .95 / 5) * 5); t.low = true; });
      S.note = `Lowered ${rest.length === 1 ? 'the 1 set' : `the ${rest.length} sets`} left by 5% (next: ${rest[0].w} lb), two grinds in a row.`;
    }
  }
  const from = S.cur, at = x.sel, to = nextOpen(from, at);
  if (!to) { S.sheet = 'finish'; return; }
  S.cur = to[0]; S.ex[to[0]].sel = to[1];
  if (inRound(from, to)) {
    S.handoff = `Now · ${S.ex[to[0]].name}`; later(1800, () => { S.handoff = null; render(); });
    return;
  }
  if (!S.auto) return;
  const rows = [["Your plan's rest", x.rest]];
  if (s.rpe >= 9.5) rows.push([`Last set was a grind, RPE ${s.rpe}`, 30]);
  else if (s.r < s.targetR) rows.push([`Reps short of ${s.targetR}`, 30]);
  startRest(rows.reduce((a, b) => a + b[1], 0), rows, to, { name: x.name, n: at + 1, line: `${s.w} lb × ${s.r}${s.rpe ? ` @ ${s.rpe}` : ''}`, round: x.superset ? [at + 1, setN(x)] : null }, false);
  S.view = 'rest';
}
function setWeight(e, k, w) {
  const sets = S.ex[e].sets, old = sets[k].w, nw = clamp(Math.round(w * 10) / 10, 0, 2000);
  sets.forEach((t, j) => { if (j === k) t.w = nw; else if (j > k && openSet(t) && (nw < old ? t.w > nw : nw > old && t.w === old)) t.w = nw; });
}

// ---------- workout views ----------
const statusBar = () => `<div class="q-status"><span>7:04</span><span class="bat"></span></div>`;
const sq = (a, icon, label, cls = '') => `<button class="q-sq ${cls}" data-a="${a}" aria-label="${label}">${IC[icon]}</button>`;
const gymTabs = sel => `<nav class="q-tabs">${[['Today', ICON.sun], ['Plan', ICON.cal], ['Body', ICON.pulse], ['Progress', ICON.up], ['Coach', ICON.chat]]
  .map(([n, ic]) => `<button data-a="tab" data-v="${n}" class="${n === sel ? 'on' : ''}" aria-label="${n}">${ic}${n === sel ? `<b>${n}</b>` : ''}</button>`).join('')}</nav>`;

function rail(hourglass, pick = 'ex') {
  const nodes = S.ex.map((x, i) => {
    const now = i === S.cur, done = complete(x), join = x.superset && S.ex[i + 1] && S.ex[i + 1].superset === x.superset;
    const pour = done && !S.poured.has(i); if (done) S.poured.add(i);
    return `<li class="${now ? 'now' : done ? 'done' : 'later'}${join ? ' join ss-a' : x.superset ? ' ss-b' : ''}${done ? ' filled' : ''}${pour ? ' pour' : ''}">
      <button data-a="${pick}" data-v="${i}" aria-label="${x.name}, ${doneN(x)} of ${setN(x)} sets done"><i>${hourglass && now ? IC.glass : done ? IC.check : i + 1}</i>${now || done ? (x.superset ? `<span class="ssn">${x.name}</span>` : '') : `<span>${x.name}</span>`}</button></li>`;
  }).join('');
  return `<ol class="q-rail" data-drag="rail"><li class="done filled wu"><button data-a="warmup" aria-label="Warm-up, open it"><i>${IC.check}</i></button></li>${nodes}</ol>`;
}

function weightHero(w, x, act, { fixed = false, barW = 240, note } = {}) {
  const typing = S.typing === act;
  return `<div class="q-wrow">
      <button class="q-step" data-a="${act}" data-v="-1" aria-label="Less weight" ${fixed ? 'disabled' : ''}>${IC.minus}</button>
      ${typing ? `<input class="q-type" data-commit="${act}" inputmode="decimal" value="${num(w)}" aria-label="Weight, type a number" maxlength="6">`
        : `<button class="q-fig" data-a="type" data-v="${act}" aria-label="Weight ${num(w)} pounds, tap to type"><b>${num(w)}</b><small>lb</small></button>`}
      <button class="q-step" data-a="${act}" data-v="1" aria-label="More weight">${IC.plus}</button>
    </div>
    ${x.barbell ? `<div class="q-sleeve">${bar(w, barW)}</div><p class="q-per">${note || sideText(w)}</p>` : ''}`;
}

function ramp(x) {
  if (!x.ramps.length) return '';
  const r = rampOpen(x), ticked = x.ramps.filter(t => t.done).length;
  if (r === null && !x.listed) return `<button class="q-ramp folded" data-a="unfold">${IC.next}<b>Warm-up sets</b><small>${ticked} of ${x.ramps.length} ticked</small></button>`;
  return `<div class="q-ramp"><header><b>Warm-up · ${r !== null ? `${r + 1} of ${x.ramps.length}` : `${ticked} of ${x.ramps.length} ticked`}</b>
      ${r !== null ? '<button data-a="skipramp">Skip</button>' : `<button data-a="fold" aria-label="Fold the warm-up sets">${IC.down}</button>`}</header>
    ${x.ramps.map((t, i) => `<div class="q-rr${t.done ? ' done' : ''}${i === r ? ' open' : ''}">
      <div class="line"><button class="chk" data-a="tick" data-v="${i}" role="checkbox" aria-checked="${t.done}" aria-label="Warm-up set ${i + 1}">${t.done ? IC.check : ''}</button>
        <button class="lbl" data-a="pickramp" data-v="${i}"><b>W${i + 1} ${i === r ? `· ${t.r} reps` : `${num(t.w)} lb × ${t.r}`}</b>${i !== r && x.barbell ? faceRow(t.w, 16) : ''}<small>rest ${clock(t.rest)}</small></button></div>
      ${i === r ? weightHero(t.w, x, 'rampw', { barW: 220 }) : ''}</div>`).join('')}</div>`;
}

function repsRpe(s, x) {
  const means = { 10: 'no reps left', 9.5: 'maybe one more rep', 9: 'one in the tank', 8.5: 'one or two in the tank', 8: 'two in the tank', 7.5: 'two or three in the tank', 7: 'three in the tank' };
  return `<div class="q-edit">
    ${RULE[x.name] ? `<p class="q-target">Reps per set for next weight increase: <b>${RULE[x.name][0]}</b></p>` : ''}
    <div class="reps"><span>Reps</span><button data-a="reps" data-v="-1" aria-label="Fewer reps">${IC.minus}</button><b>${s.r}</b><button data-a="reps" data-v="1" aria-label="More reps">${IC.plus}</button></div>
    <p>${s.rpe ? `RPE ${s.rpe} · ${means[s.rpe]}` : 'RPE · optional'}</p>
    <div class="rpe" role="group" aria-label="RPE">${[7, 7.5, 8, 8.5, 9, 9.5, 10].map(v => `<button data-a="rpe" data-v="${v}" aria-pressed="${s.rpe === v}">${v}</button>`).join('')}</div></div>`;
}

function setList(x, e) {
  const r = rampOpen(x);
  return `<div class="q-sets">${x.sets.map((s, i) => {
    const open = i === x.sel && r === null && !s.skipped;
    const lifted = `${num(s.w)} × ${s.r}`, target = `${num(s.done ? s.target : s.w)} lb × ${s.targetR}`;
    return `<div class="q-set${open ? ' open' : ''}${s.done ? ' done' : ''}${s.skipped ? ' skip' : ''}">
      <div class="line"><button class="row" data-a="set" data-v="${i}"><i>${s.done ? IC.check : i + 1}</i>
        <span><b>Set ${i + 1} · ${s.done ? lifted + (s.rpe ? ` @ ${s.rpe}` : '') : target}</b>
        ${s.done && (s.w !== s.target || s.r !== s.targetR) ? `<small>target ${num(s.target)} lb × ${s.targetR}</small>` : ''}${s.low && !s.done ? '<small class="hot">lowered after a grind</small>' : ''}</span>
        ${S.saved && S.saved[0] === e && S.saved[1] === i ? '<em>Saved</em>' : ''}${s.pr && s.done ? '<strong class="q-stamp x-new">New best</strong>' : ''}</button>
        ${open ? `<button class="pain" data-a="pain" role="switch" aria-checked="${s.pain}" aria-label="Joint pain on this set">${IC.warn}</button>` : ''}</div>
      ${!S.auto && s.done ? `<button class="q-mini" data-a="manualrest" data-v="${i}">${IC.glass} Rest</button>` : ''}
      ${open ? repsRpe(s, x) : ''}</div>`;
  }).join('')}</div>`;
}

function workoutView() {
  const e = S.cur, x = X(), s = x.sets[x.sel], r = rampOpen(x), ps = partners(e);
  const delta = x.w - x.last[0];
  const bars = x.past.length > 1 ? [...x.past, x.sets[0].w] : [];
  const lo = Math.min(...bars), span = Math.max(...bars) - lo || 1;
  const members = ps.length ? [e, ...ps].sort((a, b) => a - b) : [];
  return `${statusBar()}
  <div class="q-head">${sq('back', 'back', 'Back')}<div class="q-clock"><small>Legs A ${S.session}<span class="x-new">${moved() ? ` · ${moved().toLocaleString('en-US')} lb` : ''}</span></small><b><span data-elapsed>${elapsed()}</span> in</b></div>
    ${sq('warmup', 'heart', 'Warm-up')}${sq('all', 'grid', 'All exercises')}${sq('finishask', 'check', 'Finish workout')}</div>
  <div class="q-body">${rail(false)}
    <div class="q-page" data-drag="page">
      ${x.superset ? `<p class="q-kicker">Superset · round ${x.sel + 1} of ${setN(x)}</p>` : ''}
      <div class="q-namerow"><h4 class="${x.name.length > 12 ? 'long' : ''}">${x.name}</h4>
        ${S.rest && left() > 0 ? `<button class="q-pill" data-a="pill" aria-label="Open the rest">${IC.glass}<b data-left>${clock(left())}</b></button>` : ''}</div>
      <div class="q-tools">${sq('info', 'info', `About ${x.name}`)}${doneN(x) === 0 ? sq('swapask', 'swap', `Swap ${x.name}`) : ''}
        ${x.swappedFrom ? `<span>for ${x.swappedFrom}</span>` : ''}
        ${members.length ? `<span class="q-ss">${members.map(m => m === e ? `<b>${S.ex[m].name}</b>` : `<button data-a="ex" data-v="${m}">${S.ex[m].name}</button>`).join(' ⇄ ')}</span>` : ''}</div>
      ${r === null ? `<div class="q-hero">
        <div class="q-last">${x.past.length ? `<span>Last time ${x.last[0]} lb: ${x.last[1]}</span><em>${delta > 0 ? `+${delta}` : delta < 0 ? delta : 'same'}</em>` : '<span>First time on this lift</span>'}</div>
        ${bars.length ? `<div class="q-stair" aria-label="The last sessions and today">${bars.map(h => `<i style="height:${Math.round(12 + 30 * (h - lo) / span)}px"><span>${num(h)}</span></i>`).join('')}</div>` : '<span></span>'}
        ${s.skipped ? '' : weightHero(s.w, x, 'w')}</div>` : ''}
      <div class="q-scroll" data-keep="sets">${ramp(x)}${setList(x, e)}</div>
    </div></div>
  <div class="q-foot">${S.handoff ? `<p>${S.handoff}</p>` : ''}<button class="q-go${logLabel().length > 20 ? ' long' : ''}" data-a="log">${IC.check}<span>${logLabel()}</span></button></div>`;
}

function restView() {
  const R = S.rest, [e, k] = R.next, x = S.ex[e], s = x.sets[k];
  const other = R.what.name !== x.name;
  const prev = k > 0 ? x.sets[k - 1].w : null;
  let change = '';
  if (x.barbell && !R.ramp && prev !== null && !other) {
    const a = perSide(prev), b = perSide(s.w), rm = [...a], add = [];
    b.forEach(p => { const at = rm.indexOf(p); if (at >= 0) rm.splice(at, 1); else add.push(p); });
    change = !rm.length && !add.length ? 'Same as last set' : [rm.length ? `Take off ${rm.map(num).join(', ')}` : '', add.length ? `${rm.length ? 'add' : 'Add'} ${add.map(num).join(', ')}` : ''].filter(Boolean).join(', ') + ' each side';
  }
  const added = R.sec - R.rows.reduce((a, b) => a + b[1], 0);
  return `${statusBar()}
  <div class="q-head">${sq('restback', 'back', 'Back')}<div class="q-clock"><small>${R.what.name} · ${R.what.warm ? 'warm-up set' : 'set'} ${R.what.n} ${R.what.warm ? 'done' : 'logged'}</small><b>Rest</b></div>${sq('all', 'grid', 'All exercises')}</div>
  <div class="q-body">${rail(true, 'restex')}
    <div class="q-page"><div class="q-scroll" data-keep="rest">
      <p class="q-logged">${R.what.line}</p>
      <div class="q-count" data-left role="timer">${clock(left())}</div>
      <p class="q-of">of ${clock(R.sec)}</p>
      <div class="q-segs" data-segs>${Array.from({ length: 24 }, (_, i) => `<i class="${i < Math.ceil(24 * left() / R.sec) ? 'on' : ''}"></i>`).join('')}</div>
      ${R.what.round ? `<p class="q-kicker">Round ${R.what.round[0]} of ${R.what.round[1]} done</p>` : ''}
      <div class="q-box next"><header><span>Next · ${other ? x.name : `set ${k + 1}`}</span><b>${R.ramp ? `${num(s.w)} lb × ${s.r}` : `${s.r} reps`}</b></header>
        ${other ? `<p>Set ${k + 1} of ${setN(x)}</p>` : ''}
        ${R.ramp ? (x.barbell ? `<div class="q-sleeve">${bar(s.w)}</div><p class="q-per">${sideText(s.w)}</p>` : '') : weightHero(s.w, x, 'restw', {})}
        ${change ? `<p class="q-change">${change}</p>` : ''}</div>
      ${S.note ? `<div class="q-box"><header><span>Load adjusted</span></header><p>${S.note}</p></div>` : ''}
      ${S.pr && !R.ramp ? `<div class="q-box q-pr x-new"><strong class="q-stamp">New best</strong><p>${S.pr.name}: estimated one-rep max ${S.pr.est} lb, up from ${S.pr.was}.</p></div>` : ''}
      <div class="q-box ledger"><header><span>Why ${clock(R.sec)}</span></header>
        ${R.rows.map(([l, v], i) => `<div><span>${l}</span><b>${i ? '+' : ''}${clock(v)}</b></div>`).join('')}
        ${added ? `<div><span>Time you added</span><b>+${clock(added)}</b></div>` : ''}
        <div class="sum"><span>Rest</span><b>${clock(R.sec)}</b></div></div>
    </div></div></div>
  <div class="q-foot two"><button class="q-alt" data-a="plus30">+30 s</button><button class="q-go" data-a="ready"><span>Ready early</span></button></div>`;
}

const headLine = (back, small, title) => `${statusBar()}<div class="q-head">${sq(back, 'back', 'Back')}<div class="q-clock">${small ? `<small>${small}</small>` : ''}<b>${title}</b></div></div>`;

function allView() {
  return `${headLine('toworkout', `Berkley's Exciting Lift · Legs A ${S.session}`, 'All exercises')}
  <div class="q-full" data-keep="all">
    <p class="q-sub">Legs A ${S.session} · ${S.ex.length} exercises · ${logged()} of ${total()} sets</p>
    <div class="q-cards">${S.ex.map((x, i) => `<button class="q-box${i === S.cur ? ' cur' : ''}" data-a="ex" data-v="${i}">
      <b>${x.name}</b><small>${i + 1}</small><span>${x.sets.length} × ${x.sets[0].targetR} @ ${num(x.sets[0].w)} lb</span>
      <u>${x.sets.map(s => `<i class="${s.done ? 'on' : ''}"></i>`).join('')}</u></button>`).join('')}</div>
    <p class="q-sub">Tap any exercise to jump to it. The order is yours to choose.</p>
    <button class="q-alt wide" data-a="addask">${IC.plus} Add exercise</button>
  </div>`;
}

function infoBody(name) {
  const a = ABOUT[name] || [['Quadriceps'], ['Gluteus Maximus'], 'A short description of the lift and its cues shows here.'];
  const r = G().record(name), top = Math.max(...r.w), best = Math.max(...r.w.map((w, i) => e1rm(w, r.r[i])));
  return `<div class="q-box"><div class="q-muscles">${a[0].map(m => `<b>${m}</b>`).join('')}${a[1].map(m => `<span>${m}</span>`).join('')}</div><p>${a[2]}</p></div>
    <button class="q-alt wide" data-a="videos">${IC.play} Watch videos</button>
    ${G().strength(name, true)}
    <div class="q-box ledger"><header><span>Personal bests</span></header><div><span>Heaviest set</span><b>${num(top)} lb × ${r.r[r.w.indexOf(top)]}</b></div><div><span>Estimated 1RM</span><b>${best} lb</b></div></div>
    <div class="q-box ledger"><header><span>Recent sessions</span></header>${[1, 2, 3].map(k => `<div><span>${r.dates.at(-k)}</span><b>${r.r.at(-k)} reps @ ${num(r.w.at(-k))} lb</b></div>`).join('')}</div>`;
}
function infoView() {
  const x = S.ex[S.info];
  return `${headLine('toworkout', x.eq, x.name)}<div class="q-full" data-keep="info">${infoBody(x.name)}</div>`;
}

function doneView() {
  const sec = Math.floor((S.finished - S.started) / 1000), rest = Math.round(sec * .55), warm = Math.round(sec * .12);
  const muscles = {};
  S.ex.forEach(x => { if (doneN(x)) (ABOUT[x.name] || [['Legs']])[0].forEach(m => muscles[m] = (muscles[m] || 0) + doneN(x)); });
  const top = Math.max(1, ...Object.values(muscles));
  return `${statusBar()}<div class="q-head"><div class="q-clock"><small>Legs A ${S.session}</small><b>Session complete</b></div></div>
  <div class="q-full" data-keep="done">
    <div class="q-stats"><div><span>Time</span><b>${clock(sec)}</b></div><div><span>Sets</span><b>${logged()}</b></div><div class="x-new"><span>Moved, lb</span><b>${moved().toLocaleString('en-US')}</b></div></div>
    <div class="q-box ledger q-next x-new"><header><span>Next time</span></header>${S.ex.filter(doneN).map(x => `<div><span>${x.name}</span><b>${nextW(x) > x.sets[0].w ? `<em>▲</em> ${num(nextW(x))} lb` : `${num(x.sets[0].w)} lb again`}</b></div>`).join('')}</div>
    <div class="q-box"><header><span>Time split</span></header><div class="q-split"><i style="--a:${Math.round((sec - rest - warm) / sec * 100) || 100}%;--b:${Math.round((sec - warm) / sec * 100) || 100}%"></i>
      <ul><li class="l">Lifting ${clock(sec - rest - warm)}</li><li class="r">Resting ${clock(rest)}</li><li class="w">Warm-up ${clock(warm)}</li></ul></div></div>
    <div class="q-box ledger"><header><span>Sets by muscle</span></header>${Object.entries(muscles).map(([m, n]) => `<div class="mus"><span>${m}</span><i style="width:${n / top * 110}px"></i><b>${n}</b></div>`).join('')}</div>
    <div class="q-box ledger"><header><span>Estimated 1RM today</span></header>${S.ex.filter(doneN).map(x => `<div><span>${x.name}</span><b>${Math.round(Math.max(...x.sets.filter(s => s.done).map(s => s.w * (1 + s.r / 30))))} lb</b></div>`).join('')}</div>
  </div>
  <div class="q-foot"><button class="q-go" data-a="doneok"><span>Done</span></button></div>`;
}

const picker = (kind, q, pick) => CATALOG.filter(n => n.toLowerCase().includes(q.toLowerCase())).map(n => `<button class="q-opt" data-a="${kind}pick" data-v="${n}" aria-pressed="${pick === n}">${n}</button>`).join('') || `<p>No exercise matches "${esc(q)}".</p>`;
const stepper = (label, v, a, unit = '') => `<div class="q-stepper"><span>${label}</span><button data-a="${a}" data-v="-1" aria-label="Fewer">${IC.minus}</button><b>${v}<small>${unit}</small></b><button data-a="${a}" data-v="1" aria-label="More">${IC.plus}</button></div>`;

function sheetView() {
  if (!S.sheet) return '';
  let title, body, foot;
  if (S.sheet === 'finish') {
    const none = logged() === 0, rest = total() - logged();
    title = none ? 'Leave the workout?' : 'Finish workout?';
    body = `<p>${none ? 'Nothing is logged yet, so there is nothing to save. Leaving drops this workout; Today will offer it again.' : rest === 0 ? `All ${total()} sets are logged. The program moves on to its next session.` : `${logged()} of ${total()} sets are logged. The ${rest} you skipped are not counted, and the program moves on to its next session.`}</p>`;
    foot = `${none ? '<button class="q-go" data-a="leave"><span>Leave without saving</span></button>' : `<button class="q-go" data-a="dofinish">${IC.check}<span>Finish workout</span></button>`}
      <button class="q-alt" data-a="addask">Add exercise</button><button class="q-alt" data-a="close">Keep lifting</button>`;
  } else if (S.sheet === 'swap') {
    const w = S.swap;
    title = 'Swap';
    if (w.step === 0) {
      body = `<p>Same sets and reps, for today or for good.</p><input class="q-search" data-search="swap" placeholder="Search the exercises" aria-label="Search exercises" value="${esc(w.q)}">
        <div class="q-opts" data-list="swap">${picker('swap', w.q, w.pick)}</div>
        ${w.pick ? `<div class="q-eq">${EQUIP.map(n => `<button data-a="eq" data-v="${n}" aria-pressed="${w.eq === n}">${n}</button>`).join('')}</div>` : ''}`;
      foot = `<button class="q-go" data-a="swaptoday" ${w.pick ? '' : 'disabled'}><span>Today only</span></button><button class="q-alt" data-a="swapplan" ${w.pick ? '' : 'disabled'}>Rest of plan</button>`;
    } else {
      body = `<p>The plan's weights start from it.</p>${stepper('A weight you can lift for 5', w.w, 'swapw', ' lb')}`;
      foot = `<button class="q-go" data-a="swapdo"><span>Swap in the plan</span></button><button class="q-alt" data-a="swapback">Back</button>`;
    }
  } else {
    const a = S.add;
    title = 'Add exercise';
    body = `<p>It goes at the end of today's lift. The program does not see it, but History and your stats do.</p><input class="q-search" data-search="add" placeholder="Search the exercises" aria-label="Search exercises" value="${esc(a.q)}">
      <div class="q-opts" data-list="add">${picker('add', a.q, a.pick)}</div><div class="q-two">${stepper('Sets', a.sets, 'addsets')}${stepper('Reps', a.reps, 'addreps')}</div>`;
    foot = `<button class="q-go" data-a="doadd" ${a.pick ? '' : 'disabled'}><span>${a.pick ? `Add ${a.pick}` : 'Add'}</span></button>`;
  }
  return `<div class="q-scrim" data-a="close"></div><div class="q-sheet" role="dialog" aria-label="${title}"><h5>${title}</h5>${body}<div class="q-sfoot">${foot}</div></div>`;
}

// ---------- plan ----------
const L = (name, sets, reps, w, barbell = false) => ({ name, sets, reps, w, barbell });
const WEEK = [
  ['Pull A', 'Power Clean day', [L('Power Clean', 5, 3, 135, true), L('Bent Over Row', 4, 8, 155, true), L('Lat Pulldown', 3, 10, 130)], 'One-Arm Row day', [L('One-Arm Row', 3, 8, 65), L('Reverse Fly', 3, 12, 70), L('Bicep Curl', 3, 10, 30), L('Crunch', 3, 12, 90)]],
  ['Push A', 'Incline Bench day', [L('Incline Bench Press', 4, 6, 165, true), L('Chest Press', 3, 10, 140)], 'Lateral Raise day', [L('Lateral Raise', 3, 14, 20), L('Overhead Triceps Ext.', 3, 10, 45)]],
  ['Legs A', 'Squat day', [L('Squat', 4, 6, 245, true), L('Romanian Deadlift', 4, 8, 205, true)], 'Belt Squat day', [L('Belt Squat', 3, 10, 140), L('Leg Curl', 3, 12, 90), L('Standing Calf Raise', 3, 12, 50)]],
  ['Pull B', 'Row day', [L('Chest-Supported Row', 4, 8, 110), L('Lat Pulldown', 3, 10, 120)], 'Y-Raise day', [L('Incline Y-Raise', 3, 12, 7.5), L('Shoulder Pass-Through', 3, 10, 0), L('Incline Curl', 3, 10, 25), L('Crunch', 3, 12, 90)]],
  ['Push B', 'Overhead Press day', [L('Overhead Press', 4, 6, 110, true), L('Dumbbell Bench Press', 3, 10, 70)], 'Chest Fly day', [L('Chest Fly', 3, 12, 35), L('Lateral Raise', 3, 14, 20), L('Skullcrusher', 3, 10, 65, true)]],
  ['Legs B', 'Trap Bar day', [L('Trap Bar Deadlift', 4, 5, 275), L('Bulgarian Split Squat', 3, 8, 45)], 'Hip Thrust day', [L('Hip Thrust', 3, 10, 180), L('Leg Extension', 3, 12, 110), L('Leg Curl', 3, 12, 90), L('Standing Calf Raise', 3, 12, 50)]],
];
const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
const TODAY = 2;
const P = { offset: 0, day: TODAY, view: 'Overview', page: 'plan', info: null, sheet: null, kind: 'Lifting', runs: {}, toast: null, dist: '', mins: '', picked: false };
const dateOf = (offset, day) => new Date(2027, 0, 4 + offset * 7 + day);
const md = d => d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
function dayState(offset, day) {
  if (day === 6) return 'rest';
  if (offset < 0) return day === 3 ? 'skipped' : day === 5 ? 'missed' : 'done';
  if (offset === 0) return day < TODAY ? 'done' : day === TODAY ? 'today' : 'later';
  return 'later';
}
const deload = () => P.offset === 5;
const rows = list => list.map(x => ({ ...x, sets: deload() ? Math.ceil(x.sets / 2) : x.sets }));
const setsIn = l => l.reduce((a, x) => a + x.sets, 0);

function exRows(list, view) {
  const shown = view === 'Warm-up' ? list.filter((x, i) => i === 0 || x.name === 'Romanian Deadlift') : list;
  if (!shown.length) return '<p class="q-note">No warm-up sets are planned.</p>';
  return shown.map(x => {
    const lines = view === 'Every set' ? Array.from({ length: x.sets }, () => x.w ? `${num(x.w)} lb × ${x.reps}` : `${x.reps} reps`)
      : view === 'Warm-up' ? [[.4, 5], [.55, 3], [.75, 2]].map(([f, r]) => `${Math.round(x.w * f / 5) * 5} lb × ${r}`) : null;
    return `<button class="q-xrow" data-a="pinfo" data-v="${x.name}"><span><b>${x.name}</b>
      ${lines ? lines.map((t, i) => `<small>${i + 1}&nbsp; ${t}${view === 'Every set' && x.barbell ? faceRow(x.w, 16) : ''}</small>`).join('') : `<small>${x.sets} × ${x.reps}${x.w ? ` @ ${num(x.w)} lb` : ''}</small>`}</span>
      ${!lines && x.barbell ? faceRow(x.w, 28) : ''}<i>${IC.next}</i></button>`;
  }).join('');
}
const chips = (done) => `<div class="q-chips">${['Overview', 'Every set', ...(done ? [] : ['Warm-up'])].map(v => `<button data-a="pview" data-v="${v}" aria-pressed="${P.view === v}">${v}</button>`).join('')}</div>`;

function dayCards() {
  const d = dateOf(P.offset, P.day), st = dayState(P.offset, P.day), head = `${DAYS[P.day]}, ${md(d)}`;
  const key = `${P.offset}:${P.day}`, run = P.runs[key];
  const runRow = () => run ? `<button class="q-runrow" data-a="review">${IC.run}<span><b>Easy run</b><small>${run} · logged</small></span>${IC.next}</button>`
    : P.day === TODAY && P.offset === 0 ? `<button class="q-runrow" data-a="startrun">${IC.run}<span><b>Easy run</b><small>3.0 mi · conversational</small></span>${IC.next}</button>` : '';
  if (st === 'rest') return `<div class="q-day"><p class="eb">${head}</p><h5>Rest day</h5><p class="q-note">Nothing is planned. Eat well, drink water and take a walk.</p>${runRow()}</div>`;
  if (st === 'skipped') return `<div class="q-day"><p class="eb">${head} · skipped, sick</p><div class="q-why">${IC.skip}<div><h5>Skipped</h5><p>This day only</p></div></div><p class="q-note">The lift moved to Saturday.</p>${runRow()}</div>`;
  const [name, sub, am, pmSub, pm] = WEEK[P.day];
  const liveDone = S.finished && P.offset === 0 && P.day === TODAY;
  const card = (half, subtitle, list) => {
    list = rows(list);
    const mine = P.offset === 0 && P.day === TODAY;
    const done = st === 'done' || (mine && liveDone && half === S.session);
    const eb = `${head}${st === 'today' ? ' · today' : st === 'missed' ? ' · not logged' : ''}${done && st === 'today' ? ' · done' : st === 'done' ? ' · done' : ''}${deload() ? ' · deload' : ''}`;
    const nextHalf = liveDone ? (S.session === 'AM' ? 'PM' : 'AM') : S.session;
    const cta = mine && !done && half === nextHalf ? (logged() || S.ex.some(x => x.ramps.some(t => t.done)) && !S.finished ? 'Resume workout' : 'Start workout') : null;
    return `<div class="q-day${mine ? ' lead' : ''}"><p class="eb">${eb}</p><h5>${name} ${half}</h5><p class="sub">${subtitle}</p>
      <p class="det">${done ? `Done at ${half === 'AM' ? '7:03 am' : '5:41 pm'} · ${list.length} exercises · ${setsIn(list)} sets · ${half === 'AM' ? 41 : 26} min` : `${list.length} exercises · ${setsIn(list)} sets`}</p>
      ${cta ? `<button class="q-go" data-a="gowork" data-v="${half}">${IC.lift}<span>${cta}</span></button>` : ''}
      ${done ? '<button class="q-alt wide" data-a="review">Review</button>' : ''}
      ${chips(done)}${exRows(list, done && P.view === 'Warm-up' ? 'Overview' : P.view)}
      ${half === 'PM' ? runRow() : ''}
      ${st === 'later' && half === 'PM' ? '<p class="q-note">Loads are what the program holds now. They update after each session.</p>' : ''}</div>`;
  };
  return card('AM', sub, am) + card('PM', pmSub, pm);
}

// Sets and miles so far this week against the week's plan.
function weekMeter() {
  if (P.offset !== 0) return '';
  const all = WEEK.reduce((a, d) => a + setsIn(d[2]) + setsIn(d[4]), 0);
  const done = WEEK.slice(0, TODAY).reduce((a, d) => a + setsIn(d[2]) + setsIn(d[4]), 0) + (S.finished ? logged() : 0);
  const row = (label, a, b, unit) => `<div><span>${label}</span><i><b style="width:${Math.min(100, a / b * 100)}%"></b></i><em>${a} of ${b}${unit}</em></div>`;
  return `<div class="q-meter x-new">${row('Sets', done, all, '')}${row('Miles', 6, 12, '')}</div>`;
}
// Each main lift now, and where the plan's own jumps put it by the last hard week.
function headed() {
  if (P.offset < 0) return '';
  const rows = [['Squat', 245, 10], ['Romanian Deadlift', 205, 10], ['Overhead Press', 110, 5], ['Trap Bar Deadlift', 275, 10]];
  return `<div class="q-day q-headed x-new"><h5>Where this block goes</h5><p class="sub">If you hit the top reps each week.</p>${rows.map(([n, w, step]) => `<div class="climb"><span>${n}</span><u>${[0, 1, 2, 3, 4].map(k => `<i style="height:${10 + k * 6}px" class="${k <= Math.max(0, P.offset) ? 'on' : ''}"></i>`).join('')}</u><b>${w}<small> → ${w + step * 4}</small></b></div>`).join('')}</div>`;
}

function planView() {
  const off = P.offset;
  const label = off === 0 ? 'This week' : off === 1 ? 'Next week' : off === -1 ? 'Last week' : `In ${off} weeks`;
  const tabs = DAYS.map((n, i) => {
    const st = dayState(off, i), run = P.runs[`${off}:${i}`];
    const glyph = st === 'rest' ? 'bed' : st === 'done' || (st === 'today' && S.finished) ? 'check' : st === 'skipped' ? 'skip' : 'lift';
    return `<button role="tab" data-a="day" data-v="${i}" aria-selected="${P.day === i}" class="${st === 'today' ? '' : st}${i === TODAY && off === 0 ? ' isnow' : ''}"><small>${n.slice(0, 3)}</small><b>${dateOf(off, i).getDate()}</b>${IC[run && st === 'rest' ? 'run' : glyph]}</button>`;
  }).join('');
  const past = P.offset < 0 || (P.offset === 0 && P.day <= TODAY);
  return `${statusBar()}
  <div class="q-plan" data-keep="plan">
    <header class="q-phead"><div><small>Berkley's Exciting Lift · 6-week block, two a day</small><h4>Plan</h4></div><button class="q-alt" data-a="change">Change plan</button></header>
    <div class="q-weeks" data-drag="week">
      <div class="q-block" aria-label="Week ${Math.max(1, off + 1)} of 6">${[1, 2, 3, 4, 5, 6].map(w => `<button data-a="week" data-v="${w - 1}" class="${w - 1 < off ? 'past' : w - 1 === off ? 'on' : ''}">${w === 6 ? 'Deload' : `Wk ${w}`}</button>`).join('')}</div>
      <div class="q-weeksw">${`<button class="q-sq" data-a="shift" data-v="-1" aria-label="Previous week" ${off <= -1 ? 'disabled' : ''}>${IC.back}</button>`}<div><b>${label}</b><small>${md(dateOf(off, 0))} to ${md(dateOf(off, 6))}</small></div><button class="q-sq" data-a="shift" data-v="1" aria-label="Next week" ${off >= 5 ? 'disabled' : ''}>${IC.next}</button></div>
      ${off !== 0 ? '<button class="q-link" data-a="thisweek">Back to this week</button>' : ''}
      <div class="q-days" role="tablist" aria-label="Days of the week">${tabs}</div>
    </div>
    <div class="q-psheet">${weekMeter()}${dayCards()}
      ${headed()}
      ${past ? `<div class="q-add"><button data-a="addwork">${IC.plus}${IC.lift} Workout</button><button data-a="addrun">${IC.plus}${IC.run} Run</button></div>` : ''}</div>
  </div>${gymTabs('Plan')}`;
}

function pickerView() {
  const lists = {
    Lifting: [["Berkley's Exciting Lift", '6 days a week · Intermediates with time to train twice a day', 'Pull, push and legs twice a week, a heavy morning and a shorter afternoon. Every sixth week is a deload.', true], ['GZCLP', '4 days a week · Beginners and early intermediates', 'Squat, bench, press and deadlift in three tiers. Sets and reps change when you stall.'], ['Texas Method', '3 days a week · Coming off a novice program', 'Volume Monday, light Wednesday, a new 5-rep max Friday.'], ['nSuns 5/3/1 LP', '5 days a week · Barbell volume', 'Nine sets on the main lift with a 1+ set that sets next week\'s jump.']],
    Running: [['Couch to 5K', '3 runs a week · New runners', 'Walk and run intervals up to 30 minutes.', true], ['10K builder', '4 runs a week', 'Easy miles, one tempo run and a long run.']],
  };
  return `${headLine('pback', '', 'Choose a plan')}
  <div class="q-full" data-keep="pick"><div class="q-chips">${['Lifting', 'Running'].map(k => `<button data-a="kind" data-v="${k}" aria-pressed="${P.kind === k}">${k}</button>`).join('')}</div>
    <p class="q-sub">What you have logged stays in History.</p>
    ${lists[P.kind].map(([n, d, t, cur]) => `<button class="q-box q-planopt${cur ? ' cur' : ''}" data-a="pickplan" data-v="${n}"><b>${n}</b>${cur ? '<small>Current</small>' : ''}<span>${d}</span><p>${t}</p></button>`).join('')}</div>`;
}

function planSheet() {
  if (!P.sheet) return '';
  const past = !(P.offset === 0 && P.day === TODAY);
  const body = P.sheet === 'workout'
    ? `<p>${past ? 'Pick the day you lifted.' : 'Pick the day to lift today.'}</p><div class="q-opts tall">${WEEK.flatMap(([n]) => [`${n} AM`, `${n} PM`]).map(n => `<button class="q-opt" data-a="addday" data-v="${n}">${n}</button>`).join('')}</div>`
    : `<p>Saved to History on ${md(dateOf(P.offset, P.day))}.</p><div class="q-two"><label>Distance (mi)<input class="q-search" data-field="dist" inputmode="decimal" value="${esc(P.dist)}" placeholder="0.0"></label><label>Time (minutes)<input class="q-search" data-field="mins" inputmode="decimal" value="${esc(P.mins)}" placeholder="0"></label></div>`;
  return `<div class="q-scrim" data-a="pclose"></div><div class="q-sheet" role="dialog"><h5>${P.sheet === 'workout' ? 'Workout' : 'Run'}</h5>${body}
    <div class="q-sfoot">${P.sheet === 'run' ? '<button class="q-go" data-a="saverun"><span>Save run</span></button>' : ''}<button class="q-alt" data-a="pclose">Close</button></div></div>`;
}

// ---------- actions ----------
const WORK = {
  back: () => toast('Back goes to Today, and the workout keeps running.'),
  warmup: () => toast('Opens the warm-up screen (cardio and mobility), which is not redrawn yet.'),
  all: () => S.view = 'all', toworkout: () => S.view = 'workout', finishask: () => S.sheet = 'finish', close: () => S.sheet = null,
  ex: v => { S.cur = +v; S.view = 'workout'; },
  restex: v => { S.cur = +v; S.view = 'workout'; },
  w: v => setWeight(S.cur, X().sel, X().sets[X().sel].w + 5 * v),
  restw: v => setWeight(S.rest.next[0], S.rest.next[1], S.ex[S.rest.next[0]].sets[S.rest.next[1]].w + 5 * v),
  rampw: v => { const x = X(), r = rampOpen(x); if (r !== null) x.ramps[r].w = Math.max(0, x.ramps[r].w + 5 * v); },
  type: v => S.typing = v,
  set: v => { const x = X(); if (rampOpen(x) !== null) x.rampMode = false; x.sel = +v; },
  reps: v => { const s = X().sets[X().sel]; s.r = Math.max(1, s.r + +v); },
  rpe: v => { const s = X().sets[X().sel]; s.rpe = s.rpe === +v ? null : +v; },
  pain: () => { const s = X().sets[X().sel]; s.pain = !s.pain; if (s.pain) toast('Flagged: joint pain on this set.'); },
  tick: v => tickRamp(+v), pickramp: v => { const x = X(); if (!x.ramps[+v].done) { x.pick = +v; x.rampMode = true; } },
  skipramp: () => { const x = X(); x.ramps.forEach(t => t.done = true); x.rampMode = false; x.listed = false; },
  unfold: () => X().listed = true, fold: () => X().listed = false,
  log, pill: () => S.view = 'rest', restback: () => S.view = 'workout',
  manualrest: v => { const x = X(); startRest(x.rest, [["Your plan's rest", x.rest]], [S.cur, Math.max(0, x.sets.findIndex(openSet))], { name: x.name, n: +v + 1, line: `${x.sets[+v].w} lb × ${x.sets[+v].r}` }); S.view = 'rest'; },
  plus30: () => S.rest.sec += 30, ready: () => { S.rest = null; S.view = 'workout'; },
  info: () => { S.info = S.cur; S.view = 'info'; }, videos: () => toast('Opens a YouTube search for the lift.'),
  swapask: () => { S.sheet = 'swap'; S.swap = { q: '', pick: null, eq: 'Barbell', step: 0, w: 135 }; },
  swappick: v => S.swap.pick = v, eq: v => S.swap.eq = v, swapplan: () => S.swap.step = 1, swapback: () => S.swap.step = 0,
  swapw: v => S.swap.w = Math.max(0, S.swap.w + 5 * v),
  swaptoday: () => swap(false), swapdo: () => swap(true),
  addask: () => { S.sheet = 'add'; S.add = { q: '', pick: null, sets: 3, reps: 10 }; },
  addpick: v => S.add.pick = v, addsets: v => S.add.sets = clamp(S.add.sets + +v, 1, 10), addreps: v => S.add.reps = clamp(S.add.reps + +v, 1, 50),
  doadd: () => { const a = S.add; S.ex.push({ ...lift(a.pick, { eq: 'Machine', n: a.sets, w: 90, r: a.reps, rest: 90, last: [90, 'first time'] }), added: true }); S.sheet = null; S.cur = S.ex.length - 1; S.view = 'workout'; toast(`${a.pick} added at the end.`); },
  dofinish: () => { S.sheet = null; S.finished = Date.now(); S.rest = null; S.view = 'done'; },
  leave: () => { Object.assign(S, fresh(S.session)); toast('Workout dropped. Today will offer it again.'); },
  doneok: () => { const session = S.session === 'AM' ? 'PM' : 'AM'; Object.assign(S, fresh(session)); toast(`Back to Today. ${session === 'PM' ? 'The afternoon lift is next.' : 'Starting over.'}`); },
};
function phoneTab(v) {
  if (v === 'Coach') toast('Coach is not part of this round.'); else go(v === 'Today' ? 'pullups' : v.toLowerCase());
}
function swap(forGood) {
  const x = X(), w = S.swap, nw = lift(w.pick, { eq: w.eq, barbell: w.eq === 'Barbell', n: x.sets.length, w: forGood ? Math.round(w.w * .9 / 5) * 5 : 135, r: x.sets[0].targetR, rest: x.rest, superset: x.superset, last: [0, 'never lifted'] });
  nw.last = [nw.w, 'first time']; nw.swappedFrom = x.name;
  S.ex[S.cur] = nw; S.sheet = null;
  toast(forGood ? `${w.pick} replaces ${x.name} for the rest of the plan.` : `${w.pick} for today only.`);
}
const PLAN = {
  change: () => P.page = 'picker', pback: () => P.page = 'plan', kind: v => P.kind = v, pickplan: v => toast(`${v}: picking it asks for starting weights, then restarts at week 1.`),
  shift: v => P.offset = clamp(P.offset + +v, -1, 5), week: v => P.offset = +v, thisweek: () => { P.offset = 0; P.day = TODAY; },
  day: v => P.day = +v, pview: v => P.view = v, pinfo: v => { P.info = v; P.page = 'info'; }, videos: () => toast('Opens a YouTube search for the lift.'),
  review: () => toast('Review opens that session in History.'), startrun: () => toast('Opens the run start screen.'),
  gowork: v => { if (S.session !== v || S.finished) Object.assign(S, fresh(v)); S.view = 'workout'; go('workout'); },
  addwork: () => P.sheet = 'workout', addrun: () => { if (P.offset === 0 && P.day === TODAY) toast('Opens the run start screen.'); else P.sheet = 'run'; },
  pclose: () => P.sheet = null, addday: v => { P.sheet = null; toast(`Opens ${v} in the workout screen.`); },
  saverun: () => { const d = parseFloat(P.dist), m = parseFloat(P.mins); if (d > 0 && m > 0) { P.runs[`${P.offset}:${P.day}`] = `${num(d)} mi · ${Math.round(m)} min`; P.sheet = null; P.dist = P.mins = ''; } else toast('Enter a distance and a time.'); },
  tab: v => phoneTab(v),
};

// ---------- the demos ----------
const STORY = {
  workout: [
    ['The warm-up opens in place, with the bar it loads', () => { Object.assign(S, fresh('AM')); }],
    ['Log a warm-up set and its short rest starts', () => log()],
    ['Ready early goes back to the next step', () => WORK.ready()],
    ['Skip folds the warm-up away', () => WORK.skipramp()],
    ['Two more reps than last time, and effort', () => { WORK.reps(1); WORK.reps(1); WORK.rpe(8); }],
    ['Log it: the rest starts itself', () => log()],
    ['Why it is that long, and the next bar', () => { requestAnimationFrame(() => shown('workout').forEach(r => r.querySelector('[data-keep="rest"]')?.scrollTo({ top: 400, behavior: 'smooth' }))); }],
    ['Back keeps the rest running beside the name', () => WORK.restback()],
    ['Every exercise on one page', () => WORK.all()],
    ['About the lift', () => { S.view = 'workout'; WORK.info(); }],
    ['Swap, for today or for the rest of the plan', () => { S.view = 'workout'; S.cur = 1; WORK.swapask(); }],
    ['The superset alternates for you', () => { Object.assign(S, fresh('PM')); S.cur = 1; }],
    ['Log, then straight to the partner', () => log()],
    ['Finishing, with what you skipped spelled out', () => WORK.finishask()],
    ['Session complete', () => WORK.dofinish()],
  ],
  plan: [
    ['Today: both sessions, one button', () => Object.assign(P, { offset: 0, day: TODAY, view: 'Overview', page: 'plan', sheet: null })],
    ['Every set, with the plates for each', () => P.view = 'Every set'],
    ['The warm-up ramp', () => P.view = 'Warm-up'],
    ['Any other day', () => { P.view = 'Overview'; P.day = 4; }],
    ['A week already done, and a skipped day', () => { P.offset = -1; P.day = 3; }],
    ['The block: week six is the deload', () => { P.offset = 5; P.day = 2; }],
    ['A lift opens its page', () => { P.offset = 0; P.day = TODAY; PLAN.pinfo('Squat'); }],
    ['Change plan', () => PLAN.change()],
  ],
};
// ---------- states you can jump to ----------
const ready = () => { Object.assign(S, fresh('AM')); WORK.skipramp(); };
const JUMP = {
  workout: {
    'Warm-up': () => Object.assign(S, fresh('AM')), 'Work set': ready, 'Rest': () => { ready(); log(); },
    'Superset': () => { Object.assign(S, fresh('PM')); S.cur = 1; }, 'Grind, lighter': () => { ready(); WORK.rpe(10); log(); S.rest = null; S.view = 'workout'; WORK.rpe(10); log(); },
    'Swap': () => { ready(); WORK.swapask(); }, 'All exercises': () => { ready(); WORK.all(); }, 'About': () => { ready(); WORK.info(); },
    'Finish': () => { ready(); log(); S.rest = null; S.view = 'workout'; WORK.finishask(); }, 'Complete': () => { ready(); log(); WORK.dofinish(); },
  },
  plan: {
    'Today': () => Object.assign(P, { offset: 0, day: TODAY, view: 'Overview', page: 'plan', sheet: null }),
    'Every set': () => Object.assign(P, { offset: 0, day: TODAY, view: 'Every set', page: 'plan', sheet: null }),
    'Last week': () => Object.assign(P, { offset: -1, day: 1, view: 'Overview', page: 'plan', sheet: null }),
    'Deload week': () => Object.assign(P, { offset: 5, day: 0, view: 'Overview', page: 'plan', sheet: null }),
    'Add a workout': () => Object.assign(P, { offset: 0, day: TODAY, page: 'plan', sheet: 'workout' }),
    'Change plan': () => Object.assign(P, { page: 'picker', sheet: null }),
  },
};
// ---------- render ----------
const SKINS = { fight: 'Fight card', readout: 'Readout', rack: 'Rack', smoked: 'Smoked glass', climb: 'Climb', movie: 'Home movie', annual: 'Training annual', frost: 'Frosted light', kit: 'Real kit' };
const EARLIER = ['movie', 'annual', 'frost', 'kit'];
// Each screen: its state, what to draw, what its controls do, its demo and the states you can jump to. run.js adds the third.
const SCREENS = {
  workout: {
    state: () => S, view: () => S.view, actions: WORK, story: STORY.workout, jump: JUMP.workout,
    reset: () => Object.assign(S, { sheet: null, view: 'workout', typing: null }),
    html: () => ({ workout: workoutView, rest: restView, all: allView, info: infoView, done: doneView })[S.view]() + sheetView(),
    shot: () => S.sheet ? (S.sheet === 'swap' ? 'swap' : S.sheet === 'add' ? 'all' : 'finish') : S.view !== 'workout' ? S.view
      : rampOpen(X()) !== null ? 'ramp' : X().superset ? 'superset' : S.rest && left() ? 'pill' : 'working',
  },
  plan: {
    state: () => P, view: () => P.page, actions: PLAN, story: STORY.plan, jump: JUMP.plan,
    reset: () => {},
    html: () => P.page === 'info' ? `${headLine('pback', 'Exercise', P.info)}<div class="q-full" data-keep="pinfo">${infoBody(P.info)}</div>` : (P.page === 'picker' ? pickerView() : planView()) + planSheet(),
    shot: () => P.view !== 'Overview' || P.day !== TODAY ? 'plan2' : 'plan',
  },
};
const ROOTS = {}, last = {};
let tab = 'workout', big = true, skin = 'kit', showNew = true;

const shown = name => ROOTS[name].filter(r => big ? r === ROOTS[name].one : r !== ROOTS[name].one);

function paint(name) {
  const sc = SCREENS[name], o = sc.state(), view = sc.view();
  const html = sc.html();
  const entering = last[name] !== view; last[name] = view;
  const sheet = o.sheet || '';
  for (const root of shown(name)) {
    const keep = {};
    root.querySelectorAll('[data-keep]').forEach(n => keep[n.dataset.keep] = n.scrollTop);
    const was = root.dataset.sheet || '';
    root.dataset.sheet = sheet;
    root.className = `gp${showNew ? '' : ' no-new'} k-${root === ROOTS[name].one ? skin : root.dataset.skin}${entering ? ' enter' : ''}${sheet && !was ? ' sheet-in' : ''}${view === 'map' ? ' is-map' : ''}`;
    root.innerHTML = `<div class="q-bg"></div><div class="q-grain"></div>${html}${o.toast ? `<div class="q-toast" role="status">${o.toast}</div>` : ''}<div class="navpill"></div>`;
    root.querySelectorAll('[data-keep]').forEach(n => { if (!entering && keep[n.dataset.keep]) n.scrollTop = keep[n.dataset.keep]; });
    root.querySelectorAll('canvas.q-bar').forEach(c => drawBar(c, SPR));
    root.querySelectorAll('[data-chart]').forEach(c => G().place(c, +c.dataset.at));
    // Bring the open set, or the open warm-up step, into view inside the phone without moving the page.
    const box = root.querySelector('[data-keep="sets"]');
    const open = box && box.querySelector('.q-set.open, .q-rr.open');
    if (open) {
      const top = open.offsetTop - box.offsetTop, bottom = top + open.offsetHeight;
      if (top < box.scrollTop) box.scrollTop = top - 6; else if (bottom > box.scrollTop + box.clientHeight) box.scrollTop = Math.min(top - 6, bottom - box.clientHeight + 6);
    }
    if (sc.after) sc.after(root);
  }
  const img = el(`shot-${name}`), n = sc.shot();
  if (n && img.dataset.n !== n) { img.dataset.n = n; img.src = `assets/now-${n}.jpg`; }
}
function render() { if (SCREENS[tab]) paint(tab); }

function later(ms, fn) { setTimeout(fn, ms); }
let toastTimer;
function toast(text) {
  const o = SCREENS[tab].state(); o.toast = text; clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { Object.values(SCREENS).forEach(s => s.state().toast = null); render(); }, 2600);
}

const commitType = (input, draw = true) => {
  const v = parseFloat(input.value.replace(',', '.')), a = input.dataset.commit;
  S.typing = null;
  if (Number.isFinite(v)) {
    if (a === 'rampw') { const x = X(), r = rampOpen(x); if (r !== null) x.ramps[r].w = v; }
    else if (a === 'restw') setWeight(S.rest.next[0], S.rest.next[1], v);
    else setWeight(S.cur, X().sel, v);
  }
  if (draw) render();
};

// ---------- the demos ----------
let demo = null, step = 0;
function play(name) {
  stop(); step = 0;
  const run = () => {
    const [caption, fn] = SCREENS[name].story[step % SCREENS[name].story.length];
    fn(); el(`cap-${name}`).textContent = caption; render();
    step++; demo = setTimeout(run, 2800);
  };
  run();
  el(`play-${name}`).textContent = 'Stop';
}
function stop() {
  if (demo) clearTimeout(demo);
  demo = null;
  for (const name of Object.keys(SCREENS)) { el(`play-${name}`).textContent = 'Play it through'; el(`cap-${name}`).textContent = 'Yours now. Tap any phone and all nine follow.'; }
}

// ---------- page ----------
function fitGp() {
  const name = tab;
  if (!SCREENS[name]) return;
  const page = el(`page-${name}`);
  page.classList.toggle('big', big);
  const one = ROOTS[name].one.parentElement, avail = page.clientWidth || 390;
  const pair = page.classList.contains('cmp') ? 2 : 1;
  const s1 = Math.min((avail - 14 * (pair - 1)) / (390 * pair), Math.max(560, innerHeight - 40) / 844, 1);
  one.style.width = `${390 * s1}px`; one.style.height = `${844 * s1}px`;
  ROOTS[name].one.style.transform = `scale(${s1})`; ROOTS[name].one.dataset.s = s1;
  const img = el(`shot-${name}`);
  for (const r of ROOTS[name]) if (r !== ROOTS[name].one) {
    const s = r.parentElement.clientWidth / 390;
    if (s) { r.style.transform = `scale(${s})`; r.dataset.s = s; }
  }
  img.style.width = big ? `${390 * s1}px` : ''; img.style.height = big ? `${844 * s1}px` : '';
}

function go(to, fromHash) {
  tab = to;
  for (const k of [...Object.keys(SCREENS), 'pullups']) el(`page-${k}`).classList.toggle('off', k !== to);
  document.body.classList.toggle('wide', to !== 'pullups');
  document.querySelectorAll('#tabs button').forEach(b => b.setAttribute('aria-pressed', b.dataset.to === to));
  if (to === 'pullups') { stop(); setPlay(!reduced); dispatchEvent(new Event('resize')); }
  else { setPlay(false); fitGp(); render(); }
  if (!fromHash) try { history.replaceState(null, '', `#${to}`); } catch (e) { /* sandboxed */ }
}
function enlarge(on, which) {
  big = on; if (which) skin = which;
  document.querySelectorAll('.viewbar button').forEach(b => b.setAttribute('aria-pressed', (b.dataset.big === '1') === big));
  document.querySelectorAll('.looks button').forEach(b => b.setAttribute('aria-pressed', b.dataset.skin === skin));
  fitGp(); render();
}

function wire(name, root) {
  root.addEventListener('pointerdown', e => {
    if (demo) stop();
    // Keep a typed weight before the tap lands, without redrawing the button from under the finger.
    const typed = root.querySelector('.q-type');
    if (typed && S.typing && e.target !== typed) commitType(typed, false);
  });
  root.addEventListener('click', e => {
    const b = e.target.closest('[data-a]');
    if (!b || b.disabled || !root.contains(b)) return;
    const fn = SCREENS[name].actions[b.dataset.a];
    if (!fn) return;
    if (S.typing && b.dataset.a !== 'type') S.typing = null;
    fn(b.dataset.v); if (tab === name) render();
    const field = root.querySelector('.q-type'); if (field) { field.focus({ preventScroll: true }); field.select(); }
  });
  root.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.dataset.commit) commitType(e.target); });
  root.addEventListener('focusout', e => { if (e.target.dataset.commit && S.typing && e.target.isConnected) commitType(e.target); });
  root.addEventListener('input', e => {
    const t = e.target;
    if (t.dataset.search) { const k = t.dataset.search; S[k].q = t.value; root.querySelector(`[data-list="${k}"]`).innerHTML = picker(k, t.value, S[k].pick); }
    if (t.dataset.field) SCREENS[name].state()[t.dataset.field] = t.value;
  });
  // Drag the rail to step an exercise, swipe the page or the week, drag the map.
  let from = null;
  root.addEventListener('pointerdown', e => { const d = e.target.closest('[data-drag]'); from = d && !e.target.closest('input') ? { kind: d.dataset.drag, x: e.clientX, y: e.clientY } : null; });
  root.addEventListener('pointerup', e => {
    if (!from) return;
    const s = +root.dataset.s || 1, dx = (e.clientX - from.x) / s, dy = (e.clientY - from.y) / s, { kind } = from; from = null;
    const by = d => Math.abs(d) > 45 ? (d < 0 ? 1 : -1) : 0;
    if (kind === 'rail' && by(dy)) S.cur = clamp(S.cur + by(dy), 0, S.ex.length - 1);
    else if (kind === 'page' && Math.abs(dx) > Math.abs(dy) * 1.5 && by(dx)) S.cur = clamp(S.cur + by(dx), 0, S.ex.length - 1);
    else if (kind === 'week' && Math.abs(dx) > Math.abs(dy) * 1.5 && by(dx)) P.offset = clamp(P.offset + by(dx), -1, 5);
    else if (kind === 'map' && Math.hypot(dx, dy) > 8) SCREENS.run.drag(dx, dy);
    else return;
    render();
  });
}

function build(name) {
  const sc = SCREENS[name], page = el(`page-${name}`), notes = page.innerHTML;
  page.innerHTML = `
    <p class="lab">Jump to</p><div class="gchips" id="jump-${name}"></div>
    <div class="playrow"><button type="button" id="play-${name}">Play it through</button><span id="cap-${name}" aria-live="polite"></span></div>
    <div class="viewbar"><button type="button" data-big="1" aria-pressed="${big}">Real kit, large</button><button type="button" data-big="0" aria-pressed="${!big}">All nine</button></div>
    <label class="newtoggle"><input type="checkbox" data-new checked> Show the new ideas</label>
    <div class="onlybig"><div class="gchips looks"></div></div>
    <div class="wall"></div>
    <div class="under onlybig"><button type="button" id="cmp-${name}" aria-pressed="true">Hide the app today</button></div>
    <div class="where">${notes}</div>`;
  page.classList.add('cmp');
  const wall = page.querySelector('.wall');
  const tile = (cls, inner, caption) => { const f = document.createElement('figure'); f.className = cls; f.innerHTML = inner + `<figcaption>${caption}</figcaption>`; wall.appendChild(f); return f; };
  const head = text => { const h = document.createElement('h3'); h.className = 'group'; h.textContent = text; wall.appendChild(h); };
  const phoneHtml = `<div class="fit"><div class="gp" role="group"></div></div>`;
  ROOTS[name] = [];
  head('Built on gym-punk');
  for (const [k, label] of Object.entries(SKINS)) {
    if (k === EARLIER[0]) head('My earlier ideas');
    const f = tile('look', phoneHtml, `<button type="button" data-open="${k}">${label}, open large</button>`);
    const root = f.querySelector('.gp'); root.dataset.skin = k; root.setAttribute('aria-label', `${name} screen, ${label}`);
    ROOTS[name].push(root); wire(name, root);
    f.querySelector('[data-open]').addEventListener('click', () => { enlarge(true, k); page.querySelector('.viewbar').scrollIntoView({ behavior: 'smooth' }); });
  }
  const f1 = tile('one', phoneHtml, 'The new look');
  ROOTS[name].one = f1.querySelector('.gp'); ROOTS[name].push(ROOTS[name].one); wire(name, ROOTS[name].one);
  tile('shot', `<img id="shot-${name}" alt="The same screen in the app today">`, 'The app today');

  Object.entries(sc.jump).forEach(([label, fn]) => {
    const b = document.createElement('button'); b.type = 'button'; b.textContent = label;
    b.addEventListener('click', () => { stop(); sc.reset(); fn(); render(); });
    el(`jump-${name}`).appendChild(b);
  });
  for (const [k, label] of Object.entries(SKINS)) {
    const b = document.createElement('button'); b.type = 'button'; b.textContent = label; b.dataset.skin = k; b.setAttribute('aria-pressed', k === skin);
    b.addEventListener('click', () => enlarge(true, k));
    page.querySelector('.looks').appendChild(b);
  }
  page.querySelector('[data-new]').addEventListener('change', e => { showNew = e.target.checked; document.querySelectorAll('[data-new]').forEach(c => c.checked = showNew); render(); });
  page.querySelectorAll('.viewbar button').forEach(b => b.addEventListener('click', () => enlarge(b.dataset.big === '1')));
  el(`play-${name}`).addEventListener('click', () => demo ? stop() : play(name));
  el(`cmp-${name}`).addEventListener('click', e => {
    const on = !page.classList.contains('cmp');
    page.classList.toggle('cmp', on); e.target.setAttribute('aria-pressed', on);
    e.target.textContent = on ? 'Hide the app today' : 'Compare with the app today';
    fitGp();
  });
}

function start() {
  S = fresh('AM', 'kit');
  Object.keys(SCREENS).forEach(build);
  document.querySelectorAll('#tabs button').forEach(b => b.addEventListener('click', () => { stop(); go(b.dataset.to); if (b.dataset.to !== 'pullups' && !reduced) play(b.dataset.to); }));
  addEventListener('resize', () => { if (SCREENS[tab]) fitGp(); });
  addEventListener('hashchange', () => { if (THEMES.some(t => `#${t.id}` === location.hash)) go('pullups', true); });
  // The clock and the countdown change in place; a rest that reaches zero goes back to the workout by itself.
  setInterval(() => {
    if (tab !== 'workout') return;
    const all = shown('workout'), now = elapsed(), l = left();
    for (const root of all) {
      const e = root.querySelector('[data-elapsed]'); if (e) e.textContent = now;
      if (!S.rest) continue;
      root.querySelectorAll('[data-left]').forEach(n => n.textContent = clock(l));
      root.querySelectorAll('[data-segs] i').forEach((n, i) => n.classList.toggle('on', i < Math.ceil(24 * l / S.rest.sec)));
    }
    if (S.rest && l === 0) { S.rest = null; if (S.view === 'rest') S.view = 'workout'; render(); }
  }, 250);
  const hash = location.hash.slice(1);
  const to = SCREENS[hash] ? hash : hash === 'pullups' || THEMES.some(t => t.id === hash) ? 'pullups' : 'workout';
  go(to, true);
  if (to !== 'pullups' && !reduced) play(to); else stop();
  document.fonts.ready.then(() => { if (tab !== 'pullups') { fitGp(); render(); } });
}
window.GP = { SCREENS, SKINS, IC, bar, infoBody, phoneTab, e1rm, perSide, num, play, sq, statusBar, headLine, esc, clock, toast, render, go, gymTabs, shown, get tab() { return tab; } };
// run.js adds its screen before the page is built.
addEventListener('DOMContentLoaded', start);
})();
