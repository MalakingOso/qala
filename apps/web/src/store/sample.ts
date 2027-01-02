/* Sample day matching DESIGN 7: Sunday, Strength block 2 week 3, Lower A,
 * squat 3x4 at 245 lb, reference 1RM 280, quads rated 4, readiness 72. */

import type {
  LiftStat,
  MemoryProposal,
  MuscleStat,
  RunSplit,
  SessionSummary,
  SettingsModel,
  WeekLoad,
  WeekLoadDay,
} from "./types.ts";
import { bumperColorFor } from "../../../../packages/core/plates.ts";

/** A week of the sample block from compact rows: [day, label, lift planned,
 * run planned, lift done, run done]. */
type DayRow = [string, string, number, number, number?, number?];

function weekDays(rows: DayRow[]): WeekLoadDay[] {
  return rows.map((
    [day, label, liftPlanned, runPlanned, liftDone, runDone],
  ) => ({
    day,
    label,
    liftPlanned,
    runPlanned,
    liftDone: liftDone ?? 0,
    runDone: runDone ?? 0,
  }));
}

/* The training block's six weeks, Monday to Sunday (DESIGN 6.3, DECISIONS U24).
 * The desktop Overview's load zoom reads all six. Week 3 is the sample week
 * with Lower A done and the easy run still planned, which is where the session
 * list (Lower A logged on Sep 13) stands too. Weeks 1 to 4 are sample data
 * until the engine supplies them. Week 6 is the deload, half of week 5's planned load. */
const week5Days = weekDays([
  ["M", "Upper A", 440, 0],
  ["T", "Easy run", 0, 330],
  ["W", "Lower B", 400, 0],
  ["T", "Run", 0, 200],
  ["F", "Upper B", 470, 0],
  ["S", "Long run", 0, 310],
  ["S", "Lower A + run", 530, 260],
]);

export const sampleBlockWeeks: WeekLoad[] = [
  {
    id: "w1",
    name: "Week 1",
    range: "Aug 24-30",
    relation: "past",
    days: weekDays([
      ["M", "Upper A", 380, 0, 380],
      ["T", "Easy run", 0, 280, 0, 280],
      ["W", "Lower B", 350, 0, 350],
      ["T", "Run", 0, 170, 0, 170],
      ["F", "Upper B", 420, 0, 420],
      ["S", "Long run", 0, 260, 0, 240],
      ["S", "Lower A + run", 450, 200, 450, 200],
    ]),
  },
  {
    id: "w2",
    name: "Week 2",
    range: "Aug 31-Sep 6",
    relation: "past",
    days: [
      {
        day: "M",
        liftDone: 400,
        runDone: 0,
        liftPlanned: 400,
        runPlanned: 0,
        label: "Upper A",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 300,
        liftPlanned: 0,
        runPlanned: 300,
        label: "Easy run",
      },
      {
        day: "W",
        liftDone: 370,
        runDone: 0,
        liftPlanned: 370,
        runPlanned: 0,
        label: "Lower B",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 100,
        liftPlanned: 0,
        runPlanned: 180,
        label: "Run",
      },
      {
        day: "F",
        liftDone: 440,
        runDone: 0,
        liftPlanned: 440,
        runPlanned: 0,
        label: "Upper B",
      },
      {
        day: "S",
        liftDone: 0,
        runDone: 280,
        liftPlanned: 0,
        runPlanned: 280,
        label: "Long run",
      },
      {
        day: "S",
        liftDone: 480,
        runDone: 220,
        liftPlanned: 480,
        runPlanned: 220,
        label: "Lower A + run",
      },
    ],
  },
  {
    id: "w3",
    name: "Week 3",
    range: "Sep 7-13",
    relation: "current",
    days: [
      {
        day: "M",
        liftDone: 420,
        runDone: 0,
        liftPlanned: 420,
        runPlanned: 0,
        label: "Upper A",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 310,
        liftPlanned: 0,
        runPlanned: 310,
        label: "Easy run",
      },
      {
        day: "W",
        liftDone: 380,
        runDone: 0,
        liftPlanned: 380,
        runPlanned: 0,
        label: "Lower B",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 0,
        runPlanned: 180,
        label: "Run",
      },
      {
        day: "F",
        liftDone: 450,
        runDone: 0,
        liftPlanned: 450,
        runPlanned: 0,
        label: "Upper B",
      },
      {
        day: "S",
        liftDone: 0,
        runDone: 170,
        liftPlanned: 0,
        runPlanned: 290,
        label: "Long run",
      },
      {
        day: "S",
        liftDone: 510,
        runDone: 0,
        liftPlanned: 510,
        runPlanned: 240,
        today: true,
        label: "Lower A",
        runLabel: "Easy run",
      },
    ],
  },
  {
    id: "w4",
    name: "Week 4",
    range: "Sep 14-20",
    relation: "future",
    days: [
      {
        day: "M",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 430,
        runPlanned: 0,
        label: "Upper A",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 0,
        runPlanned: 320,
        label: "Easy run",
      },
      {
        day: "W",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 390,
        runPlanned: 0,
        label: "Lower B",
      },
      {
        day: "T",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 0,
        runPlanned: 190,
        label: "Run",
      },
      {
        day: "F",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 460,
        runPlanned: 0,
        label: "Upper B",
      },
      {
        day: "S",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 0,
        runPlanned: 300,
        label: "Long run",
      },
      {
        day: "S",
        liftDone: 0,
        runDone: 0,
        liftPlanned: 520,
        runPlanned: 250,
        label: "Lower A + run",
      },
    ],
  },
  {
    id: "w5",
    name: "Week 5",
    range: "Sep 21-27",
    relation: "future",
    days: week5Days,
  },
  {
    id: "w6",
    name: "Week 6",
    range: "Sep 28-Oct 4",
    relation: "future",
    deload: true,
    days: week5Days.map((d) => ({
      ...d,
      liftPlanned: Math.round(d.liftPlanned * 0.5),
      runPlanned: Math.round(d.runPlanned * 0.5),
    })),
  },
];

/** Where the training block stands, for Overview's lede and the program page.
 * The deload is the last week of the block (Body's "Next planned: week 6"). */
export const sampleBlock = {
  name: "Strength B2",
  focus: "Lower focus",
  week: 3,
  of: 6,
  deloadWeek: 6,
  today: "Sunday, September 13",
  /** The same day as a session date, to find what was logged today. */
  todayDate: "Sep 13",
  profile: "4-day upper/lower + 3 runs",
};

export const sampleSplits: RunSplit[] = [
  { mile: 1, sec: 542 },
  { mile: 2, sec: 538 },
  { mile: 3, sec: 551 },
];

export const sampleMemory: MemoryProposal[] = [
  {
    id: "m1",
    text: "Left knee aches on deep squats past 240.",
    source: "check-in",
    date: "Sep 13",
    accepted: null,
  },
  {
    id: "m2",
    text: "Sleeps 6 h on weeknights; worse readiness Fridays.",
    source: "coach",
    date: "Sep 12",
    accepted: null,
  },
];

function fullHistory(
  base: number,
): { session: number; dailyBest: number; kalman: number }[] {
  return Array.from({ length: 60 }, (_, i) => {
    const n = i + 1;
    const dailyBest = base + n * 0.35 + 2 * Math.sin(n / 5);
    return { session: n, dailyBest, kalman: dailyBest - 1.5 };
  });
}

function residualCurve(n: number, amp: number): number[] {
  return Array.from(
    { length: n },
    (_, i) => amp * Math.sin(i / 3) * Math.exp(-i / 30),
  );
}

export const sampleLifts: LiftStat[] = [
  {
    id: "squat",
    name: "Squat",
    e1rm: 283,
    kalman: 283,
    weekDeltaPct: 4,
    recent: [
      { label: "Week 1", e1rm: 272 },
      { label: "Week 2", e1rm: 276 },
      { label: "Week 3", e1rm: 279, tested: true },
      { label: "Today", e1rm: 283 },
    ],
    fullHistory: fullHistory(262),
    nl85: { actual: 27, target: 33 },
    calibration: { p0: 248.1, k1: 0.62, theta: 3.6, obs: 34 },
    residuals: residualCurve(34, 4),
  },
  {
    id: "bench",
    name: "Bench",
    e1rm: 245,
    kalman: 243,
    weekDeltaPct: 2,
    recent: [
      { label: "Session 5", e1rm: 241 },
      { label: "Session 6", e1rm: 243 },
      { label: "Today", e1rm: 245 },
    ],
    fullHistory: fullHistory(224),
    nl85: { actual: 18, target: 24 },
    calibration: { p0: 211.4, k1: 0.55, theta: 3.8, obs: 31 },
    residuals: residualCurve(31, 3.2),
  },
  {
    id: "deadlift",
    name: "Deadlift",
    e1rm: 320,
    kalman: 322,
    weekDeltaPct: 3,
    recent: [
      { label: "Week 2", e1rm: 308 },
      { label: "Week 3", e1rm: 314, tested: true },
      { label: "Today", e1rm: 320 },
    ],
    fullHistory: fullHistory(299),
    nl85: { actual: 12, target: 14 },
    calibration: { p0: 302.7, k1: 0.71, theta: 4.2, obs: 22 },
    residuals: residualCurve(22, 4.8),
  },
  {
    id: "press",
    name: "Press",
    e1rm: 155,
    kalman: 154,
    weekDeltaPct: 1,
    recent: [
      { label: "Week 2", e1rm: 150 },
      { label: "Week 3", e1rm: 152 },
      { label: "Today", e1rm: 155 },
    ],
    fullHistory: fullHistory(134),
    nl85: { actual: 8, target: 10 },
    calibration: { p0: 141.2, k1: 0.48, theta: 4, obs: 18 },
    residuals: residualCurve(18, 2.6),
  },
];

export const sampleMuscles: MuscleStat[] = [
  {
    muscle: "quads",
    earlier: 8,
    today: 5,
    band: [10, 20],
    weeklyHistory: [11, 13, 12, 14, 13, 13],
    lifting: 4.2,
    running: 1.1,
    readyDay: "Wed",
  },
  {
    muscle: "chest",
    earlier: 12,
    today: 0,
    band: [10, 20],
    weeklyHistory: [10, 11, 13, 12, 12, 12],
    lifting: 1.6,
    running: 0,
    readyDay: "Tue",
  },
  {
    muscle: "back",
    earlier: 14,
    today: 0,
    band: [10, 20],
    weeklyHistory: [12, 13, 14, 14, 15, 14],
    lifting: 2.4,
    running: 0.2,
    readyDay: "Wed",
  },
  {
    muscle: "hamstrings",
    earlier: 4,
    today: 2,
    band: [10, 20],
    weeklyHistory: [5, 6, 5, 6, 6, 6],
    lifting: 1.8,
    running: 0.9,
    readyDay: "Tue",
  },
  {
    muscle: "glutes",
    earlier: 6,
    today: 3,
    band: [10, 20],
    weeklyHistory: [7, 8, 8, 9, 9, 9],
    lifting: 3.1,
    running: 0.6,
    readyDay: "Tue",
  },
  {
    muscle: "calves",
    earlier: 5,
    today: 2,
    band: [10, 20],
    weeklyHistory: [6, 6, 7, 6, 7, 7],
    lifting: 0.9,
    running: 1.4,
    readyDay: "now",
  },
];

/** One sample week of readiness, so Overview, Body and the muscle drill-down
 * agree with each other. */
export const sampleReadiness = {
  values: [78, 74, 80, 76, 71, 69, 72],
  avg: 76,
  low: 64,
};

export const sampleVdot = [38.5, 39.1, 39.0, 39.8, 40.2, 40.5];

const RUN_T = Array.from({ length: 120 }, (_, i) => i * 15);

export const sampleSessions: SessionSummary[] = [
  {
    id: "sep13-lower-a",
    date: "Sep 13",
    type: "lift",
    label: "Lower A",
    loadLb: 20400,
    sRPE: 8,
    prCount: 1,
    flagged:
      "Squat 245×4 confirms e1RM 283 (+4% this block). Dismiss once you've checked the last rep was clean.",
    exercises: [
      { name: "Back Squat", sets: "245×4, 4, 4 @ 8.5" },
      { name: "Romanian Deadlift", sets: "205×8, 8 @ 8" },
      { name: "Walking Lunge", sets: "40×10 ea @ 7" },
      { name: "Standing Calf Raise", sets: "180×12, 12 @ 8" },
    ],
    notes: "",
  },
  {
    id: "sep12-long-run",
    date: "Sep 12",
    type: "run",
    label: "Long run",
    sRPE: 7,
    prCount: 0,
    run: {
      distanceMi: 7.0,
      splits: sampleSplits,
      pace: RUN_T.map((t) => 545 + 20 * Math.sin(t / 300)),
      hr: RUN_T.map((t) => 138 + 8 * Math.sin(t / 420)),
      elev: RUN_T.map((t) => 300 + 12 * Math.sin(t / 500)),
      rtss: 84,
      sRpeLoad: 49,
      hrStrap: false,
    },
    notes: "",
  },
  {
    id: "sep11-upper-b",
    date: "Sep 11",
    type: "lift",
    label: "Upper B",
    loadLb: 14100,
    sRPE: 7,
    prCount: 0,
    exercises: [
      { name: "Press", sets: "135×5, 5, 5 @ 7" },
      { name: "Bench variation", sets: "205×6, 6, 6 @ 7" },
    ],
    notes: "",
  },
  {
    id: "sep9-lower-b",
    date: "Sep 9",
    type: "lift",
    label: "Lower B",
    loadLb: 18900,
    sRPE: 8,
    prCount: 0,
    exercises: [
      { name: "Deadlift", sets: "315×3, 3, 3 @ 8" },
      { name: "Front Squat", sets: "185×5, 5, 5 @ 7" },
    ],
    notes: "",
  },
  {
    id: "sep8-easy-run",
    date: "Sep 8",
    type: "run",
    label: "Easy run",
    sRPE: 4,
    prCount: 0,
    run: {
      distanceMi: 4.0,
      splits: [
        { mile: 1, sec: 612 },
        { mile: 2, sec: 605 },
        { mile: 3, sec: 609 },
        { mile: 4, sec: 598 },
      ],
      pace: RUN_T.slice(0, 60).map((t) => 605 + 10 * Math.sin(t / 260)),
      hr: RUN_T.slice(0, 60).map((t) => 128 + 6 * Math.sin(t / 400)),
      elev: RUN_T.slice(0, 60).map((t) => 280 + 6 * Math.sin(t / 480)),
      rtss: 41,
      sRpeLoad: 22,
      hrStrap: false,
    },
    notes: "",
  },
  {
    id: "sep6-upper-a",
    // Monday of the sample week; the id keeps its old name.
    date: "Sep 7",
    type: "lift",
    label: "Upper A",
    loadLb: 15200,
    sRPE: 7,
    prCount: 0,
    exercises: [
      { name: "Bench", sets: "225×5, 5, 5, 5 @ 8" },
      { name: "Row", sets: "135×8, 8, 8 @ 7" },
      { name: "Overhead Press", sets: "95×8, 8, 8 @ 7" },
      { name: "Curl", sets: "65×12, 12 @ 7" },
    ],
    notes: "Knees caved on last squat rep last time; cue spread the floor.",
  },
];

export const defaultSettings: SettingsModel = {
  units: { weight: "lb", distance: "mi" },
  theme: "light",
  titleFont: "qalaTest",
  defaultBar: 45,
  ezBar: 25,
  // Deliberately limited (owner's real inventory is still to enter, PLAN
  // 6.8): a 45 lb bar with only two 45s means 315 lb can't be 45+45+45 per
  // side, so the plate math has to actually reach for 45+45+35+10.
  plates: [
    { weight: 45, pairs: 2, color: bumperColorFor(45, "lb") },
    { weight: 35, pairs: 1, color: bumperColorFor(35, "lb") },
    { weight: 25, pairs: 1, color: bumperColorFor(25, "lb") },
    { weight: 10, pairs: 2, color: bumperColorFor(10, "lb") },
    { weight: 5, pairs: 2, color: bumperColorFor(5, "lb") },
    { weight: 2.5, pairs: 1, color: bumperColorFor(2.5, "lb") },
  ],
  collarWeight: 0,
  coach: {
    status: "Runs on your server",
    limits: "weight -10% to +2.5%, sets -2 to +1",
  },
};

// Hours until ready, per liftosaur screen muscle. Samples until the engine
// snapshot feeds this (PLAN 6).
export const sampleRecovery = [
  { id: "quadriceps", hours: 40 },
  { id: "glutes", hours: 22 },
  { id: "hamstrings", hours: 20 },
  { id: "back", hours: 12 },
  { id: "calves", hours: 0 },
  { id: "chest", hours: 0 },
  { id: "shoulders", hours: 0 },
  { id: "abs", hours: 0 },
  { id: "triceps", hours: 14 },
  { id: "biceps", hours: 0 },
  { id: "forearms", hours: 0 },
];

/** The program the editor opens with. */
export const sampleProgram = `# Week 1
## Day 1: Lower A
Squat / 3x5 245lb / progress: lp(5lb)
Deadlift / 1x5 315lb / progress: lp(10lb)
Split Squat / 2x10 ?+
## Day 2: Upper A
Bench Press / 3x5 185lb / progress: lp(5lb)
Bent Over Row / 3x8 135lb / progress: lp(5lb)
Overhead Press / 3x8 95lb
`;

export interface PreviewDay {
  day: string;
  kind: "lift" | "run";
  title: string;
  lines?: string[];
  note?: string;
  today?: boolean;
}

/* The week the sessions list and the ribbon show: lifts Monday, Wednesday,
 * Friday and Sunday, runs on the days between. */
export const samplePreview: PreviewDay[] = [
  {
    day: "Mon",
    kind: "lift",
    title: "Upper A",
    lines: [
      "Bench 4x5 @ 225",
      "Row 3x8 @ 135",
      "Press 3x8 @ 95",
      "Curl 2x12 @ 65",
    ],
  },
  { day: "Tue", kind: "run", title: "Easy run", note: "4.0 mi" },
  {
    day: "Wed",
    kind: "lift",
    title: "Lower B",
    lines: ["Deadlift 3x3 @ 315", "Front squat 3x5 @ 185"],
  },
  { day: "Thu", kind: "run", title: "Run", note: "planned" },
  {
    day: "Fri",
    kind: "lift",
    title: "Upper B",
    lines: ["Press 3x5 @ 135", "Bench var 3x6 @ 205"],
  },
  { day: "Sat", kind: "run", title: "Long run", note: "7.0 mi" },
  {
    day: "Sun",
    kind: "lift",
    title: "Lower A",
    lines: [
      "Squat 3x4 @ 245",
      "RDL 2x8 @ 205",
      "Lunge 1x10 @ 40",
      "Calf 2x12 @ 180",
    ],
    note: "then easy run, 3.0 mi, 6 PM",
    today: true,
  },
];
