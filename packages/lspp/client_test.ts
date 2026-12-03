import { expect, test } from "bun:test";
import { createLspp, MAX_LSPP_TEXT_CHARS } from "./client.ts";
import type { LsppWasm } from "./types.ts";

function fakeWasm(over: Partial<LsppWasm> = {}): LsppWasm & { seen: string[] } {
  const seen: string[] = [];
  const reply = (result: unknown) => JSON.stringify({ v: 1, result });
  return {
    seen,
    diagnosePlanner: (t) => (seen.push(t), reply([])),
    lintPlanner: () => reply([]),
    formatPlanner: (t) => reply({ ok: true, text: t, changed: false }),
    dryRun: (r) => (seen.push(r), reply({ sessions: [], blankSets: 0, finalText: "" })),
    forceEvaluateText: (r) => (seen.push(r), reply({ errors: [] })),
    qalaSettingsToLiftoscript: (r) => (seen.push(r), reply({ timers: {} })),
    ...over,
  };
}

test("envelope contract: unwrap, error envelope, badEnvelope and request payload", () => {
  const wasm = fakeWasm();
  const lspp = createLspp(wasm);
  expect(lspp.diagnose("Squat / 3x5")).toEqual({ ok: true, value: [] });
  expect(lspp.format("Squat / 3x5")).toEqual({
    ok: true,
    value: { ok: true, text: "Squat / 3x5", changed: false },
  });

  lspp.dryRun({ programText: "# Week 1", settings: { a: 1 }, sessions: 2 });
  lspp.evaluateText({ programText: "# Week 1", name: "n", settings: {} });
  lspp.settingsFromCore({ units: {} });
  const [, dry, evaluate, settings] = wasm.seen.map((s, i) => i === 0 ? s : JSON.parse(s));
  expect(dry).toEqual({ v: 1, programText: "# Week 1", name: "Program", settings: { a: 1 }, sessions: 2 });
  expect(evaluate.v).toBe(1);
  expect(settings).toEqual({ v: 1, coreSettings: { units: {} } });

  const errLspp = createLspp(fakeWasm({
    dryRun: () => JSON.stringify({ v: 1, error: { kind: "evaluation", message: "no day 9" } }),
  }));
  expect(errLspp.dryRun({ programText: "x", settings: {} })).toEqual({
    ok: false,
    kind: "evaluation",
    message: "no day 9",
  });

  for (const raw of ["oops", JSON.stringify({ v: 2, result: [] })]) {
    const r = createLspp(fakeWasm({ diagnosePlanner: () => raw })).diagnose("x");
    expect(!r.ok && r.kind === "badEnvelope").toBe(true);
  }
});

test("trap latch: wasm throw latches so later calls fail fast", () => {
  let calls = 0;
  const lspp = createLspp(fakeWasm({
    diagnosePlanner: () => {
      calls++;
      throw new Error("unreachable executed");
    },
  }));
  const first = lspp.diagnose("x");
  expect(!first.ok && first.kind === "trap" && first.message.includes("unreachable")).toBe(true);
  const second = lspp.lint("x");
  expect(!second.ok && second.kind === "trap").toBe(true);
  lspp.diagnose("y");
  expect(calls).toBe(1);
});

test("size cap: text past MAX_LSPP_TEXT_CHARS never reaches wasm", () => {
  const wasm = fakeWasm();
  const lspp = createLspp(wasm);
  const big = "a".repeat(MAX_LSPP_TEXT_CHARS + 1);
  const r1 = lspp.diagnose(big);
  const r2 = lspp.dryRun({ programText: big, settings: {} });
  expect(!r1.ok && r1.kind === "tooLarge").toBe(true);
  expect(!r2.ok && r2.kind === "tooLarge").toBe(true);
  expect(wasm.seen).toEqual([]);
  expect(lspp.diagnose("a".repeat(MAX_LSPP_TEXT_CHARS)).ok).toBe(true);
});
