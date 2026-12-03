import { expect, test } from "bun:test";

import {
  anchorFor,
  type Bar,
  blockModel,
  type Box,
  cameraCenter,
  centerShift,
  describe,
  frame,
  hitAt,
  inspectDay,
  type Level,
  LEVEL_BAR_MAX,
  MAX_BAR,
  monthOf,
  panAnchor,
  panStep,
  parseZ,
  QUIET,
  REST_H,
  SESSION_GAP,
  snapLevel,
  stepInspect,
  tableFor,
  zFromPinch,
} from "./loadZoom.ts";
import { sampleBlockWeeks } from "../store/sample.ts";
import type { WeekLoad } from "../store/types.ts";

const box: Box = { width: 300, height: 88 };
const restWeeks: WeekLoad[] = sampleBlockWeeks.map((w) => ({
  ...w,
  days: w.days.map((d) =>
    d.today
      ? { day: d.day, today: true, liftPlanned: 0, runPlanned: 0, liftDone: 0, runDone: 0 }
      : d
  ),
}));
const model = blockModel(sampleBlockWeeks);
const TODAY = 20;
const ppl = (yMax: number) => box.height / yMax;
const pieces = (f: ReturnType<typeof frame>, day: number) =>
  f.bars.filter((b) => b.layer === "day" && b.slot === day && b.kind !== "rest");
const SPEC = (b: Bar) => [b.x, b.y, b.w, b.h, b.fillH];

test("4-level layout geometry (Day, Week, Month, Block) and rest day", () => {
  // Day: side-by-side SESSION_GAP apart on baseline.
  const d0 = frame(model, { z: 0, anchor: TODAY }, box);
  const d0Bars = pieces(d0, TODAY);
  expect(d0Bars.map((b) => b.kind)).toEqual(["lift", "run"]);
  expect(d0Bars[0].x + d0Bars[0].w / 2).toBeCloseTo(box.width / 2 - SESSION_GAP / 2, 5);
  expect(d0Bars[1].x + d0Bars[1].w / 2).toBeCloseTo(box.width / 2 + SESSION_GAP / 2, 5);
  expect(d0Bars.every((b) => b.w === LEVEL_BAR_MAX[0] && b.cap === 1)).toBe(true);
  expect(d0Bars[0].fillH).toBeCloseTo(d0Bars[0].h, 9);
  expect(d0Bars[1].fillH).toBe(0);

  // Week: lift under run, fill shares match describe().
  const w1 = frame(model, { z: 1, anchor: TODAY }, box);
  const k1 = ppl(model.maxDay);
  expect(w1.window).toEqual({ start: 14, days: 7 });
  describe(sampleBlockWeeks[2].days).forEach((v, i) => {
    const day = model.days[14 + i];
    for (const p of pieces(w1, 14 + i)) {
      const size = p.kind === "lift" ? day.liftSize : day.runSize;
      const done = p.kind === "lift" ? v.liftDone : v.runDone;
      expect(p.h).toBeCloseTo(size * k1, 9);
      expect(p.fillH / p.h).toBeCloseTo(done / size, 9);
      expect(p.y + p.h).toBeCloseTo(box.height - (p.kind === "run" ? day.liftSize * k1 : 0), 9);
    }
  });

  // Month: 4-week window, clamping at ends, future fillH === 0, quiet flanks.
  const m2 = frame(model, { z: 2, anchor: TODAY }, box);
  expect(m2.window).toEqual({ start: 7, days: 28 });
  expect(m2.dividers.length).toBe(3);
  for (let abs = 7; abs < 35; abs++) {
    const wk = Math.floor(abs / 7);
    for (const p of pieces(m2, abs)) {
      expect(p.future).toBe(sampleBlockWeeks[wk].relation === "future");
      expect(p.opacity).toBeCloseTo(wk === 2 ? 1 : QUIET, 9);
      if (p.future) expect(p.fillH).toBe(0);
    }
  }
  expect(frame(model, { z: 2, anchor: 0 }, box).window.start).toBe(0);
  expect(frame(model, { z: 2, anchor: 41 }, box).window.start).toBe(14);
  expect(frame(model, { z: 0.5, anchor: TODAY }, box).today?.opacity).toBe(0);

  // Block: 6 weeks, lift under run.
  const b3 = frame(model, { z: 3, anchor: TODAY }, box);
  const weeks = b3.bars.filter((b) => b.layer === "week");
  expect(weeks.length).toBe(12);
  const k3 = ppl(model.maxWeek);
  model.weeks.forEach((w, i) => {
    const lift = weeks.find((b) => b.key === `w${i}-lift`)!;
    const run = weeks.find((b) => b.key === `w${i}-run`)!;
    expect(lift.h).toBeCloseTo(w.liftSize * k3, 9);
    expect(run.y + run.h).toBeCloseTo(lift.y, 9);
  });

  // Rest day renders one dash of REST_H.
  const rm = blockModel(restWeeks);
  const rBars = frame(rm, { z: 0, anchor: TODAY }, box).bars.filter((b) => b.slot === TODAY);
  expect(rBars.length === 1 && rBars[0].kind === "rest" && rBars[0].h === REST_H).toBe(true);
});

test("continuity across level boundaries and zoom sweep", () => {
  const e = 1e-4;
  for (const anchor of [0, TODAY, 41]) {
    for (const z of [0, 1, 2, 3]) {
      const lo = new Map(frame(model, { z: z - e, anchor }, box).bars.map((b) => [b.key, b]));
      const hi = new Map(frame(model, { z: z + e, anchor }, box).bars.map((b) => [b.key, b]));
      for (const [k, a] of lo) {
        const b = hi.get(k);
        if (!b) {
          expect(a.opacity).toBeLessThan(0.01);
          continue;
        }
        SPEC(a).forEach((v, i) => expect(Math.abs(v - SPEC(b)[i])).toBeLessThan(1));
        expect(Math.abs(a.opacity - b.opacity)).toBeLessThan(0.01);
      }
      for (const [k, b] of hi) {
        if (!lo.has(k)) expect(b.opacity).toBeLessThan(0.01);
      }
    }
    let prev = frame(model, { z: 0, anchor }, box);
    for (let i = 1; i <= 120; i++) {
      const next = frame(model, { z: i * 0.025, anchor }, box);
      const was = new Map(prev.bars.map((b) => [b.key, b]));
      for (const b of next.bars) {
        const a = was.get(b.key);
        if (!a) continue;
        expect(Math.abs(a.x - b.x)).toBeLessThan(75);
        expect(Math.abs(a.y - b.y)).toBeLessThan(20);
        expect(Math.abs(a.h - b.h)).toBeLessThan(20);
      }
      prev = next;
    }
  }
});

test("conservation: stacked day heights sum to Block week pieces without gaps", () => {
  for (const z of [2.1, 2.5, 2.85]) {
    const f = frame(model, { z, anchor: TODAY }, box);
    const k = box.height / f.yMax;
    for (const week of model.weeks) {
      for (const kind of ["lift", "run"] as const) {
        const ps = f.bars.filter((b) => b.layer === "day" && b.kind === kind && b.week === week.index);
        const want = kind === "lift" ? week.liftSize : week.runSize;
        const have = week.days.filter((d) => (kind === "lift" ? d.liftSize : d.runSize) > 0).length;
        if (ps.length === have) {
          expect(ps.reduce((t, b) => t + b.h, 0)).toBeCloseTo(want * k, 6);
        }
      }
    }
  }
  const f = frame(model, { z: 2.89, anchor: TODAY }, box);
  const of = (kind: "lift" | "run") =>
    f.bars.filter((b) => b.layer === "day" && b.kind === kind && b.week === 2)
      .sort((a, b) => a.slot - b.slot);
  const lifts = of("lift");
  const runs = of("run");
  expect(lifts[0].y + lifts[0].h).toBeCloseTo(box.height, 6);
  for (let i = 1; i < lifts.length; i++) expect(lifts[i].y + lifts[i].h).toBeCloseTo(lifts[i - 1].y, 6);
  expect(runs[0].y + runs[0].h).toBeCloseTo(box.height - model.weeks[2].liftSize * (box.height / f.yMax), 6);
  for (let i = 1; i < runs.length; i++) expect(runs[i].y + runs[i].h).toBeCloseTo(runs[i - 1].y, 6);
  expect([...lifts, ...runs].filter((b) => b.cap > 0.5).map((b) => b.key)).toEqual([`p${TODAY}-run`]);
});

test("no two pieces overlap across Day to Block zoom", () => {
  const overlap = (a: Bar, b: Bar) =>
    Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x) > 0.5 &&
    Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y) > 0.5;
  for (const anchor of [0, TODAY, 41]) {
    for (let i = 0; i <= 120; i++) {
      const f = frame(model, { z: i * 0.025, anchor }, box);
      const seen = f.bars.filter((b) => b.opacity > 0.02 && b.kind !== "rest");
      for (let a = 0; a < seen.length; a++) {
        for (let c = a + 1; c < seen.length; c++) {
          if (seen[a].layer === seen[c].layer) {
            expect(overlap(seen[a], seen[c])).toBe(false);
          }
        }
      }
    }
  }
});

test("limits: finite bounds across empty, all-rest and 1px-wide boxes", () => {
  const empty: WeekLoad = {
    id: "w7",
    name: "Week 7",
    range: "Oct 5-11",
    relation: "future",
    days: Array.from({ length: 7 }, () => ({
      day: "M",
      liftDone: 0,
      runDone: 0,
      liftPlanned: 0,
      runPlanned: 0,
    })),
  };
  for (const m of [model, blockModel(restWeeks), blockModel([empty])]) {
    for (const b of [box, { width: 1, height: 88 }]) {
      for (const anchor of [0, Math.min(TODAY, m.days.length - 1), m.days.length - 1]) {
        for (let i = 0; i <= 30; i++) {
          const f = frame(m, { z: i * 0.1, anchor }, b);
          for (const bar of f.bars) {
            expect(bar.w).toBeLessThanOrEqual(MAX_BAR);
            expect([...SPEC(bar), bar.opacity].every(Number.isFinite)).toBe(true);
            expect(bar.opacity >= 0 && bar.opacity <= 1).toBe(true);
            expect(bar.h >= 0 && bar.fillH <= bar.h + 1e-9).toBe(true);
            if (bar.future) expect(bar.fillH).toBe(0);
          }
        }
      }
    }
  }
  expect(frame(blockModel([]), { z: 1, anchor: 0 }, box).bars).toEqual([]);
});

test("interaction math: pan, pinch, hitAt, centerShift, monthOf and table row counts", () => {
  expect([0, 1, 2, 3].map((l) => tableFor(model, l as Level, TODAY).rows.length))
    .toEqual([1, 7, 28, 6]);
  expect([0, 1, 2, 3].map(panStep)).toEqual([1, 7, 7, 0]);
  expect(panAnchor(model, 0, 0, -1)).toBe(0);
  expect(panAnchor(model, 41, 0, 1)).toBe(41);
  expect(panAnchor(model, 20, 1, 1)).toBe(27);
  expect(panAnchor(model, 20, 3, 1)).toBe(20);
  expect(inspectDay(model, 2)).toBe(TODAY);
  expect(stepInspect(model, 3, 20, -1)).toBe(13);
  expect(anchorFor(model, 1, 20, 21)).toBe(21);
  expect(anchorFor(model, 1, 20, 19)).toBe(20);
  expect(parseZ("?z=1.5")).toBe(1.5);
  expect(parseZ("?z=9")).toBe(3);
  expect(parseZ("?z=abc")).toBeNull();

  expect(snapLevel(1.49)).toBe(1);
  expect(snapLevel(1.5)).toBe(2);
  expect(zFromPinch(1, 1.8)).toBeCloseTo(0, 9);
  expect(zFromPinch(2.5, 0.001)).toBe(3);
  expect(zFromPinch(1.5, 0)).toBe(1.5);

  const shift = centerShift(model.days.length, 1, 20, 27);
  expect(shift).toBe(-7);
  expect(cameraCenter(model.days.length, 1, 20)).toBe(17.5);
  expect(frame(model, { z: 1, anchor: 27, offset: shift }, box).window)
    .toEqual(frame(model, { z: 1, anchor: 20 }, box).window);

  const f = frame(model, { z: 1, anchor: TODAY }, box);
  expect(hitAt(f, 10)?.day).toBe(14);
  expect(hitAt(f, 299)?.day).toBe(TODAY);
  expect(hitAt(f, -50)?.day).toBe(14);
  expect(hitAt(frame(model, { z: 3, anchor: TODAY }, box), 160)?.week).toBe(3);

  expect(monthOf("Aug 31-Sep 6")).toBe("September");
  expect(monthOf("Sep 28-Oct 4")).toBe("October");
  expect(monthOf("Sep 27-Oct 3")).toBe("September");
  expect(monthOf("soon")).toBeNull();
});
