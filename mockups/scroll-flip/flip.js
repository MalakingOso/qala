// Three motions. Stack follows the scroll and collects passed cards into a pile; Deal and Turnover change a screenful at a time.
const BLURB = {
  stack: '1, Stack. Scroll as usual. A card that reaches the top stays there and the next one slides over it, so passed cards collect into a small pile. It always settles with a whole card on top.',
  deal: '2, Deal. A swipe throws the cards on screen off to one side, one after another, and deals the next screenful up from below. It follows your finger until you let go.',
  turn: '3, Turnover. Nothing scrolls. A swipe turns every card on screen over where it sits, in a wave, and they come round showing the next screenful.',
};

const faces = (...k) => `<span class="faces">${k.map((c) => `<i class="${c}"></i>`).join('')}</span>`;
const ex = (name, scheme, plates = '') => `<div class="ex"><span><b>${name}</b><small>${scheme}</small></span>${plates}</div>`;
const card = (inner, cls = '') => `<div class="card ${cls}">${inner}</div>`;
const bars = (hs, cls = '', box = 'bars') => `<div class="${box} ${cls}">${hs.map((h) => `<i style="height:${h}%"></i>`).join('')}</div>`;
const spark = (pts) => `<svg class="spark" viewBox="0 0 100 40" preserveAspectRatio="none"><polyline points="${pts}" fill="none" stroke="#ece4d6" stroke-width="2.5" vector-effect="non-scaling-stroke"/></svg>`;
const kick = (t, hot) => `<div class="kick${hot ? ' hot' : ''}">${t}</div>`;

// ---------- Today's cards ----------
const T = {
  now: { cls: 'now-card', html: `${kick('Now · warm-up', true)}<h3>Warm-up</h3><div class="btns"><span class="pill" style="height:44px">Start warm-up</span><span class="pill dark" style="height:44px;border:2px solid #5b4a39">Skip today</span></div>` },
  am: { cls: 'day red', html: `${kick('Friday · today · A.M.', true)}<h2 class="t">Legs [A]</h2><i>Barbell Squat day</i>${ex('Barbell Squat', '4 × 6 · 245 lb', faces('', '', 's'))}${ex('Romanian Deadlift', '4 × 8 · 185 lb', faces('', 'g'))}` },
  pm: { cls: 'day', html: `${kick('Friday · today · P.M.', true)}<h2 class="t">Legs [B]</h2><i>Belt Squat day</i>${ex('Belt Squat', '3 × 10 · 140 lb', faces('', 's'))}${ex('Leg Curl', '3 × 12 · 90 lb')}${ex('Standing Calf Raise', '3 × 15 · 135 lb')}` },
  muscles: { cls: 'fill', html: `<div><h3>Sets by muscle, this week</h3><p class="m">Hard sets, most first</p></div>${bars([100, 100, 84, 68, 50, 50])}` },
  run: { html: `${kick('Next run · Tuesday')}<h3>Easy run · 4.0 mi</h3><p>Even pace</p>` },
  week: { html: `${kick('This week')}<h3>64 sets done</h3>${bars([90, 20, 72, 6, 6, 6, 6], 'teal', 'mini')}` },
  ready: { html: `<div>${kick('Readiness · estimate')}<div class="big">80 <small>/ 100</small></div><p>28-day avg 73</p></div>${spark('0,30 16,24 32,27 48,16 64,21 80,12 100,8')}<p>Upper back ready today; chest, lats and quads ready tomorrow.</p>` },
  body: { html: `${kick('Body weight · Wed')}<h3>176.8 lb</h3>${spark('0,26 20,22 40,28 60,18 80,20 100,14')}<p>Up 0.6 lb on a week.</p>` },
  last: { html: `<div>${kick('Last lift · Wed')}<h3>Push [A]</h3></div><p>Bench 185 × 6, 6, 6, 5</p><p>12,480 lb moved</p>` },
  records: { html: `<div>${kick('Records')}<h3>Squat 245 × 6</h3><p>New best on Monday.</p></div>${bars([44, 52, 60, 66, 80, 100], '', 'mini')}` },
  strength: { html: `${kick('Strength')}<div class="big">292</div><p class="m">squat e1RM, lb</p>` },
  miles: { html: `<div>${kick('Miles')}<h3>4 of 8</h3></div>${bars([55, 0, 45, 0, 0, 0, 0], 'teal', 'mini')}<p>Long run Sunday.</p>` },
  coach: { html: `${kick('Coach')}<p>Sleep ran short twice this week. Hold the weights today.</p><p>Add weight on Monday if both sessions move well.</p>` },
  streak: { html: `${kick('Streak')}<div class="big">6</div><p>weeks on plan</p>` },
};

// ---------- the work sets ----------
const openSet = { cls: 'set open', html: `<div class="m" style="display:flex;gap:12px;align-items:center"><span class="sq">1</span>Set 1 · 245 lb × 6</div><p style="margin-top:4px"><i>Reps per set for next weight increase: <b>8</b></i></p><div class="reps">REPS<span><i>−</i>6<i>+</i></span></div><div class="rpe">${[7, 7.5, 8, 8.5, 9, 9.5, 10].map((n) => `<i>${n}</i>`).join('')}</div>` };
const set = (n, w, r) => ({ cls: 'set', html: `<span class="sq">${n}</span><span class="m">Set ${n} · ${w} lb × ${r}</span>` });
const S = [openSet, set(2, 245, 6), set(3, 245, 6), set(4, 245, 6), set(5, 225, 8), set(6, 225, 8), set(7, 185, 10), set(8, 185, 10), set(9, 185, '10+')];
const addSet = { cls: 'add', html: '+ Add set' };

// A screenful for Deal and Turnover: [card, x, y, w, h], from the top left of the card area. Every screenful fills the area.
const TODAY_PAGES = [
  [[T.now, 0, 0, 358, 124], [T.am, 0, 134, 358, 204], [T.run, 0, 348, 188, 122], [T.week, 196, 348, 162, 122]],
  [[T.pm, 0, 0, 358, 262], [T.muscles, 0, 272, 358, 198]],
  [[T.ready, 0, 0, 188, 274], [T.body, 0, 284, 188, 186], [T.last, 196, 0, 162, 202], [T.records, 196, 212, 162, 258]],
  [[T.strength, 0, 0, 162, 190], [T.miles, 0, 200, 162, 270], [T.coach, 170, 0, 188, 256], [T.streak, 170, 266, 188, 204]],
];
const rows = (cards, y0 = 0) => cards.map((c, i) => [c, 0, y0 + i * 65, 301, 57]);
const WORK_PAGES = [[[openSet, 0, 0, 301, 187], [S[1], 0, 195, 301, 57]], rows(S.slice(2, 6)), rows([...S.slice(6), addSet])];

// The same cards as one list for Stack: [card or pair, height].
const pair = (a, b) => ({ pair: [a, b] });
const TODAY_LIST = [[T.now, 124], [T.am, 212], [T.pm, 262], [T.muscles, 198], [pair(T.ready, T.run), 226], [pair(T.body, T.week), 170], [pair(T.records, T.last), 196], [pair(T.coach, T.strength), 176], [pair(T.miles, T.streak), 176]];
const WORK_LIST = [[openSet, 187], ...S.slice(1).map((s) => [s, 57]), [addSet, 57]];

// ---------- the engine ----------
const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v));
const ease = (t) => (t < 0.5 ? 4 * t ** 3 : 1 - (-2 * t + 2) ** 3 / 2);
const settle = (t) => 1 + 1.6 * (t - 1) ** 3 + 0.6 * (t - 1) ** 2;          // overshoots a hair, then sits
const ordered = (cards) => [...cards].sort((a, b) => a.y - b.y || a.x - b.x);
let option = 'stack', slow = false;

const make = (layer, c, w, h) => {
  const el = document.createElement('div');
  if (c.pair) {
    el.className = 'c row';
    el.innerHTML = c.pair.map((p) => card(p.html, p.cls || '')).join('');
  } else {
    el.className = `c card ${c.cls || ''}`;
    el.innerHTML = c.html;
  }
  Object.assign(el.style, { width: `${w}px`, height: `${h}px`, visibility: 'hidden' });
  layer.append(el);
  return el;
};

class Phone {
  constructor(root, { x, y, w, h, gap, list, pages, exit }) {
    Object.assign(this, { root, x, y, w, h, gap, exit });
    this.layer = root.querySelector('.layer');
    this.dots = root.querySelector('.dots');
    let top = 0;
    this.items = list.map(([c, height], i) => {
      const item = { el: make(this.layer, c, w, height), top, h: height };
      item.el.style.zIndex = i + 1;
      top += height + gap;
      return item;
    });
    // The list stops where its last cards fill the area, with a whole card at the top.
    this.last = Math.max(0, this.items.findIndex((it) => top - it.top <= h + gap));
    this.pages = pages.map((p) => p.map(([c, px, py, pw, ph]) => ({ el: make(this.layer, c, pw, ph), x: px, y: py, w: pw, h: ph })));
    this.listen();
    this.reset();
  }

  reset() {
    Object.assign(this, { s: 0, v: 0, page: 0, p: 0, to: null, goal: null, goalV: null, held: null, auto: !matchMedia('(prefers-reduced-motion: reduce)').matches, clock: 0, dir: 1, tween: null, index: 0 });
    const n = option === 'stack' ? 0 : this.pages.length;
    this.dots.innerHTML = '<i></i>'.repeat(n);
    this.render();
  }

  snapAt(s) {
    let best = 0;
    for (let i = 0; i <= this.last; i++) if (Math.abs(this.items[i].top - s) < Math.abs(this.items[best].top - s)) best = i;
    return this.items[best].top;
  }

  // dy is how far the finger has moved up, in the phone's own pixels.
  move(dy) {
    if (option === 'stack') { this.s = clamp(this.s + dy, -40, this.items[this.last].top + 40); return; }
    this.drag += dy;
    const to = this.page + Math.sign(this.drag);
    if (to < 0 || to >= this.pages.length || to === this.page) { this.to = null; this.p = 0; return; }
    this.to = to;
    this.p = clamp(Math.abs(this.drag) / 300);
  }

  release() {
    if (option === 'stack') { this.goal = this.snapAt(this.s + this.v * 120); return; }
    if (this.to === null) return;
    this.goal = this.p > 0.22 || Math.abs(this.v) > 0.5 ? 1 : 0;
  }

  grab() {
    this.auto = false;
    this.goal = this.goalV = null;
    this.tween = null;
    this.v = 0;
    if (option !== 'stack' && this.to !== null && this.p > 0.5) { this.page = this.to; this.p = 0; this.to = null; }
    this.drag = option !== 'stack' && this.to !== null ? Math.sign(this.to - this.page) * this.p * 300 : 0;
  }

  listen() {
    const scale = () => this.root.getBoundingClientRect().width / 390 || 1;
    let wheelEnd;
    this.layer.addEventListener('pointerdown', (e) => {
      this.grab();
      this.held = { y: e.clientY, t: e.timeStamp };
      this.layer.setPointerCapture(e.pointerId);
    });
    this.layer.addEventListener('pointermove', (e) => {
      if (!this.held) return;
      const d = (this.held.y - e.clientY) / scale();
      this.v = d / Math.max(8, e.timeStamp - this.held.t);
      this.held = { y: e.clientY, t: e.timeStamp };
      this.move(d);
    });
    const up = () => { if (this.held) { this.held = null; this.release(); } };
    this.layer.addEventListener('pointerup', up);
    this.layer.addEventListener('pointercancel', up);
    this.layer.addEventListener('wheel', (e) => {
      const dir = Math.sign(e.deltaY);
      // At either end the page takes the wheel back, so a phone never traps it.
      const end = option === 'stack' ? (dir < 0 ? this.s <= 0 : this.s >= this.items[this.last].top) : this.to === null && (dir < 0 ? this.page === 0 : this.page === this.pages.length - 1);
      if (end) return;
      e.preventDefault();
      if (!wheelEnd) this.grab();
      clearTimeout(wheelEnd);
      this.v = 0;
      this.move(e.deltaY);
      wheelEnd = setTimeout(() => { wheelEnd = 0; this.release(); }, 140);
    }, { passive: false });
  }

  // Plays itself: a beat of rest, one step, and back up again at the end.
  play(dt) {
    this.clock += dt;
    if (!this.tween) {
      if (this.clock < 1300) return;
      const stack = option === 'stack';
      const count = stack ? this.last + 1 : this.pages.length;
      const here = stack ? this.index : this.page;
      if (here + this.dir >= count || here + this.dir < 0) this.dir *= -1;
      if (stack) { this.index = here + this.dir; this.tween = { from: this.s, to: this.items[this.index].top, ms: 800 }; }
      else { this.to = this.page + this.dir; this.tween = { from: 0, to: 1, ms: option === 'deal' ? 950 : 1050 }; }
      this.clock = 0;
    }
    const t = clamp(this.clock / this.tween.ms);
    const value = this.tween.from + (this.tween.to - this.tween.from) * (option === 'stack' ? ease(t) : t);
    if (option === 'stack') this.s = value;
    else this.p = value;
    if (t === 1) { this.tween = null; this.clock = 0; if (option !== 'stack') this.land(1); }
  }

  land(p) {
    if (p === 1) this.page = this.to;
    this.to = null;
    this.p = 0;
    this.goal = null;
    this.v = 0;
  }

  tick(dt) {
    if (this.auto) this.play(dt);
    else if (this.goal !== null && !this.held) {
      // A critically damped spring to where it was let go.
      const now = option === 'stack' ? this.s : this.p;
      const k = option === 'stack' ? 0.00022 : 0.00014;
      let v = this.goalV ?? (option === 'stack' ? this.v : 0);
      v += ((this.goal - now) * k - v * 2 * Math.sqrt(k)) * dt;
      const next = now + v * dt;
      const done = Math.abs(this.goal - next) < (option === 'stack' ? 0.3 : 0.003) && Math.abs(v) < 0.02;
      this.goalV = done ? null : v;
      if (option === 'stack') { this.s = done ? this.goal : next; if (done) this.goal = null; }
      else { this.p = done ? this.goal : next; if (done) this.land(this.goal); }
    }
    this.render();
  }

  render() {
    const key = `${option}|${this.s.toFixed(2)}|${this.page}|${this.to}|${this.p.toFixed(4)}`;
    if (key === this.key) return;
    this.key = key;
    const stack = option === 'stack';
    this.items.forEach((it) => { if (!stack) it.el.style.visibility = 'hidden'; });
    this.pages.flat().forEach((c) => { c.el.style.visibility = 'hidden'; });
    if (stack) this.stack();
    else if (option === 'deal') this.deal();
    else this.turnover();
    const at = this.to !== null && this.p > 0.5 ? this.to : this.page;
    [...this.dots.children].forEach((d, i) => d.classList.toggle('on', i === at));
  }

  place(el, x, y, extra = '', z = null) {
    el.style.visibility = 'visible';
    el.style.transform = `translate3d(${this.x + x}px, ${this.y + y}px, 0) ${extra}`;
    if (z !== null) el.style.zIndex = z;
  }

  // Cards at the top stay there; each new one slides over the last, and the two before it show as a lip behind.
  stack() {
    const A = 18, LIP = 9;
    const list = this.items;
    let front = 0;
    while (front + 1 < list.length && list[front + 1].top <= this.s + 0.5) front++;
    const next = list[front + 1];
    const progress = next ? clamp((this.s - list[front].top) / (next.top - list[front].top)) : 0;
    const depth = front + progress;
    list.forEach((it, i) => {
      const flow = it.top - this.s + A;
      it.el.style.filter = 'none';
      it.el.style.clipPath = 'none';
      if (i > front) {
        if (flow > 900) { it.el.style.visibility = 'hidden'; return; }
        this.place(it.el, 0, flow);
        return;
      }
      const d = depth - i;
      if (d > 2.6) { it.el.style.visibility = 'hidden'; return; }
      const y = (i === 0 ? Math.max(flow, A) : A) - LIP * Math.min(d, 2);
      this.place(it.el, 0, y, `scale(${1 - 0.035 * Math.min(d, 2.4)})`);
      it.el.style.transformOrigin = '50% 0';
      it.el.style.filter = d > 0 ? `brightness(${1 + 0.28 * Math.min(d, 2)})` : 'none';
      // Nothing of a passed card may show below the one covering it.
      const over = list[i + 1];
      if (over && d > 0) {
        const visible = Math.max(30, over.top - this.s + A - y + 24);
        if (visible < it.h) it.el.style.clipPath = `inset(-20px -20px ${it.h - visible}px -20px)`;
      }
    });
  }

  // The screenful is thrown off one side, card after card, and the next one rises from below. Going back runs it in reverse.
  deal() {
    const back = this.to !== null && this.to < this.page;
    const [out, next, t] = this.to === null ? [this.page, null, 0] : back ? [this.to, this.page, 1 - this.p] : [this.page, this.to, this.p];
    ordered(this.pages[out]).forEach((c, i) => {
      const q = clamp((t - i * 0.05) / 0.42) ** 2;
      c.el.style.transformOrigin = '50% 100%';
      this.place(c.el, c.x + this.exit * q * 470, c.y - q * 20, `rotate(${this.exit * q * 8}deg)`, 20 - i);
    });
    if (next === null) return;
    ordered(this.pages[next]).forEach((c, i) => {
      const r = clamp((t - 0.36 - i * 0.07) / 0.42);
      if (r === 0) return;
      c.el.style.transformOrigin = '50% 0';
      this.place(c.el, c.x, c.y + (1 - settle(r)) * (860 - this.y - c.y), '', 10 + i);
    });
  }

  // Each card turns about its own upright axis: the screenful turns away edge-on in a wave, then the next one turns to face you.
  turnover() {
    const dir = this.to !== null && this.to < this.page ? -1 : 1;
    const draw = (page, start, incoming) => this.pages[page].forEach((c) => {
      const wave = (0.75 * (c.y / this.h) + 0.25 * (c.x / this.w)) * 0.2;
      const t = clamp((this.p - start - wave) / (incoming ? 0.42 : 0.34));
      if (incoming ? t === 0 : t === 1) return;
      const angle = (incoming ? -90 * (1 - t) ** 2 : 90 * t ** 2) * dir;
      const lift = Math.abs(Math.sin((angle * Math.PI) / 180));
      c.el.style.transformOrigin = '50% 50%';
      c.el.style.filter = lift > 0.01 ? `brightness(${1 + (incoming ? -0.35 : 0.4) * lift})` : 'none';
      this.place(c.el, c.x, c.y, `perspective(1100px) rotateY(${angle}deg) scale(${1 + 0.05 * lift})`, 5);
    });
    draw(this.page, 0, false);
    if (this.to !== null) draw(this.to, 0.35, true);
  }
}

// ---------- the phones ----------
const status = (colour = 'var(--ink)') => `<div class="abs status" style="color:${colour}"><span>7:48</span><span>▾◢▮</span></div>`;
const nav = '<div class="abs nav"><span>◀</span><span>●</span><span>■</span></div>';
const beads = (list) => `<div class="card abs dayrow"><div class="kick">The day</div><div class="beads">${list.map(([name, state]) => `<span class="${state}"><i></i>${name}</span>`).join('')}</div></div>`;

document.getElementById('today').innerHTML = `${status('#fff')}<div class="abs film"></div><div class="abs head"><div class="t">Friday, Legs [A], week 1 of 6</div><div class="t">Today</div></div><div class="abs drawer"></div><div class="abs grab"></div>
  ${beads([['Check-in', 'done'], ['Warm-up', 'now'], ['A.M. lift', ''], ['P.M. lift', '']])}<div class="layer"></div><div class="dots" style="top:250px"></div>
  <div class="tabbar"><b>☀ Today</b><span>▦</span><span>∿</span><span>↗</span><span>☰</span></div>${nav}`;

const work = document.getElementById('work');
work.classList.add('work');
work.innerHTML = `${status()}
  <div class="abs round" style="left:13px;top:53px">‹</div><div class="abs m" style="left:62px;top:56px;font-size:11px">Legs [A] A.M.</div><div class="abs t" style="left:62px;top:72px;font-size:22px">12:40 in</div>
  <div class="abs round" style="left:286px;top:53px">▦</div><div class="abs round" style="left:336px;top:53px">✓</div><div class="abs rule"></div>
  <div class="abs rail-box" style="top:115px;background:var(--ink);color:var(--paper)">✓</div><div class="abs rail-line" style="top:150px;height:228px;background:var(--ink)"></div>
  <div class="abs rail-box" style="top:383px;border-color:var(--red);background:var(--red);color:#fff">1</div><div class="abs rail-line" style="top:429px;height:218px"></div>
  <div class="abs rail-box" style="top:653px">2</div><div class="abs t" style="left:6px;top:688px;width:56px;font-size:9px;text-align:center">Romanian deadlift</div>
  <div class="abs t" style="left:73px;top:122px;font-size:36px">Barbell Squat</div>
  <div class="abs round" style="left:73px;top:170px;width:36px;height:36px">i</div><div class="abs round" style="left:117px;top:170px;width:36px;height:36px">⇆</div>
  <div class="abs m" style="left:73px;top:220px;font-size:12px">Last time 245 lb: 6</div><div class="abs t" style="left:73px;top:236px;font-size:18px;color:var(--red);text-transform:none">same</div>
  <div class="abs stepper" style="top:270px"><span class="round">−</span><span class="num">245</span><span class="round">+</span></div>
  <img class="abs bar-img" src="assets/bar.png" alt="A barbell loaded with 45, 45 and 10 a side">
  <div class="abs m" style="left:153px;top:446px;font-size:12px">per side 45 · 45 · 10</div>
  <div class="layer"></div><div class="dots" style="top:470px"></div>
  <div class="abs pill" style="left:13px;width:365px;top:728px;height:56px;font-size:21px;z-index:4">✓ Log set 1</div>${nav}`;

// The work sets live between the bar and the Log button: a plain edge there, nothing soft.
const layer = work.querySelector('.layer');
layer.style.clipPath = 'inset(466px 0 120px 66px)';

// ---------- page ----------
const fit = () => document.querySelectorAll('.fit').forEach((f) => { f.firstElementChild.style.transform = `scale(${f.clientWidth / 390})`; });
addEventListener('resize', fit);
fit();

let phones = [];
const choose = (o) => {
  option = o;
  document.getElementById('blurb').textContent = BLURB[o];
  document.querySelectorAll('[data-opt]').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.opt === o)));
  phones.forEach((p) => { p.key = null; p.reset(); });
};
document.querySelectorAll('[data-opt]').forEach((b) => b.addEventListener('click', () => choose(b.dataset.opt)));
document.getElementById('replay').addEventListener('click', () => choose(option));
document.getElementById('slow').addEventListener('click', (e) => { slow = !slow; e.currentTarget.setAttribute('aria-pressed', String(slow)); });

let playing;
document.querySelectorAll('[data-snd]').forEach((b) => b.addEventListener('click', () => {
  playing?.pause();
  playing = new Audio(`sounds/${b.dataset.snd}.mp3`);
  playing.play().catch(() => {});
}));

document.fonts.ready.then(() => {
  phones = [
    new Phone(document.getElementById('today'), { x: 16, y: 248, w: 358, h: 470, gap: 10, list: TODAY_LIST, pages: TODAY_PAGES, exit: -1 }),
    new Phone(work, { x: 73, y: 466, w: 301, h: 252, gap: 8, list: WORK_LIST, pages: WORK_PAGES, exit: 1 }),
  ];
  const hash = location.hash.slice(1).split('.')[0];
  choose(BLURB[hash] ? hash : 'stack');
  window.phones = phones;
  // "#name.still" holds the clock so that a script can step it frame by frame.
  const still = location.hash.endsWith('.still');
  window.step = (ms) => { for (let t = 0; t < ms; t += 16) phones.forEach((p) => p.tick(16)); };
  let before = performance.now();
  const tick = (now) => {
    const dt = Math.min(50, now - before) * (slow ? 0.25 : 1);
    before = now;
    if (!still) phones.forEach((p) => p.tick(dt));
    requestAnimationFrame(tick);
  };
  requestAnimationFrame(tick);
});
