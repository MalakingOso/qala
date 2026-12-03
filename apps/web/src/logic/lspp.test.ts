import { expect, test } from "bun:test";

import {
  emitProgram,
  generateBlock,
  type GeneratorInput,
  LSPP_EXERCISES,
  lsppExercise,
} from "../../../../packages/generator/mod.ts";
import {
  BASELINE_CORE_SETTINGS,
  type Lspp,
  type LsppDiagnostic,
  type LsppDrySet,
  type LsppLint,
} from "../../../../packages/lspp/mod.ts";
import { loadLspp } from "../../../../server/lspp.ts";
import { sampleBlock, sampleLifts } from "../store/sample.ts";
import {
  cleanName,
  type CustomDraft,
  customId,
  draftProblems,
  isBuiltIn,
  toCustomExercise,
  toLiftoscript,
  withCustomExercises,
} from "./customExercises.ts";
import { caretAfterFormat, describeSets, toIssues } from "./lsppEditor.ts";
import { generateNextBlock, nextBlockInput } from "./nextBlock.ts";

const draft = (over: Partial<CustomDraft> = {}): CustomDraft => ({
  name: "Zercher Hold",
  equipment: "barbell",
  target: ["back"],
  synergist: ["glutes", "quads"],
  restClass: "secondary",
  ...over,
});

const diag = (
  from: number,
  to: number,
  line: number,
  col: number,
  message = "Syntax error",
  suggestion?: string,
): LsppDiagnostic => ({
  from,
  to,
  message,
  line,
  col,
  endLine: line,
  endCol: col + (to - from),
  ...(suggestion ? { suggestion } : {}),
});

const lint = (from: number, to: number, code: string): LsppLint => ({
  ...diag(from, to, 3, 1, `lint ${code}`, "fix"),
  code,
});

const drySet = (over: Partial<LsppDrySet> = {}): LsppDrySet => ({
  reps: 5,
  minReps: null,
  weight: { value: 245, unit: "lb" },
  isAmrap: false,
  askWeight: false,
  blank: false,
  rpe: null,
  ...over,
});

function baseline(api: Lspp): unknown {
  const s = api.settingsFromCore(BASELINE_CORE_SETTINGS);
  expect(s.ok).toBe(true);
  return s.ok ? s.value : null;
}

test("customExercises: validation, mapping, immutability and real wasm dry-run resolution", async () => {
  const taken = ["Back Squat", "Bench Press"];
  expect(cleanName("  Zercher   Hold ")).toBe("Zercher Hold");
  expect(customId("Single-Leg Press")).toBe("qala-singlelegpress");
  expect(draftProblems(draft(), taken)).toEqual([]);
  for (const ok of ["Farmer's Hold", "Single-Leg Press", "Box Jump 24"]) {
    expect(draftProblems(draft({ name: ok }), taken), ok).toEqual([]);
  }
  for (
    const bad of [
      draft({ name: "  " }),
      draft({ name: "Hold (Long)" }),
      draft({ name: "Squat, Barbell" }),
      draft({ name: "A/B" }),
      draft({ name: "3 Point Row" }),
      draft({ name: "x".repeat(41) }),
      draft({ name: "bench press" }),
      draft({ name: "Bench-Press" }),
      draft({ target: [], synergist: [] }),
      draft({ target: ["back"], synergist: ["back"] }),
    ]
  ) expect(draftProblems(bad, taken).length).toBeGreaterThan(0);

  const custom = toCustomExercise(draft({ name: " Zercher  Hold", equipment: "machine" }));
  expect(toLiftoscript(custom)).toMatchObject({
    vtype: "custom_exercise",
    id: "qala-zercherhold",
    defaultEquipment: "leverageMachine",
  });

  const base = { units: "lb", exercises: {} };
  expect(withCustomExercises(base, [])).toBe(base);
  withCustomExercises(base, [custom]);
  expect(base.exercises).toEqual({});

  const api = await loadLspp();
  expect(isBuiltIn(api, "Hip Thrust")).toBe(true);
  expect(isBuiltIn(api, "bench press")).toBe(true);
  expect(isBuiltIn(api, "Zercher Hold")).toBe(false);

  const prog = "# Week 1\n## Day 1: Lower A\nSquat / 3x5 245lb / progress: lp(5lb)\nZercher Hold / 3x5 135lb\n";
  const settings = baseline(api);
  const plain = api.dryRun({ programText: prog, settings });
  expect(!plain.ok && plain.kind === "evaluation" && plain.message.includes("Zercher Hold")).toBe(true);

  const run = api.dryRun({
    programText: prog,
    settings: withCustomExercises(settings, [toCustomExercise(draft())]),
  });
  expect(run.ok).toBe(true);
  if (run.ok) {
    const hold = run.value.sessions[0].exercises.find((e) => e.name === "Zercher Hold");
    expect(hold?.key).toBe("qala-zercherhold_barbell");
    expect(hold?.sets.map((s) => s.weight?.value)).toEqual([135, 135, 135]);
  }
});

test("lsppEditor: toIssues ordering/dedup/clamp, describeSets and caretAfterFormat", () => {
  const merged = toIssues(
    [diag(20, 21, 2, 4, "late"), diag(5, 6, 1, 6, "early", "add reps")],
    [lint(5, 6, "too-many-sets")],
    100,
  );
  expect(merged.map((i) => [i.severity, i.from, i.message])).toEqual([
    ["error", 5, "early"],
    ["warning", 5, "lint too-many-sets"],
    ["error", 20, "late"],
  ]);

  const deduped = toIssues(
    [diag(40, 41, 1, 41, "b"), diag(25, 26, 1, 26, "a"), diag(60, 61, 2, 5, "c")],
    [lint(3, 4, "mixed-units"), lint(7, 8, "mixed-units"), lint(8, 9, "unused-state")],
    100,
  );
  expect(deduped.map((i) => [i.severity, i.message])).toEqual([
    ["warning", "lint mixed-units"],
    ["warning", "lint unused-state"],
    ["error", "a"],
    ["error", "c"],
  ]);

  expect(toIssues([diag(90, 95, 4, 1)], [], 40)[0]).toMatchObject({ from: 39, to: 40 });
  expect(toIssues([diag(12, 12, 1, 13)], [], 40)[0]).toMatchObject({ from: 12, to: 13 });
  expect(toIssues([diag(30, 80, 1, 31)], [], 40)[0]).toMatchObject({ from: 30, to: 40 });
  expect(toIssues([], [], 0)).toEqual([]);

  expect(describeSets([drySet(), drySet(), drySet()])).toBe("3x5 @ 245 lb");
  expect(describeSets([drySet({ reps: 12, minReps: 8, weight: null, rpe: 8 })])).toBe("1x8-12 RPE 8");
  expect(describeSets([drySet({ isAmrap: true })])).toBe("1x5+ @ 245 lb");
  expect(
    describeSets([
      drySet({ weight: null, askWeight: true, blank: true }),
      drySet({ weight: null, askWeight: true, blank: true }),
    ]),
  ).toBe("2x5, weight to set");
  expect(describeSets([])).toBe("");

  expect(caretAfterFormat("Squat/3x5   100lb\nBench / 3x5\n", 17, "Squat / 3x5 100lb\nBench / 3x5\n")).toBe(17);
  expect(caretAfterFormat("a    b    c\nx", 11, "a b c\nx")).toBe(5);
  expect(caretAfterFormat("Squat/3x5   100lb\nBench / 3x5\n", 18, "Squat / 3x5 100lb\nBench / 3x5\n")).toBe(18);
});

test("nextBlock: input mapping, generator errors, sample block wasm dry-run and idempotent format", async () => {
  const mapped = nextBlockInput({ of: 6 }, [{ id: "squat", kalman: 282.6 }, { id: "press", kalman: 154 }]);
  expect(mapped.referenceRm).toEqual({ squat: 283, ohp: 154 });
  const bad = generateNextBlock(nextBlockInput({ of: 9 }, sampleLifts));
  expect(!bad.ok && bad.message.length > 0).toBe(true);

  const api = await loadLspp();
  const input = nextBlockInput(sampleBlock, sampleLifts);
  const block = generateBlock(input);
  const text = emitProgram(block, input);
  const fmt = api.format(text);
  expect(fmt.ok && fmt.value.ok && fmt.value.changed === false).toBe(true);

  const run = api.dryRun({ programText: text, name: sampleBlock.name, settings: baseline(api) });
  expect(run.ok).toBe(true);
  if (!run.ok) return;
  const sessions = run.value.sessions;
  expect(sessions.length).toBe(24);
  for (const s of sessions) expect(s.errors).toEqual([]);

  block.weeks.forEach((week, w) =>
    week.days.forEach((day, d) => {
      const session = sessions.find((s) => s.week === w + 1 && s.dayInWeek === d + 1)!;
      for (const ex of day.exercises) {
        const name = lsppExercise(ex.exerciseId).name;
        const got = session.exercises.find((e) => e.name === name)!;
        expect(got.sets.length).toBe(ex.sets);
        for (const s of got.sets) {
          if (ex.load === undefined) {
            expect(s.blank && s.weight === null).toBe(true);
          } else {
            expect(s.weight).toEqual({ value: ex.load, unit: "lb" });
            expect(s.rpe).toBe(ex.rpe);
          }
        }
      }
    })
  );
  const lowerA = sessions[1];
  const rdl = lowerA.exercises.find((e) => e.name === "Romanian Deadlift, Barbell");
  expect(rdl?.key).toBe("romaniandeadlift_barbell");
  expect(rdl?.sets[0].weight).toEqual({ value: 125, unit: "lb" });
  expect(lowerA.exercises.find((e) => e.name === "pause: Squat")?.sets[0].weight).toEqual({
    value: 170,
    unit: "lb",
  });
});

test("nextBlock wasm matrix: every goal x split and every LSPP_EXERCISES catalog entry", async () => {
  const api = await loadLspp();
  const settings = baseline(api);
  for (const goal of ["hypertrophy", "strength", "meetPrep", "athleticMaintenance"] as const) {
    for (const daysPerWeek of [2, 3, 4, 5, 6]) {
      const input: GeneratorInput = {
        goal,
        daysPerWeek,
        sessionMinutes: 90,
        experience: "intermediate",
        equipment: [],
        priorities: {},
        exclusions: [],
        blockWeeks: 5,
        referenceRm: { squat: 265, bench: 200, deadlift: 315, ohp: 125 },
        meetDate: goal === "meetPrep" ? "2026-10-10" : undefined,
      };
      const text = emitProgram(generateBlock(input), input);
      const d = api.diagnose(text);
      const l = api.lint(text);
      const e = api.evaluateText({ programText: text, name: `${goal} ${daysPerWeek}d`, settings });
      expect(d.ok && d.value.length === 0, `${goal} ${daysPerWeek}d diag`).toBe(true);
      expect(l.ok && l.value.length === 0, `${goal} ${daysPerWeek}d lint`).toBe(true);
      expect(e.ok && e.value.errors.length === 0, `${goal} ${daysPerWeek}d eval`).toBe(true);
    }
  }

  const weighted = new Set([
    "squat",
    "bench",
    "deadlift",
    "ohp",
    "pauseSquat",
    "closeGripBench",
    "rdl",
  ]);
  for (const [id, { name }] of Object.entries(LSPP_EXERCISES)) {
    const run = api.dryRun({
      programText: `# Week 1\n## Day 1: Check\n${name} / 1x5 185lb\n`,
      settings,
    });
    expect(run.ok, id).toBe(true);
    if (run.ok && weighted.has(id)) {
      const ex = run.value.sessions[0].exercises[0];
      expect(ex.key.endsWith("_barbell"), `${id}: ${ex.key}`).toBe(true);
      expect(ex.sets[0].weight).toEqual({ value: 185, unit: "lb" });
    }
  }
});
