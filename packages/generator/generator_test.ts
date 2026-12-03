import { expect, test } from "bun:test";

import {
  approachFor,
  countDaySets,
  countWeekSets,
  emitProgram,
  generateBlock,
  rpRow,
} from "./mod.ts";
import type {
  DayPlan,
  GeneratorInput,
  MuscleGroup,
  PlannedExercise,
} from "./mod.ts";
import { LSPP_EXERCISES, workoutOrder } from "./emit.ts";
import {
  availableExercises,
  checkFrequency,
  chooseSplit,
  frequencyBand,
  mainLiftFrequency,
  slotsForDay,
} from "./splits.ts";
import {
  altDupWeek,
  linearDeadlift,
  pctForRepsRir,
  roundToPlates,
  rpeForRir,
  taperSchedule,
  weightForPct,
} from "./templates.ts";
import { EXERCISE_CATALOG, VOLUME_CAPPED_BY_MRV } from "./types.ts";
import {
  estimateSessionMinutes,
  fitToTimeBudget,
  strengthFracTarget,
  weeklyFracTarget,
} from "./volume.ts";

const BASE: GeneratorInput = {
  goal: "hypertrophy",
  daysPerWeek: 4,
  sessionMinutes: 90,
  experience: "intermediate",
  equipment: [],
  priorities: {},
  exclusions: [],
  blockWeeks: 5,
  referenceRm: { squat: 265, bench: 200, deadlift: 315, ohp: 125 },
};

const WEEK_RE = /^# Week \d+( - deload)?$/;
const DAY_RE = /^## Day \d+: .+$/;
const EXERCISE_RE =
  /^[A-Za-z][^/]* \/ \d+x\d+(-\d+)? (\?\+|\d+(\.\d+)?lb @\d+(\.\d+)?)$/;
const KNOWN_NAMES = new Set(Object.values(LSPP_EXERCISES).map((e) => e.name));
const CLASS_RANK = { main: 0, secondary: 1, isolation: 2 };

function mkEx(
  partial: Partial<PlannedExercise> & { exerciseId: string },
): PlannedExercise {
  return {
    name: partial.exerciseId,
    sets: 3,
    repsLow: 8,
    repsHigh: 12,
    loadPct: 70,
    rpe: 8,
    slot: "accessoryLow",
    klass: "secondary",
    mainLift: false,
    lowerBody: false,
    muscles: { target: ["chest"], synergist: ["triceps"] },
    progression: "double",
    ...partial,
  } as PlannedExercise;
}

function assertProgramShape(text: string, label: string): void {
  expect(text.startsWith("/// "), `${label}: /// header`).toBe(true);
  expect(text.includes("/// goal:"), `${label}: goal header`).toBe(true);
  const lines = text.split("\n");
  let exercises = 0;
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (line === "" || line.startsWith("///")) continue;
    if (line.startsWith("## ")) {
      expect(DAY_RE.test(line), `${label}: ${line}`).toBe(true);
    } else if (line.startsWith("# ")) {
      expect(WEEK_RE.test(line), `${label}: ${line}`).toBe(true);
    } else if (line.startsWith("//")) {
      expect(lines[i + 1], `${label}: note attached`).not.toBe("");
    } else {
      exercises++;
      expect(EXERCISE_RE.test(line), `${label}: ${line}`).toBe(true);
      expect(line.includes("progress:"), `${label}: no progress clause`).toBe(
        false,
      );
      const name = line.slice(0, line.indexOf(" / "));
      expect(KNOWN_NAMES.has(name), `${label}: catalog ${name}`).toBe(true);
      expect(lines[i - 1].startsWith("// progress: "), `${label}: note above`)
        .toBe(true);
    }
  }
  expect(exercises).toBeGreaterThan(0);
  expect(/^# Week 1$/m.test(text)).toBe(true);
  expect(/^## Day 1: /m.test(text)).toBe(true);
}

test("splits: day mapping, frequency bands, equipment and exclusions", () => {
  const expected: [number, string][] = [
    [2, "fullBody"],
    [3, "fullBody"],
    [4, "upperLower"],
    [5, "ppl"],
    [6, "ppl"],
  ];
  const beg = frequencyBand("beginner");
  for (const [days, name] of expected) {
    const split = chooseSplit(days);
    expect(split.name).toBe(name);
    expect(split.days.length).toBe(days);
    const freq = mainLiftFrequency(split);
    for (const lift of ["squat", "bench", "deadlift", "ohp"]) {
      expect(freq[lift]).toBeGreaterThanOrEqual(beg.lo);
      expect(freq[lift]).toBeLessThanOrEqual(beg.hi);
    }
    expect(checkFrequency(split, "beginner")).toEqual([]);
    expect(checkFrequency(split, "intermediate")).toEqual([]);
  }

  const thin = {
    name: "fullBody" as const,
    label: "thin",
    days: [{
      label: "Only",
      focus: "full body",
      lowerBody: true,
      movementSlots: ["squat"],
      muscleSlots: [] as string[],
    }],
  };
  expect(checkFrequency(thin, "beginner").some((p) => p.includes("bench")))
    .toBe(true);

  expect(availableExercises([], []).length).toBe(EXERCISE_CATALOG.length);
  const noBarbell = availableExercises(
    ["dumbbell", "bench", "cable", "machine", "pullupBar"],
    ["curl"],
  );
  expect(noBarbell.some((e) => e.equipment.includes("barbell"))).toBe(false);
  expect(noBarbell.some((e) => e.id === "curl")).toBe(false);
  expect(noBarbell.some((e) => e.id === "pullup")).toBe(true);
  const slots = slotsForDay(chooseSplit(4).days[0], "strength", noBarbell);
  expect(slots.every((s) => noBarbell.some((e) => e.id === s.exerciseId)))
    .toBe(true);
});

test("templates: Epley/plate math, derived schemes and taper dates", () => {
  expect(pctForRepsRir(10, 2)).toBeCloseTo(71.428, 2);
  expect(pctForRepsRir(8, 3)).toBeCloseTo(73.17, 2);
  expect(rpeForRir(2)).toBe(8);
  expect(weightForPct(200, 80)).toBe(160);
  expect(weightForPct(200, 77)).toBe(155);
  expect(roundToPlates(212, 5)).toBe(210);

  expect(linearDeadlift(1)).toMatchObject({ sets: 3, reps: 5, pct: 80 });
  expect(linearDeadlift(5)).toMatchObject({ sets: 2, reps: 1, pct: 92 });
  expect(altDupWeek(2).map((d) => d.pct)).toEqual([82, 87, 92]);
  expect(altDupWeek(4).find((d) => d.day === "C")).toMatchObject({
    sets: 3,
    reps: 1,
    pct: 95,
  });

  const sched = taperSchedule("2026-10-10");
  const get = (lift: string, kind: string) =>
    sched.find((s) => s.lift === lift && s.kind === kind)!;
  const dlH = get("deadlift", "lastHeavy");
  const dlL = get("deadlift", "lastSession");
  expect(dlH.dateISO).toBe("2026-10-01");
  expect(dlL.dateISO).toBe("2026-10-04");
  expect(new Date(dlH.dateISO) < new Date(dlL.dateISO)).toBe(true);
  expect(get("squat", "lastHeavy").daysOut).toBeGreaterThanOrEqual(7);
  expect(get("bench", "lastSession").daysOut).toBeLessThanOrEqual(4);
});

test("volume: ramp/hold, MRV cap, hard-set counting and time budget", () => {
  expect(weeklyFracTarget("chest", "grow", 0, 0, "hypertrophy").fracTarget)
    .toBe(10);
  expect(weeklyFracTarget("chest", "grow", 1, 0, "hypertrophy").fracTarget)
    .toBe(12);
  expect(weeklyFracTarget("quads", "grow", 0, 0, "strength").fracTarget).toBe(
    weeklyFracTarget("quads", "grow", 3, 0, "strength").fracTarget,
  );
  expect(strengthFracTarget("chest", "grow", 0).fracTarget).toBeLessThanOrEqual(
    10,
  );

  const ham = weeklyFracTarget("hamstrings", "grow", 0, 0, "hypertrophy");
  expect(ham.capped).toBe(true);
  expect(ham.reason).toBe(VOLUME_CAPPED_BY_MRV);
  const hamCredit = weeklyFracTarget("hamstrings", "grow", 0, 4, "hypertrophy");
  expect(hamCredit.fracTarget >= 10 - 1e-9 || hamCredit.capped).toBe(true);

  const counts = countDaySets([
    mkEx({ exerciseId: "bench", sets: 4, rpe: 8 }),
    mkEx({
      exerciseId: "pushdown",
      sets: 2,
      rpe: 6,
      muscles: { target: ["triceps"], synergist: [] },
    }),
  ], {});
  expect(counts.get("chest")!.direct).toBe(4);
  expect(counts.get("triceps")!.frac).toBeCloseTo(2, 9);
  expect(counts.get("biceps")).toBeUndefined();

  const day: DayPlan = {
    label: "Upper A",
    focus: "upper",
    lowerBody: false,
    heavyLower: false,
    exercises: [
      mkEx({
        exerciseId: "bench",
        sets: 4,
        klass: "main",
        mainLift: true,
        rpe: 8,
      }),
      mkEx({ exerciseId: "row", sets: 4, rpe: 8 }),
      mkEx({
        exerciseId: "curl",
        sets: 4,
        klass: "isolation",
        rpe: 8,
        muscles: { target: ["biceps"], synergist: [] },
      }),
      mkEx({
        exerciseId: "pushdown",
        sets: 4,
        klass: "isolation",
        rpe: 8,
        muscles: { target: ["triceps"], synergist: [] },
      }),
    ],
  };
  const approach = approachFor("strength");
  expect(estimateSessionMinutes(day, approach, {})).toBeGreaterThan(30);
  const fitted = fitToTimeBudget(day, approach, {}, 30);
  expect(fitted.estimatedMin).toBeLessThanOrEqual(30 * 1.1 + 1e-9);
  expect(fitted.day.exercises[0].sets).toBe(4);
});

test("goal x days sweep: volume caps, time fit, MED, order, shape and determinism", () => {
  for (const ex of EXERCISE_CATALOG) {
    expect(LSPP_EXERCISES[ex.id], `LS++ name for ${ex.id}`).toBeDefined();
  }

  for (
    const goal of [
      "hypertrophy",
      "strength",
      "meetPrep",
      "athleticMaintenance",
    ] as const
  ) {
    for (const days of [2, 3, 4, 5, 6]) {
      const input: GeneratorInput = {
        ...BASE,
        goal,
        daysPerWeek: days,
        meetDate: goal === "meetPrep" ? "2026-10-10" : undefined,
      };
      const block = generateBlock(input);
      const text = emitProgram(block, input);
      assertProgramShape(text, `${goal} ${days}d`);

      const capped = block.reasonCodes.includes(VOLUME_CAPPED_BY_MRV);
      const approach = approachFor(goal);
      for (const week of block.weeks) {
        for (const day of week.days) {
          const ranks = workoutOrder(day.exercises).map((e) =>
            CLASS_RANK[e.klass]
          );
          expect(ranks.every((r, i) => i === 0 || ranks[i - 1] <= r)).toBe(
            true,
          );
          if (goal !== "meetPrep" && days === 4) {
            expect(estimateSessionMinutes(day, approach, input.referenceRm))
              .toBeLessThanOrEqual(input.sessionMinutes * 1.1 + 1e-9);
          }
        }
        if (week.deload || goal === "meetPrep") continue;
        for (const [m, c] of countWeekSets(week.days, input.referenceRm)) {
          if (c.direct === 0) continue;
          const rp = rpRow(m as MuscleGroup);
          const directOk = c.direct >= rp.mev[0] && c.direct <= rp.mrv[0];
          expect(directOk || capped, `${goal} ${days}d wk${week.week} ${m}`)
            .toBe(true);
          if (goal === "hypertrophy") {
            expect(
              (c.frac >= 10 - 1e-9 && c.frac <= 20 + 1e-9) || capped,
              `hyp ${days}d wk${week.week} ${m} frac=${c.frac}`,
            ).toBe(true);
          }
        }
        if (goal === "strength" && days === 4) {
          for (const lift of ["squat", "bench", "deadlift"]) {
            let sets = 0;
            for (const day of week.days) {
              for (const ex of day.exercises) {
                if (
                  ex.exerciseId === lift && ex.repsHigh <= 5 && ex.loadPct >= 80
                ) sets += ex.sets;
              }
            }
            expect(sets).toBeGreaterThanOrEqual(3);
            expect(sets).toBeLessThanOrEqual(8);
          }
        }
      }
    }
  }

  expect(emitProgram(generateBlock(BASE), BASE)).toBe(
    emitProgram(generateBlock(BASE), BASE),
  );
});

test("emit specifics: ?+ without 1RM, custom labels/barbell, linear, deload, meet prep", () => {
  const hypBlock = generateBlock(BASE);
  const hypText = emitProgram(hypBlock, BASE);
  expect(/^Lateral Raise \/ \d+x12-15 \?\+$/m.test(hypText)).toBe(true);
  expect(/%/.test(hypText.replace(/^\/\/.*$/gm, ""))).toBe(false);
  for (const day of hypText.split("## Day ").slice(1)) {
    const first = day.split("\n").find((l) => / \/ /.test(l)) ?? "";
    expect(first.startsWith("Standing Calf")).toBe(false);
  }

  const hardBench = hypBlock.weeks[0].days[0].exercises.find((e) =>
    e.exerciseId === "bench"
  )!;
  const deload = hypBlock.weeks[hypBlock.weeks.length - 1];
  expect(deload.deload).toBe(true);
  expect(
    deload.days[0].exercises.find((e) => e.exerciseId === "bench")!.sets,
  ).toBe(Math.max(1, Math.round(hardBench.sets * 0.5)));
  expect(deload.days.every((d) => d.exercises.every((e) => e.rpe === 6))).toBe(
    true,
  );
  expect(/^# Week \d+ - deload$/m.test(hypText)).toBe(true);

  const strText = emitProgram(
    generateBlock({ ...BASE, goal: "strength" }),
    { ...BASE, goal: "strength" },
  );
  expect(
    /^\/\/ Pause Squat\. .*\n\/\/ progress: .*\npause: Squat \/ /m.test(
      strText,
    ),
  ).toBe(true);
  expect(/^Romanian Deadlift, Barbell \/ \d+x8-12 \d+lb @8$/m.test(strText))
    .toBe(true);
  expect(/^Romanian Deadlift \//m.test(strText)).toBe(false);
  expect(/^\/\/ progress: .*Autoregulated \(Helms 2018\)/m.test(strText)).toBe(
    true,
  );

  const begIn: GeneratorInput = {
    ...BASE,
    goal: "strength",
    experience: "beginner",
    daysPerWeek: 3,
  };
  const begBlock = generateBlock(begIn);
  expect(begBlock.periodization).toBe("linear");
  const begText = emitProgram(begBlock, begIn);
  expect(/^Squat \/ 4x5 210lb @7\.5$/m.test(begText)).toBe(true);
  expect(/^Bench Press \/ 4x5 160lb @7\.5$/m.test(begText)).toBe(true);

  const meetIn: GeneratorInput = {
    ...BASE,
    goal: "meetPrep",
    meetDate: "2026-10-10",
  };
  const meetText = emitProgram(generateBlock(meetIn), meetIn);
  expect(meetText.includes("/// meetDate: 2026-10-10")).toBe(true);
  expect(/^## Day \d+: Meet day - 2026-10-10$/m.test(meetText)).toBe(true);
  for (const s of taperSchedule("2026-10-10")) {
    expect(meetText.includes(s.dateISO)).toBe(true);
  }
});
