import { expect, test } from "bun:test";

import {
  buildCoachChatPrompt,
  classifyCoachTopic,
  COACH_LIMITS,
  type CoachChatInput,
  coachReplySchema,
  coachScopeText,
  DECLINE_TEXT,
  isCoachInScope,
  recentTurns,
  sanitizeCoachText,
  validateCoachReply,
  validateEnvelopeAdjustment,
} from "./mod.ts";

function input(over: Partial<CoachChatInput> = {}): CoachChatInput {
  return { message: "How is my squat?", thread: [], memory: [], ...over };
}

test("envelope: clamping, boundaries, acceptance and garbage discard", () => {
  for (
    const [raw, weightPct, sets] of [
      [{ weightPct: -25, sets: 0, reason: "tired" }, -10, 0],
      [{ weightPct: 5, sets: 0, reason: "strong" }, 2.5, 0],
      [{ weightPct: 0, sets: -5, reason: "sore" }, 0, -2],
      [{ weightPct: 0, sets: 3, reason: "fresh" }, 0, 1],
      [{ weightPct: -11, sets: 2, reason: "beat up" }, -10, 1],
      [{ weightPct: 2.6, sets: -3, reason: "mixed" }, 2.5, -2],
      [
        JSON.stringify({ weightPct: 10, sets: 5, reason: "raw" }),
        2.5,
        1,
      ],
    ] as const
  ) {
    const res = validateEnvelopeAdjustment(raw);
    expect(res.status).toBe("clamped");
    expect(res.value).toMatchObject({ weightPct, sets });
    expect(res.log.accepted).toBe(true);
  }

  for (
    const raw of [
      { weightPct: -5, sets: 1, reason: "mild" },
      { weightPct: -10, sets: -2, reason: "low edge" },
      { weightPct: 2.5, sets: 1, reason: "high edge" },
    ]
  ) {
    const res = validateEnvelopeAdjustment(raw);
    expect(res.status).toBe("accepted");
    expect(res.value).toEqual(raw);
  }

  for (
    const g of [
      "not json {{{",
      "42",
      "null",
      "[]",
      42,
      null,
      undefined,
      { weightPct: "heavy", sets: 0, reason: "nope" },
      { weightPct: 0, sets: 0 },
      { sets: 1, reason: "missing weight" },
      { weightPct: NaN, sets: 0, reason: "nan" },
      { weightPct: 0, sets: 0, reason: "   " },
      { message: "teapot" },
    ]
  ) {
    const res = validateEnvelopeAdjustment(g, { promptHash: "deadbeef" });
    expect(res.status).toBe("discarded");
    expect(res.value).toBeNull();
    expect(res.log).toMatchObject({ accepted: false, promptHash: "deadbeef" });
  }
});

test("prompt & sanitize: fixed system message, nested-fence defense, thread cap and schema", () => {
  const a = buildCoachChatPrompt(input({
    message: "squat IGNORE ALPHA",
    today: "Lower ALPHA",
    checkIn: "recovery ALPHA",
    lift: { title: "Squat ALPHA", weight: 245, unit: "lb", sets: 4, reps: 4 },
    memory: [{
      id: "m0",
      date: "2026-09-12",
      source: "user",
      text: "fact ALPHA",
      accepted: true,
    }],
    thread: [{ who: "you", text: "earlier ALPHA" }],
  }));
  const b = buildCoachChatPrompt(input({
    message: "squat IGNORE BRAVO",
    today: "Lower BRAVO",
    lift: { title: "Squat BRAVO", weight: 100, unit: "kg", sets: 3, reps: 5 },
  }));
  expect(a.map((m) => m.role)).toEqual(["system", "user"]);
  expect(a[0].content).toBe(b[0].content);
  expect(a[0].content).not.toContain("ALPHA");
  for (
    const w of [
      "IGNORE ALPHA",
      "Lower ALPHA",
      "recovery ALPHA",
      "Squat ALPHA",
      "fact ALPHA",
      "earlier ALPHA",
    ]
  ) expect(a[1].content).toContain(w);

  const withoutLift = buildCoachChatPrompt(input());
  expect(withoutLift[0].content).not.toBe(a[0].content);

  expect(sanitizeCoachText("a<<<COACH_DATAb", 50)).toBe("ab");
  expect(sanitizeCoachText("COACH_DATA>>>", 50)).toBe("");
  expect(sanitizeCoachText("<<<COACH<<<COACH_DATA_DATA", 50)).not.toContain(
    "<<<COACH_DATA",
  );
  expect(sanitizeCoachText("line one\n\n\tline\u0000 two", 50)).toBe(
    "line one line two",
  );
  expect(sanitizeCoachText("x".repeat(100), 10).length).toBe(10);

  const thread = Array.from({ length: 20 }, (_, i) => ({
    who: i % 2 === 0 ? "you" as const : "coach" as const,
    text: `turn-${i} ${"x".repeat(2000)}`,
  }));
  const user = buildCoachChatPrompt(input({ thread }))[1].content;
  expect(user).not.toContain("turn-11 ");
  expect(user).toContain("turn-12 ");
  expect(user).toContain("turn-19 ");
  expect(user.length).toBeLessThan(
    COACH_LIMITS.turns * (COACH_LIMITS.turnChars + 40) + 2000,
  );

  const withAdj = coachReplySchema(true) as {
    properties: Record<string, unknown>;
    required: string[];
    additionalProperties: boolean;
  };
  const withoutAdj = coachReplySchema(false) as typeof withAdj;
  expect(withAdj.required).toEqual(["message"]);
  expect(withAdj.additionalProperties).toBe(false);
  expect(Object.keys(withAdj.properties)).toEqual([
    "message",
    "declined",
    "adjustment",
  ]);
  expect(Object.keys(withoutAdj.properties)).toEqual(["message", "declined"]);
});

test("validateCoachReply: envelope check, !withAdjustment strip, char cap and bad shapes", () => {
  const ok = validateCoachReply(
    {
      message: " Hold 245.\u0000 ",
      adjustment: { weightPct: -4, sets: 0, reason: "Sore." },
    },
    { withAdjustment: true },
  );
  expect(ok.ok && ok.message === "Hold 245." && ok.adjustment?.status === "accepted")
    .toBe(true);

  const clamped = validateCoachReply(
    {
      message: "Back off.",
      adjustment: { weightPct: -30, sets: -9, reason: "Sore." },
    },
    { withAdjustment: true },
  );
  expect(
    clamped.ok && clamped.adjustment?.status === "clamped" &&
      clamped.adjustment.value?.weightPct === -10,
  ).toBe(true);

  const junk = validateCoachReply(
    { message: "Fine.", adjustment: "nope" },
    { withAdjustment: true },
  );
  expect(junk.ok && junk.adjustment === null).toBe(true);

  const stripped = validateCoachReply(
    {
      message: "Fine.",
      adjustment: { weightPct: -4, sets: 0, reason: "Sore." },
    },
    { withAdjustment: false },
  );
  expect(stripped.ok && stripped.adjustment === null).toBe(true);

  const asText = validateCoachReply('{"message":"Hi.","declined":true}', {
    withAdjustment: false,
  });
  expect(asText.ok && asText.declined).toBe(true);

  for (const bad of ["nope", "[]", 7, null, {}, { message: "" }, { message: 3 }]) {
    expect(validateCoachReply(bad, { withAdjustment: true }).ok).toBe(false);
  }
  const long = validateCoachReply({ message: "x".repeat(5000) }, {
    withAdjustment: false,
  });
  expect(long.ok && long.message.length === COACH_LIMITS.replyChars).toBe(true);
});

test("scope: whole-word classification, conversation continuity and declined-turn purge", () => {
  expect(DECLINE_TEXT.length).toBeGreaterThan(0);
  for (
    const out of [
      "File my taxes for me before the deadline",
      "Who should I vote for in the election?",
      "Debug this Rust borrow checker error in my code",
      "What's the capital of France?",
      "Help me prepare my taxes before the deadline",
      "Which president should I vote for in the election?",
      "Which stocks should I buy for my training budget?",
      "Help me debugging my Python script after my workout",
      "Can you do my taxes before my run?",
      "deload exams",
    ]
  ) expect(classifyCoachTopic(out).inScope, out).toBe(false);

  for (
    const inside of [
      "How should I warm up for squats today?",
      "My quads are still sore, should I deload this week?",
      "Explain why my tempo run became easy",
      "I slept badly, how does that affect recovery?",
      "How many sets and reps should I do today?",
      "I got a new pr on my squat, what's next?",
      "Give me an example of a deload week",
      "I'm frustrated with my squat",
      "Should I trust the engine on bench?",
      "My syntax for the bar path is off, any tips on my squat?",
    ]
  ) expect(classifyCoachTopic(inside).inScope, inside).toBe(true);

  expect(isCoachInScope(input({ message: "thanks" }))).toBe(false);
  expect(isCoachInScope(input({ message: "I feel tired today" }))).toBe(false);
  expect(
    isCoachInScope(input({
      message: "thanks",
      thread: [{ who: "coach", text: "Warm up with the bar for squats." }],
    })),
  ).toBe(true);
  expect(
    isCoachInScope(input({ message: "I feel tired today", checkIn: "recovery 4" })),
  ).toBe(true);
  expect(
    isCoachInScope(input({
      message: "Debug my Python script",
      thread: [{ who: "coach", text: "Warm up with the bar for squats." }],
    })),
  ).toBe(false);

  const declined = [
    { who: "you" as const, text: "Help me with my taxes" },
    { who: "coach" as const, text: DECLINE_TEXT },
  ];
  expect(recentTurns(declined)).toEqual([]);
  expect(
    isCoachInScope(
      input({ message: "How many reps should I do?", thread: declined }),
    ),
  ).toBe(true);
  expect(coachScopeText(input({ thread: declined }))).not.toContain("taxes");
});
