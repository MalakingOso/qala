// Five concepts, each a Today screen and a workout. Everything is a state, a layout for that state, and a tween to it.
const CONCEPTS = {
  wallet: { name: 'Stack · Wallet', blurb: 'Today: the two river columns pile separately and move at slightly different speeds, so both land flush. Workout: every set stays a readable tab. Tap any of them to open it.' },
  deck: { name: 'Stack · Deck', blurb: 'Today: a river card widens as it reaches the top and joins the one pile. Workout: finished sets go under the front card. Tap the pile to pull them back one at a time.' },
  fan: { name: 'Stack · Fan', blurb: 'Today: the river is squared into rows, so a row piles like a single card. Workout: finished sets fold into one bar. Tap it to fan them out, then pick one.' },
  beads: { name: 'New · Beads', blurb: 'Today: no pile at all. One card is open and the rest are folded to their titles. Workout: each set is a bead. The card flies into its bead when logged and grows back out when you tap it.' },
  belt: { name: 'New · Belt', blurb: 'Today: three shelves that slide sideways, so the screen never moves up or down. Workout: sets ride a belt. Swipe it, or tap a dot, to go back.' },
};

// ---------------------------------------------------------------- engine
const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v));
const E = {
  io: (t) => (t < 0.5 ? 4 * t ** 3 : 1 - (-2 * t + 2) ** 3 / 2),
  out: (t) => 1 - (1 - t) ** 3,
  back: (t) => 1 + 2.4 * (t - 1) ** 3 + 1.4 * (t - 1) ** 2,
};
const running = new Set();
let timers = [], now = 0, slow = false;
const later = (ms, fn) => timers.push({ at: now + ms, fn });
const advance = (dt) => {
  now += dt;
  const due = timers.filter((t) => t.at <= now);
  timers = timers.filter((t) => t.at > now);
  due.forEach((t) => t.fn());
  running.forEach((a) => a.step(dt));
};

class A {
  constructor(parent, html = '', cls = '') {
    this.el = document.createElement('div');
    this.el.className = `a ${cls}`;
    this.el.innerHTML = html;
    parent.append(this.el);
    this.v = { x: 0, y: 0, w: 0, h: 0, s: 1, o: 1, b: 1 };
  }
  set(p) { running.delete(this); Object.assign(this.v, p); this.draw(); return this; }
  // `late` keeps something solid until it has nearly arrived, for a card flying into a bead and out again.
  to(p, ms = 600, delay = 0, fn = E.io, late = false) {
    if (p.z !== undefined) this.v.z = p.z;
    const to = { ...this.v, ...p };
    if (!ms && !delay) return this.set(to);
    this.job = { from: { ...this.v }, to, ms: ms || 1, delay, t: 0, fn, late };
    running.add(this);
    return this;
  }
  step(dt) {
    const j = this.job;
    j.t += dt;
    const k = clamp((j.t - j.delay) / j.ms);
    const e = j.fn(k);
    for (const key of ['x', 'y', 'w', 'h', 's', 'o', 'b', 'n']) {
      if (j.to[key] === undefined) continue;
      const q = j.late && key === 'o' ? (j.to.o < j.from.o ? clamp(e) ** 5 : 1 - (1 - clamp(e)) ** 5) : e;
      this.v[key] = j.from[key] + (j.to[key] - j.from[key]) * q;
    }
    this.draw();
    if (k === 1) running.delete(this);
  }
  draw() {
    const { x, y, w, h, s, o, b, z, n } = this.v, st = this.el.style;
    st.transform = `translate(${x}px, ${y}px) scale(${s})`;
    if (w) st.width = `${w}px`;
    if (h) st.height = `${h}px`;
    st.opacity = clamp(o);
    st.visibility = o < 0.01 ? 'hidden' : 'visible';
    st.filter = Math.abs(b - 1) > 0.005 ? `brightness(${b})` : '';
    if (z !== undefined) st.zIndex = z;
    if (n !== undefined) this.el.textContent = Math.round(n / 5) * 5;
  }
}

// ---------------------------------------------------------------- the loaded bar, from the app's own renders (LoadedSleeve)
const SPR = { bar_back: [1020, 234, 997, 196], sleeve_tile: [39, 55, 0.47, 24.43], sleeve_end: [245, 70, -0.06, 24.42], plate_45_blue: [313, 432, 129, 212], plate_35_yellow: [302, 431, 129, 212], plate_25_green: [290, 429, 129, 212], plate_10_white: [276, 426, 129, 212] };
const THICK = { 45: 2.9, 35: 2.3, 25: 1.67, 10: 0.94 };
const FILE = { 45: 'plate_45_blue', 35: 'plate_35_yellow', 25: 'plate_25_green', 10: 'plate_10_white' };
const PER = { 135: [45], 185: [45, 25], 205: [45, 35], 225: [45, 45], 245: [45, 45, 10] };

class Sleeve {
  constructor(parent, width, height) {
    Object.assign(this, { parent, width, height, parts: new Map() });
    this.floor = new A(parent, '', 'floor');
  }
  layout(per) {
    const AX = 18.912, AY = 3.072, TILE = 2, END = 7;
    const starts = [];
    let u = 0;
    per.forEach((p) => { starts.push(u); u += THICK[p]; });
    const uEnd = u + (per.length ? 4.2 : 6);
    const leftPx = 133 + 1.2 * AX;
    const needW = leftPx + (uEnd - END) * AX + (SPR.sleeve_end[0] - SPR.sleeve_end[2]);
    const s = Math.min(0.4, (this.height - 6) / 432, (this.width - 8) / needW);
    const p0x = (this.width - needW * s) / 2 + leftPx * s, p0y = 4 + 212 * s;
    const at = (uu) => [p0x + uu * AX * s, p0y + uu * AY * s];
    const draw = (key, name, uu, z) => {
      const [w, h, ox, oy] = SPR[name], [x, y] = at(uu);
      return { key, name, x: x - ox * s, y: y - oy * s, w: w * s, h: h * s, z };
    };
    const out = [draw('back', 'bar_back', 0, 2)];
    for (let i = 0, su = 0; su < u + 0.1; i++, su += TILE) out.push(draw(`tile${i}`, 'sleeve_tile', su, 3));
    per.forEach((p, i) => out.push(draw(`p${i}-${p}`, FILE[p], starts[i], 10 + i)));
    const end = draw('end', 'sleeve_end', uEnd - END, 40);
    const [bx] = at(u);
    end.clip = Math.max(0, bx - end.x - 3);
    out.push(end);
    const floor = { x: at(u / 2)[0] - 60, y: p0y + u * AY * s + 190 * s, w: 130, h: 10 };
    return { out, floor };
  }
  show(weight, ms = 0) {
    const { out, floor } = this.layout(PER[weight] || []);
    this.floor.to({ ...floor, o: 1 }, ms);
    const seen = new Set();
    out.forEach((d, i) => {
      seen.add(d.key);
      let a = this.parts.get(d.key);
      const plate = d.key[0] === 'p';
      if (!a) {
        a = new A(this.parent, `<img src="assets/${d.name}.webp" alt="">`, `spr ${d.key === 'back' ? 'back' : ''}`);
        a.set({ x: d.x + (plate && ms ? 70 : 0), y: d.y + (plate && ms ? 11 : 0), w: d.w, h: d.h, o: ms ? 0 : 1, z: d.z });
        this.parts.set(d.key, a);
      }
      a.el.style.clipPath = d.clip !== undefined ? `inset(0 0 0 ${d.clip}px)` : '';
      a.to({ x: d.x, y: d.y, w: d.w, h: d.h, o: 1, z: d.z }, ms, plate && ms ? ms * 0.15 + (i % 4) * 60 : 0, plate ? E.back : E.io);
    });
    this.parts.forEach((a, key) => { if (!seen.has(key) && a.v.o > 0) a.to({ x: a.v.x + (key[0] === 'p' && ms ? 70 : 0), o: 0 }, ms * 0.7); });
  }
}

// ---------------------------------------------------------------- Today's cards
const faces = (...k) => `<span class="faces">${k.map((c) => `<i class="${c}"></i>`).join('')}</span>`;
const ex = (name, scheme, plates = '') => `<div class="ex"><span><b>${name}</b><small>${scheme}</small></span>${plates}</div>`;
const hd = (kick, title, hot) => `<div class="hd"><div class="kick${hot ? ' hot' : ''}">${kick}</div><h3>${title}</h3></div>`;
const bars = (hs, cls = '', box = 'bars') => `<div class="${box} ${cls}">${hs.map((h) => `<i style="height:${h}%"></i>`).join('')}</div>`;
const spark = (pts) => `<svg class="spark" viewBox="0 0 100 40" preserveAspectRatio="none"><polyline points="${pts}" fill="none" stroke="#ece4d6" stroke-width="2.5" vector-effect="non-scaling-stroke"/></svg>`;

const FULL = [
  { id: 'now', h: 124, cls: 'nowc', html: `${hd('Now · warm-up', 'Warm-up', true)}<div class="btns"><span class="pill" style="height:44px">Start warm-up</span><span class="pill dark" style="height:44px">Skip today</span></div>` },
  { id: 'am', h: 212, cls: 'day red', html: `${hd('Friday · today · A.M.', 'Legs [A]', true)}<i>Barbell Squat day</i>${ex('Barbell Squat', '4 × 6 · 245 lb', faces('', '', 's'))}${ex('Romanian Deadlift', '4 × 8 · 205 lb', faces('', 'y'))}` },
  { id: 'pm', h: 262, cls: 'day', html: `${hd('Friday · today · P.M.', 'Legs [B]')}<i>Belt Squat day</i>${ex('Belt Squat', '3 × 10 · 140 lb', faces('', 's'))}${ex('Leg Curl', '3 × 12 · 90 lb')}${ex('Standing Calf Raise', '3 × 15 · 135 lb')}` },
  { id: 'muscles', h: 198, cls: 'fill', html: `${hd('This week', 'Sets by muscle')}<p class="m">Hard sets, most first</p>${bars([100, 100, 84, 68, 50, 50])}` },
];
const RIVER = [
  { id: 'ready', col: 0, h: 226, html: `${hd('Readiness · estimate', '80 of 100')}<div class="big">80 <small>/ 100</small></div>${spark('0,30 16,24 32,27 48,16 64,21 80,12 100,8')}<p>Upper back ready today; quads tomorrow.</p>` },
  { id: 'run', col: 1, h: 112, html: `${hd('Next run · Tue', 'Easy 4.0 mi')}<p>Even pace</p>` },
  { id: 'body', col: 0, h: 150, html: `${hd('Body weight · Wed', '176.8 lb')}${spark('0,26 20,22 40,28 60,18 80,20 100,14')}<p>Up 0.6 lb on a week.</p>` },
  { id: 'week', col: 1, h: 132, html: `${hd('This week', '64 sets done')}${bars([90, 20, 72, 6, 6, 6, 6], 'teal', 'mini')}` },
  { id: 'records', col: 0, h: 176, html: `${hd('Records', 'Squat 245 × 6')}<p>New best on Monday.</p>${bars([44, 52, 60, 66, 80, 100], '', 'mini')}` },
  { id: 'last', col: 1, h: 168, html: `${hd('Last lift · Wed', 'Push [A]')}<p>Bench 185 × 6, 6, 6, 5</p><p>12,480 lb moved</p>` },
  { id: 'coach', col: 0, h: 156, html: `${hd('Coach', 'Hold today')}<p>Sleep ran short twice this week. Add weight on Monday if both sessions move well.</p>` },
  { id: 'strength', col: 1, h: 128, html: `${hd('Strength', 'e1RM')}<div class="big">292</div><p class="m">squat, lb</p>` },
  { id: 'miles', col: 1, h: 140, html: `${hd('Miles', '4 of 8')}${bars([55, 0, 45, 0, 0, 0, 0], 'teal', 'mini')}<p>Long run Sunday.</p>` },
];
const ALL = [...FULL, ...RIVER];

// ---------------------------------------------------------------- Today's layouts: one frame per resting place
const VH = 470, TOP = 18, GAP = 10, CW = [187, 163], CX = [0, 195];
const box = (x, y, w, h, z, extra = {}) => ({ x, y, w, h, z, s: 1, o: 1, b: 1, ...extra });
// A card that has reached the top, `d` cards deep in its pile.
const piled = (x, w, h, z, d) => box(x, TOP - 9 * Math.min(d, 2), w, h, z, { s: 1 - 0.035 * Math.min(d, 2.4), b: 1 + 0.28 * Math.min(d, 2), o: d > 2 ? 0 : 1 });
const offsets = (hs) => hs.reduce((acc, h) => [...acc, acc[acc.length - 1] + h + GAP], [0]);
const fullAt = offsets(FULL.map((c) => c.h));

// The four full-width cards are the same pile in the three stacks; once the river starts it is pushed off the top as one.
const fullCards = (k) => FULL.map((c, i) => {
  if (k >= FULL.length) {
    const f = piled(0, 358, FULL[FULL.length - 1].h, i + 1, FULL.length - 1 - i);
    return { ...f, y: f.y - 290 };
  }
  return i < k ? piled(0, 358, FULL[k].h, i + 1, k - i) : box(0, TOP + fullAt[i] - fullAt[k], 358, c.h, i + 1);
});

function twinFrames() {
  const cols = [0, 1].map((c) => RIVER.filter((r) => r.col === c));
  const at = cols.map((list) => offsets(list.map((r) => r.h)));
  const stops = [[0, 0], [1, 1], [2, 2]];                  // which card of each column is at the top
  const frames = [];
  for (let k = 0; k < FULL.length + stops.length; k++) {
    const full = fullCards(k);
    const river = RIVER.map((r, i) => {
      const c = r.col, j = cols[c].indexOf(r), z = 10 + i;
      if (k < FULL.length) return box(CX[c], TOP + fullAt[FULL.length] - fullAt[k] + at[c][j], CW[c], r.h, z);
      const top = stops[k - FULL.length][c];
      return j < top ? piled(CX[c], CW[c], cols[c][top].h, z, top - j) : box(CX[c], TOP + at[c][j] - at[c][top], CW[c], r.h, z);
    });
    frames.push([...full, ...river]);
  }
  return frames;
}

// Below the pile the river keeps its two columns; each card takes the full width as it arrives at the top.
function pourFrames() {
  return ALL.slice(0, 9).map((_, k) => {
    const out = [];
    let y = TOP;
    for (let i = 0; i < ALL.length; i++) {
      const c = ALL[i], river = c.col !== undefined;
      if (i < k) out[i] = piled(0, 358, ALL[k].h, i + 1, k - i);
      else if (i === k) { out[i] = box(0, TOP, 358, c.h, i + 1); y += c.h + GAP; }
      else if (!river) { out[i] = box(0, y, 358, c.h, i + 1); y += c.h + GAP; }
    }
    const col = [y, y];
    for (let i = Math.max(k + 1, FULL.length); i < ALL.length; i++) {
      const c = ALL[i];
      out[i] = box(CX[c.col], col[c.col], CW[c.col], c.h, i + 1);
      col[c.col] += c.h + GAP;
    }
    return out;
  });
}

// The river paired off into rows of one height.
function rowFrames() {
  const rows = [];
  for (let i = 0; i < RIVER.length; i += 2) rows.push(RIVER.slice(i, i + 2));
  const hs = rows.map((r) => Math.max(...r.map((c) => c.h)) - (r.length > 1 ? 20 : 0));
  const at = offsets(hs);
  const frames = [];
  for (let k = 0; k < FULL.length + rows.length - 2; k++) {
    const full = fullCards(k);
    const river = RIVER.map((_, i) => {
      const r = Math.floor(i / 2), alone = rows[r].length === 1;
      const x = alone ? 0 : CX[i % 2], w = alone ? 358 : CW[i % 2], z = 10 + r, top = k - FULL.length;
      if (k < FULL.length) return box(x, TOP + fullAt[FULL.length] - fullAt[k] + at[r], w, hs[r], z);
      return r < top ? piled(x, w, hs[top], z, top - r) : box(x, TOP + at[r] - at[top], w, hs[r], z);
    });
    frames.push([...full, ...river]);
  }
  return frames;
}

// One card open, the others folded to their titles. A river pair stays side by side unless one of the two is open.
function focusFrames() {
  const H = 50;
  const rows = FULL.map((c) => [c]);
  for (let i = 0; i < RIVER.length; i += 2) rows.push(RIVER.slice(i, i + 2));
  return ALL.map((open) => {
    const at = new Map();
    let y = 0, openAt = 0;
    rows.forEach((row) => {
      if (row.length === 1 || row.includes(open)) {
        row.forEach((c) => {
          const h = c === open ? c.h : H;
          if (c === open) openAt = y;
          at.set(c, [0, y, 358, h]);
          y += h + 8;
        });
      } else {
        row.forEach((c, i) => at.set(c, [CX[i], y, CW[i], H]));
        y += H + 8;
      }
    });
    const end = Math.ceil(Math.max(0, y - 8 - VH + 4) / (H + 8)) * (H + 8);
    const shift = clamp(openAt - 2 * (H + 8), 0, end);
    return ALL.map((c, i) => {
      const [x, top, w, h] = at.get(c);
      return box(x, top - shift + 4, w, h, i + 1);
    });
  });
}

// Three shelves; each stop moves one of them along.
function shelfFrames() {
  const shelves = [
    { y: 2, h: 206, ids: ['now', 'am', 'pm'], w: 268 },
    { y: 218, h: 150, ids: ['muscles', 'ready', 'body'], w: 226 },
    { y: 378, h: 88, ids: ['week', 'run', 'records', 'last', 'coach', 'strength', 'miles'], w: 150 },
  ];
  const stops = [[0, 0, 0], [1, 0, 0], [2, 0, 0], [2, 1, 0], [2, 2, 0], [2, 2, 2], [2, 2, 4]];
  return stops.map((at) => ALL.map((c) => {
    const s = shelves.findIndex((sh) => sh.ids.includes(c.id)), sh = shelves[s], j = sh.ids.indexOf(c.id);
    const end = sh.ids.length * (sh.w + 8) - 8 - 358;
    return box(j * (sh.w + 8) - Math.min(at[s] * (sh.w + 8), end), sh.y, sh.w, sh.h, j + 1);
  }));
}

const TODAY = { wallet: twinFrames, deck: pourFrames, fan: rowFrames, beads: focusFrames, belt: shelfFrames };

class Today {
  constructor(layer) {
    this.layer = layer;
    let held = null;
    const scale = () => layer.getBoundingClientRect().width / 390 || 1;
    layer.addEventListener('pointerdown', (e) => { this.auto = false; this.glide = null; held = { x: e.clientX, y: e.clientY, u: this.u }; layer.setPointerCapture(e.pointerId); });
    layer.addEventListener('pointermove', (e) => {
      if (!held) return;
      const dx = (held.x - e.clientX) / scale(), dy = (held.y - e.clientY) / scale();
      this.show(clamp(held.u + (Math.abs(dx) > Math.abs(dy) ? dx : dy) / 150, 0, this.frames.length - 1));
    });
    const up = () => { if (!held) return; const from = held.u; held = null; const moved = this.u - from; this.go(clamp(Math.round(this.u + Math.sign(moved) * 0.3), 0, this.frames.length - 1), 350); };
    layer.addEventListener('pointerup', up);
    layer.addEventListener('pointercancel', up);
  }
  use(concept) {
    this.layer.innerHTML = '';
    this.layer.dataset.c = concept;
    this.frames = TODAY[concept]();
    this.cards = ALL.map((c) => new A(this.layer, c.html, `card id-${c.id} ${c.cls || ''}`));
    Object.assign(this, { u: -1, glide: null, auto: true, wait: 0, dir: 1, at: 0 });
    this.show(0);
  }
  show(u) {
    this.u = u;
    const k = Math.floor(u), t = u - k, a = this.frames[k], b = this.frames[Math.min(k + 1, this.frames.length - 1)];
    this.cards.forEach((card, i) => {
      const f = {};
      for (const key of ['x', 'y', 'w', 'h', 's', 'o', 'b']) f[key] = a[i][key] + (b[i][key] - a[i][key]) * t;
      f.z = a[i].z;
      card.set(f);
    });
  }
  go(to, ms) { this.glide = { from: this.u, to, ms, t: 0 }; }
  tick(dt) {
    if (this.glide) {
      const g = this.glide;
      g.t += dt;
      const k = clamp(g.t / g.ms);
      this.show(g.from + (g.to - g.from) * E.io(k));
      if (k === 1) this.glide = null;
    } else if (this.auto && (this.wait += dt) > 1200) {
      this.wait = 0;
      if (this.at + this.dir >= this.frames.length || this.at + this.dir < 0) this.dir *= -1;
      this.at += this.dir;
      this.go(this.at, 750);
    }
  }
}

// ---------------------------------------------------------------- the workout
const WARM = [[135, 5], [185, 3], [205, 2]];
const SETS = [[245, 6, 8], [245, 6, 8.5], [225, 8, 8], [225, 8, 8]];
const X = 73, W = 301, CT = 448;

const tick = (on, n) => `<span class="sq${on ? ' on' : ''}">${on ? '✓' : n}</span>`;
const line = (s, i) => (s.done ? `${tick(true)}<span>Set ${i + 1} · ${s.w} × ${s.reps} · RPE ${s.rpe}</span>` : `${tick(false, i + 1)}<span>Set ${i + 1} · ${s.w} lb × ${s.reps}</span>`);
const editor = (s) => `<div class="reps">REPS<span><i data-rep="-1">−</i>${s.reps}<i data-rep="1">+</i></span></div><div class="rpe">${[7, 7.5, 8, 8.5, 9, 9.5, 10].map((n) => `<i class="${s.done && n === s.rpe ? 'on' : ''}">${n}</i>`).join('')}</div>`;
const warmFull = () => `<div class="band"><b>Warm-up · 3 of 3</b><b>Skip</b></div>${WARM.map(([w, r], i) => (i < 2
  ? `<div class="wr done">${tick(true)}<span>W${i + 1} ${w} lb × ${r}</span></div>`
  : `<div class="wr open"><div>${tick(false, 3)}<span>W3 · ${r} reps</span></div><div class="wnum">${w}<small>lb</small></div><div class="wbar"></div><div class="per">per side 45 · 35</div></div>`)).join('')}`;

class Workout {
  constructor(root, captions) {
    Object.assign(this, { root, captions });
    this.hero = new A(root.querySelector('.herohost'), '', 'hero');
    this.hero.el.append(...root.querySelector('.heroparts').children);
    this.numA = new A(root.querySelector('.num'), '', 'count');
    this.layer = root.querySelector('.layer');
    this.log_ = root.querySelector('.logbtn');
    this.layer.addEventListener('click', (e) => this.tap(e));
    this.log_.addEventListener('click', () => { if (!this.busy) { this.stop(); this.log(); } });
    let x0 = null;
    this.layer.addEventListener('pointerdown', (e) => { x0 = e.clientX; });
    this.layer.addEventListener('pointerup', (e) => {
      const dx = e.clientX - x0;
      if (this.busy || this.concept !== 'belt' || this.s.phase === 'warm' || Math.abs(dx) < 30) return;
      this.stop();
      this.swiped = true;
      this.openSet(clamp(this.s.open - Math.sign(dx), 0, SETS.length - 1));
    });
  }

  use(concept) {
    this.concept = concept;
    this.layer.innerHTML = '';
    this.layer.dataset.c = concept;
    this.warm = new A(this.layer, '', 'card warm');
    const ramp = new A(this.warm.el, warmFull(), 'inner');
    this.warmSum = new A(this.warm.el, `<div class="sum">${tick(true)}<span>Warm-up sets · 3 of 3</span></div>`, 'inner lid');
    const wb = new Sleeve(ramp.el.querySelector('.wbar'), 250, 62);
    wb.show(205);
    this.cards = SETS.map(() => new A(this.layer, '<div class="top"></div><div class="body"></div>', 'card set'));
    this.extra = [];
    if (concept === 'beads') this.extra = ['W', 1, 2, 3, 4].map(() => new A(this.layer, '', 'bead'));
    if (concept === 'belt') this.extra = ['W', 1, 2, 3, 4].map((n) => new A(this.layer, n, 'bdot'));
    if (concept === 'fan') this.extra = [new A(this.layer, '', 'card donebar')];
    if (concept === 'deck') this.extra = [new A(this.layer, '', 'tag')];
    const over = this.root.querySelector('.over');
    over.innerHTML = '';
    this.rest = new A(over, '<div class="kick">Rest</div><div class="clock">2:59</div><p class="next"></p><span class="pill dark">Ready early</span>', 'card restsheet');
    this.bar = this.root.querySelector('.herobar');
    this.bar.innerHTML = '';
    this.sleeve = new Sleeve(this.bar, 301, 96);
    this.preset('warm');
  }

  stop() { timers = timers.filter((t) => t.own !== this); this.auto = false; }
  after(ms, fn) { later(ms, fn); timers[timers.length - 1].own = this; }

  preset(name) {
    this.busy = false;
    const sets = SETS.map(([w, reps, rpe]) => ({ w, reps, rpe, done: false }));
    this.s = { phase: name === 'warm' ? 'warm' : 'sets', sets, open: 0, fan: false };
    if (name === 'reopen') { sets[0].done = sets[1].done = true; this.s.open = 2; }
    this.rest.set({ x: 10, y: 850, w: 370, h: 300, o: 0, z: 60 });
    this.weight = null;
    this.apply(0);
  }

  current() { const i = this.s.sets.findIndex((s) => !s.done); return i < 0 ? SETS.length - 1 : i; }

  apply(ms = 650) {
    const s = this.s, warm = s.phase === 'warm';
    const L = this[this.concept](s, warm);
    const late = this.concept === 'beads';
    this.warm.to(L.warm, ms, 0, E.io, late);
    const full = L.warmFull ?? warm;
    this.warmSum.to({ y: full ? -62 : 0 }, ms * 0.55, full ? 0 : ms * 0.35);
    this.cards.forEach((card, i) => {
      const set = s.sets[i], open = !warm && s.open === i;
      card.el.querySelector('.top').innerHTML = line(set, i);
      const body = card.el.querySelector('.body');
      if (open) body.innerHTML = editor(set);
      else if (this.concept === 'belt') body.innerHTML = set.done
        ? `<div class="result"><b>${set.reps}</b> reps<small>RPE ${set.rpe} · ${set.w} lb</small></div>`
        : `<div class="result todo"><b>${set.reps}</b> reps<small>planned · ${set.w} lb</small></div>`;
      card.el.classList.toggle('open', open);
      card.el.classList.toggle('under', this.concept === 'deck' && !warm && i < s.open);
      card.el.classList.toggle('done', set.done);
      card.el.classList.toggle('now', !warm && !open && i === this.current());
      card.to(L.sets[i], ms, Math.min(i, 3) * (ms ? 25 : 0), late ? E.io : open ? E.back : E.io, late);
    });
    this.warm.el.classList.toggle('under', this.concept === 'deck' && !warm);
    this.decorate(ms);
    const covered = ['wallet', 'deck', 'fan'].includes(this.concept);
    if (covered) this.hero.to({ o: warm ? 0 : 1, y: 0 }, ms ? 1 : 0, warm && ms ? ms : 0);
    else this.hero.to({ o: warm ? 0 : 1, y: warm ? -30 : 0 }, ms * 0.7, warm ? 0 : ms * 0.25);
    const weight = warm ? WARM[2][0] : s.sets[s.open].w;
    if (weight !== this.weight) {
      const from = this.weight ?? weight;
      this.numA.set({ n: from });
      this.numA.to({ n: weight }, ms ? ms + 100 : 0, ms ? 150 : 0);
      this.sleeve.show(weight, ms ? ms + 100 : 0);
      this.root.querySelector('.perline').textContent = `per side ${PER[weight].join(' · ')}`;
      this.weight = weight;
    }
    const open = s.sets[s.open];
    this.log_.textContent = warm ? '✓ Log warm-up set 3' : open.done ? `✓ Save set ${s.open + 1}` : `✓ Log set ${s.open + 1}`;
  }

  decorate(ms) {
    const s = this.s, warm = s.phase === 'warm', cur = this.current();
    if (this.concept === 'beads') {
      const by = warm ? 222 : CT;
      this.extra.forEach((b, i) => {
        const set = i ? s.sets[i - 1] : null, done = i ? set.done : !warm, open = i ? !warm && s.open === i - 1 : warm;
        b.el.className = `a bead${done ? ' done' : ''}${open ? ' open' : ''}`;
        b.el.innerHTML = i ? `<b>${done ? `✓ ${set.reps}` : i}</b><small>${set.w}</small>` : `<b>${done ? '✓' : 'W'}</b><small>warm</small>`;
        b.to({ x: X + i * 62, y: by, w: 53, h: 48, o: 1, z: 30 }, ms);
      });
    }
    if (this.concept === 'belt') {
      this.extra.forEach((d, i) => {
        const done = i ? s.sets[i - 1].done : !warm, on = i ? !warm && s.open === i - 1 : warm;
        d.el.className = `a bdot${done ? ' done' : ''}${on ? ' on' : ''}`;
        d.to({ x: X + 38 + i * 48, y: warm ? 684 : CT + 176, w: 34, h: 34, o: 1, z: 30 }, ms);
      });
    }
    if (this.concept === 'fan') {
      const n = s.sets.filter((x) => x.done).length;
      const show = !warm && !s.fan && s.open === cur;
      this.extra[0].el.innerHTML = `${tick(true)}<span>Warm-up${n ? ` + ${n} set${n > 1 ? 's' : ''}` : ''} done</span><span class="chev">▾</span>`;
      this.extra[0].set({ x: X, y: CT, w: W, h: 44, z: 25 }).to({ o: show ? 1 : 0 }, 1, show ? ms * 0.85 : 0);
    }
    if (this.concept === 'deck') {
      const n = warm ? 0 : s.open;
      this.extra[0].el.textContent = n ? `${n} set${n > 1 ? 's' : ''} under · tap to go back` : 'warm-up under';
      this.extra[0].to({ x: X + (W - 180) / 2, y: CT - 2, w: 180, h: 22, o: warm ? 0 : 1, z: 25 }, ms);
    }
  }

  wallet(s, warm) {
    if (warm) return { warm: box(X, 222, W, 334, 1), sets: s.sets.map((_, i) => box(X, 566 + i * 38, W, 48, 2 + i)) };
    let y = CT + 28;
    const sets = s.sets.map((_, i) => {
      const open = s.open === i, f = box(X, y, W, open ? 140 : 46, 2 + i);
      y += open ? 144 : 29;
      return f;
    });
    return { warm: box(X, CT, W, 46, 1), sets };
  }

  deck(s, warm) {
    if (warm) return { warm: box(X, 222, W, 334, 1), sets: s.sets.map((_, i) => box(X, 566 + i * 10, W, 48, 8 - i, { s: 1 - 0.03 * i })) };
    const front = CT + 30;
    const under = (d, z) => box(X, front - 10 * Math.min(d, 3), W, 60, z, { s: 1 - 0.045 * Math.min(d, 3), b: 1 + 0.22 * Math.min(d, 3), o: d > 3 ? 0 : 1 });
    const sets = s.sets.map((_, i) => {
      if (i < s.open) return under(s.open - i, 10 + i);
      if (i === s.open) return box(X, front, W, 142, 20);
      const d = i - s.open - 1;
      return box(X, front + 150 + d * 9, W, 44, 18 - d, { s: 1 - 0.035 * d, o: d > 2 ? 0 : 1 });
    });
    return { warm: under(s.open + 1, 5), warmFull: false, sets };
  }

  fan(s, warm) {
    if (warm) return { warm: box(X, 222, W, 334, 1), sets: s.sets.map((_, i) => box(X, 566 + i * 38, W, 48, 2 + i)) };
    const cur = this.current();
    if (s.fan || s.open < cur) {
      // Fanned out: every set finished and the one in progress, the picked one opened among them.
      let y = s.open < cur ? CT - 2 : CT + 4;
      const row = (h, z, extra) => { const f = box(X, y, W, h, z, extra); y += h + 5; return f; };
      const w = row(s.open < cur ? 30 : 42, 2);
      const sets = s.sets.map((_, i) => (i <= cur ? row(!s.fan && s.open === i ? 138 : s.open < cur ? 36 : 44, 3 + i) : box(X, 730 + i * 8, W, 44, 2, { o: 0 })));
      return { warm: w, sets };
    }
    const lip = (k) => box(X, CT + 4 + 5 * k, W, 44, 2 + k, { s: 0.96 + 0.008 * k });
    let after = 0;
    const sets = s.sets.map((_, i) => {
      if (i < cur) return lip(i + 1);
      if (i === cur) return box(X, CT + 60, W, 142, 20);
      return box(X, CT + 208 + 9 * after, W, 44, 18 - after++, { s: 1 - 0.035 * (after - 1) });
    });
    return { warm: lip(0), warmFull: false, sets };
  }

  beads(s, warm) {
    const bx = (i) => X + i * 62 + 26 - W / 2;
    const inBead = (i, y, h, z) => box(bx(i), y, W, h, z, { s: 0.16, o: 0 });
    const beadY = warm ? 222 : CT;
    const sets = s.sets.map((_, i) => (!warm && s.open === i ? box(X, CT + 58, W, 142, 20) : inBead(i + 1, beadY + 4, 142, 10)));
    return { warm: warm ? box(X, 280, W, 334, 5) : inBead(0, CT + 4, 334, 5), warmFull: true, sets };
  }

  belt(s, warm) {
    const f = warm ? 0 : s.open + 1, w = 249, y = warm ? 222 : CT + 6;
    const at = (i) => X + 26 + (i - f) * (w + 8);
    const side = (i) => (i === f ? {} : { s: 0.94, b: 0.82 });
    return {
      warm: box(at(0), y, w, warm ? 334 : 164, 3, side(0)),
      warmFull: warm,
      sets: s.sets.map((_, i) => box(at(i + 1), y, w, 164, 2, side(i + 1))),
    };
  }

  // ---------- what the buttons do ----------
  say(text) { this.captions.textContent = text; }

  log() {
    if (this.busy) return;
    const s = this.s;
    if (s.phase === 'warm') {
      this.say('Last warm-up logged: it folds away and set 1 takes over. The bar loads from 205 to 245.');
      s.phase = 'sets';
      s.open = 0;
      this.apply(800);
      return;
    }
    const set = s.sets[s.open];
    if (set.done) {
      this.say(`Saved. Back to set ${this.current() + 1}.`);
      s.open = this.current();
      s.fan = false;
      this.apply(650);
      return;
    }
    this.busy = true;
    const n = s.open + 1;
    this.say(`Set ${n} logged.`);
    set.done = true;
    this.apply(300);
    if (n === SETS.length) { this.busy = false; return; }
    this.rest.el.querySelector('.next').textContent = `Next · set ${n + 1} · ${s.sets[n].w} lb × ${s.sets[n].reps}`;
    this.after(450, () => this.rest.set({ o: 1 }).to({ y: 420 }, 320, 0, E.out));
    this.after(1500, () => this.rest.to({ y: 850 }, 300));
    this.after(1800, () => {
      this.rest.to({ o: 0 }, 0);
      this.say(`Rest over: set ${n} makes way for set ${n + 1}.`);
      s.open = this.current();
      this.busy = false;
      this.apply(750);
    });
  }

  openSet(i) {
    if (this.busy || this.s.phase === 'warm' || i === this.s.open && !this.s.fan) return;
    const old = this.s.sets[i].done;
    this.say(old ? `Back to set ${i + 1}, open to edit.` : `Set ${i + 1}.`);
    this.s.open = i;
    this.s.fan = false;
    this.apply(700);
  }

  rep(d) {
    const set = this.s.sets[this.s.open];
    set.reps = Math.max(1, set.reps + d);
    this.apply(250);
  }

  fanOut() { this.say('Tap the bar: the finished sets fan out.'); this.s.fan = true; this.s.open = this.current(); this.apply(600); }

  tap(e) {
    if (this.swiped) { this.swiped = false; return; }
    if (this.busy) return;
    const rep = e.target.closest('[data-rep]');
    const bar = e.target.closest('.donebar');
    const i = this.cards.findIndex((c) => c.el.contains(e.target));
    const bead = ['bead', 'bdot'].some((k) => e.target.closest(`.${k}`)) ? this.extra.findIndex((b) => b.el.contains(e.target)) : -1;
    if (!rep && !bar && i < 0 && bead < 0 && !e.target.closest('.warm, .tag')) return;
    this.stop();
    if (rep) return this.rep(+rep.dataset.rep);
    if (bar) return this.fanOut();
    if (bead > 0) return this.openSet(bead - 1);
    if (this.s.phase === 'warm') return;
    if (this.concept === 'deck') {
      // Only the front card and the pile are in reach: each tap on the pile pulls back one more.
      const pile = e.target.closest('.tag') || e.target.closest('.warm') || (i >= 0 && i < this.s.open);
      if (pile) return this.openSet(Math.max(0, this.s.open - 1));
    }
    if (i >= 0) this.openSet(i);
  }

  // ---------- playing itself ----------
  reopenSteps() {
    const open = this.concept === 'deck'
      ? [[1200, () => this.openSet(1)], [1200, () => this.openSet(0)]]
      : this.concept === 'fan' ? [[1200, () => this.fanOut()], [1400, () => this.openSet(0)]] : [[1200, () => this.openSet(0)]];
    return [...open, [1500, () => { this.say('One more rep.'); this.rep(1); }], [1100, () => this.log()]];
  }

  run(steps, then) {
    this.stop();
    this.auto = true;
    let at = 0;
    steps.forEach(([wait, fn]) => { at += wait; this.after(at, fn); });
    if (then) this.after(at + 2600, then);
  }

  play(which) {
    if (which === 'warm') { this.preset('warm'); this.say('The last warm-up set, about to be logged.'); this.run([[1100, () => this.log()]]); }
    else if (which === 'next') { this.preset('sets1'); this.say('Set 1, about to be logged.'); this.run([[1000, () => this.log()]]); }
    else if (which === 'reopen') { this.preset('reopen'); this.say('Two sets done, set 3 in progress.'); this.run(this.reopenSteps()); }
    else {
      this.preset('warm');
      this.say('Warm-up, last set.');
      this.run([[1400, () => this.log()], [2000, () => this.log()], [3400, () => this.log()], ...this.reopenSteps().map(([w, f], i) => [i ? w : w + 2400, f])], () => this.play('all'));
    }
  }
}

// ---------------------------------------------------------------- the phones and the page
const statusBar = (colour = 'var(--ink)') => `<div class="abs status" style="color:${colour}"><span>7:48</span><span>▾◢▮</span></div>`;
const nav = '<div class="abs nav"><span>◀</span><span>●</span><span>■</span></div>';

document.getElementById('today').innerHTML = `${statusBar('#fff')}<div class="abs film"></div><div class="abs head"><div class="t">Friday, Legs [A], week 1 of 6</div><div class="t">Today</div></div><div class="abs drawer"></div><div class="abs grab"></div>
  <div class="card abs dayrow"><div class="kick">The day</div><div class="beads">${[['Check-in', 'done'], ['Warm-up', 'now'], ['A.M. lift', ''], ['P.M. lift', '']].map(([n, c]) => `<span class="${c}"><i></i>${n}</span>`).join('')}</div></div>
  <div class="abs view"><div class="layer"></div></div>
  <div class="tabbar"><b>☀ Today</b><span>▦</span><span>∿</span><span>↗</span><span>☰</span></div>${nav}`;

const work = document.getElementById('work');
work.classList.add('work');
work.innerHTML = `${statusBar()}
  <div class="abs round" style="left:13px;top:53px">‹</div><div class="abs m" style="left:62px;top:56px;font-size:11px">Legs [A] A.M.</div><div class="abs t" style="left:62px;top:72px;font-size:22px">12:40 in</div>
  <div class="abs round" style="left:286px;top:53px">▦</div><div class="abs round" style="left:336px;top:53px">✓</div><div class="abs rule"></div>
  <div class="abs rail-box" style="top:115px;background:var(--ink);color:var(--paper)">✓</div><div class="abs rail-line" style="top:150px;height:228px;background:var(--ink)"></div>
  <div class="abs rail-box" style="top:383px;border-color:var(--red);background:var(--red);color:#fff">1</div><div class="abs rail-line" style="top:429px;height:218px"></div>
  <div class="abs rail-box" style="top:653px">2</div><div class="abs t" style="left:6px;top:688px;width:56px;font-size:9px;text-align:center">Romanian deadlift</div>
  <div class="abs t" style="left:73px;top:122px;font-size:36px">Barbell Squat</div>
  <div class="abs round" style="left:73px;top:170px;width:36px;height:36px">i</div><div class="abs round" style="left:117px;top:170px;width:36px;height:36px">⇆</div>
  <div class="herohost"></div>
  <div class="heroparts">
    <div class="abs m" style="left:73px;top:220px;font-size:12px">Last time 245 lb: 6</div>
    <div class="abs stepper" style="top:250px"><span class="round">−</span><span class="num"></span><span class="round">+</span></div>
    <div class="abs herobar"></div>
    <div class="abs m perline" style="left:73px;width:301px;top:428px;font-size:12px;text-align:center"></div>
  </div>
  <div class="abs view"><div class="layer"></div></div>
  <div class="over"></div>
  <button class="abs pill logbtn"></button>${nav}`;

const fit = () => document.querySelectorAll('.fit').forEach((f) => { f.firstElementChild.style.transform = `scale(${f.clientWidth / 390})`; });
addEventListener('resize', fit);
fit();

let today, workout, concept;
const choose = (c, play = 'all') => {
  concept = c;
  timers = [];
  running.clear();
  document.getElementById('blurb').textContent = CONCEPTS[c].blurb;
  document.querySelectorAll('[data-c-pick]').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.cPick === c)));
  today.use(c);
  workout.use(c);
  workout.play(play);
};

document.getElementById('picks').innerHTML = Object.entries(CONCEPTS).map(([k, v], i) => `<button data-c-pick="${k}">${i + 1} · ${v.name}</button>`).join('');
document.querySelectorAll('[data-c-pick]').forEach((b) => b.addEventListener('click', () => choose(b.dataset.cPick)));
document.querySelectorAll('[data-play]').forEach((b) => b.addEventListener('click', () => workout.play(b.dataset.play)));
document.getElementById('slow').addEventListener('click', (e) => { slow = !slow; e.currentTarget.setAttribute('aria-pressed', String(slow)); });

let playing;
document.querySelectorAll('[data-snd]').forEach((b) => b.addEventListener('click', () => {
  playing?.pause();
  playing = new Audio(`sounds/${b.dataset.snd}.mp3`);
  playing.play().catch(() => {});
}));

document.fonts.ready.then(() => {
  today = new Today(document.querySelector('#today .layer'));
  workout = new Workout(document.getElementById('work'), document.getElementById('caption'));
  const [hash, ...flags] = location.hash.slice(1).split('.');
  choose(CONCEPTS[hash] ? hash : 'wallet', ['warm', 'next', 'reopen'].find((p) => flags.includes(p)) || 'all');
  // "#name.still" holds the clock so that a script can step it frame by frame.
  const still = flags.includes('still');
  const frame = (dt) => { advance(dt); today.tick(dt); };
  window.step = (ms) => { for (let t = 0; t < ms; t += 16) frame(16); };
  window.lab = { today, workout, choose };
  let before = performance.now();
  const loop = (t) => {
    const dt = Math.min(50, t - before) * (slow ? 0.25 : 1);
    before = t;
    if (!still) frame(dt);
    requestAnimationFrame(loop);
  };
  requestAnimationFrame(loop);
});
