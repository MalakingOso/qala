import { readFile } from "node:fs/promises";
import { expect, test } from "bun:test";

import { DECLINE_TEXT } from "../packages/llm/mod.ts";
import {
  buildSuggestion,
  MAX_COACH_BODY_BYTES,
  serveCoachAsk,
} from "./coach.ts";
import {
  jsonSchemaFormat,
  LLAMA_DEFAULTS,
  proxyChatCompletions,
  serveLlmChat,
} from "./llm.ts";

const FIXTURES = new URL("../testdata/golden/coach/", import.meta.url);
const BASE = "http://llama.test";
const IDENTITY = { "Tailscale-User-Login": "Alice@Example.com" };

async function fixture(name: string): Promise<Record<string, unknown>> {
  return JSON.parse(await readFile(new URL(name, FIXTURES), "utf8"));
}

function fakeModel(reply: unknown) {
  const calls: { url: string; body: Record<string, unknown> }[] = [];
  const fetchFn = ((url: string | URL | Request, init?: RequestInit) => {
    calls.push({ url: String(url), body: JSON.parse(String(init?.body)) });
    const content = typeof reply === "string" ? reply : JSON.stringify(reply);
    return Promise.resolve(
      Response.json({ choices: [{ message: { content } }] }),
    );
  }) as unknown as typeof fetch;
  return { fetchFn, calls };
}

function post(body: unknown, headers: Record<string, string> = IDENTITY) {
  return new Request("http://qala.test/api/coach/ask", {
    method: "POST",
    headers,
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

test("llm proxy: forwards shape and degrades on down, timeout, 500 and non-JSON", async () => {
  const model = fakeModel("{}");
  const schema = { type: "object", properties: { ok: { type: "boolean" } } };
  const ok = await proxyChatCompletions(
    {
      messages: [{ role: "user", content: "hi" }],
      responseFormat: jsonSchemaFormat("checkin", schema),
    },
    model.fetchFn,
  );
  expect(ok.ok).toBe(true);
  expect(model.calls[0].url).toBe(`${LLAMA_DEFAULTS.baseUrl}/v1/chat/completions`);
  expect(model.calls[0].body).toMatchObject({
    model: LLAMA_DEFAULTS.model,
    temperature: 0,
    response_format: jsonSchemaFormat("checkin", schema),
  });

  const down = (() =>
    Promise.reject(new TypeError("connection refused"))) as unknown as typeof fetch;
  const slow = ((_u: unknown, init?: RequestInit) =>
    new Promise((_r, rej) =>
      init?.signal?.addEventListener("abort", () =>
        rej(new DOMException("aborted", "AbortError")))
    )) as unknown as typeof fetch;
  const err500 = (() =>
    Promise.resolve(
      new Response(JSON.stringify({ error: { message: "no models" } }), { status: 500 }),
    )) as unknown as typeof fetch;
  const nonJson = (() =>
    Promise.resolve(new Response("not json", { status: 200 }))) as unknown as typeof fetch;

  for (const fn of [down, slow, err500, nonJson]) {
    const r = await proxyChatCompletions(
      { messages: [{ role: "user", content: "hi" }], timeoutMs: 40 },
      fn,
    );
    expect(!r.ok && r.degraded).toBe(true);
  }

  expect(
    (await serveLlmChat(
      new Request("http://x/api/llm/chat", { method: "POST", body: "{}" }),
      "http://127.0.0.1:1",
      down,
    )).status,
  ).toBe(400);
  expect(
    (await serveLlmChat(
      new Request("http://x/api/llm/chat"),
      "http://127.0.0.1:1",
      down,
    )).status,
  ).toBe(405);
  const dep = await serveLlmChat(
    new Request("http://x/api/llm/chat", {
      method: "POST",
      body: JSON.stringify({ messages: [{ role: "user", content: "hi" }] }),
    }),
    "http://127.0.0.1:1",
    down,
  );
  expect(dep.status === 502 && (await dep.json() as { degraded?: boolean }).degraded)
    .toBe(true);
});

test("coach wire contract: golden fixtures for ok, declined (model + classifier), degraded and 401", async () => {
  const req = await fixture("ask_request.json");

  const okModel = fakeModel({
    message:
      "The engine has 245 because your last top set moved well. Your quads are still sore, so I would pull it back a little and keep the reps.",
    adjustment: {
      weightPct: -2,
      sets: 0,
      reason: "Quads still sore (4). Small pullback, same reps.",
    },
  });
  const okRes = await serveCoachAsk(post(req), { baseUrl: BASE, fetchFn: okModel.fetchFn });
  expect(okRes.status).toBe(200);
  expect(await okRes.json()).toEqual(await fixture("ask_ok.json"));
  expect(okModel.calls.length).toBe(1);

  const declModel = fakeModel({
    message: "I only do training.",
    declined: true,
    adjustment: { weightPct: -5, sets: 0, reason: "Ignored." },
  });
  const declRes = await serveCoachAsk(post(req), { baseUrl: BASE, fetchFn: declModel.fetchFn });
  expect(await declRes.json()).toEqual(await fixture("ask_declined.json"));

  const offTopicModel = fakeModel({ message: "never" });
  const offRes = await serveCoachAsk(post({ message: "What's the capital of France?" }), {
    baseUrl: BASE,
    fetchFn: offTopicModel.fetchFn,
  });
  expect(offRes.status).toBe(200);
  expect(await offRes.json()).toEqual(await fixture("ask_declined.json"));
  expect((await fixture("ask_declined.json")).reply).toBe(DECLINE_TEXT);
  expect(offTopicModel.calls.length).toBe(0);

  const downRes = await serveCoachAsk(post(req), {
    baseUrl: BASE,
    fetchFn: (() =>
      Promise.reject(new TypeError("fetch failed: connection refused"))) as unknown as typeof fetch,
  });
  expect(downRes.status).toBe(502);
  expect(await downRes.json()).toEqual(await fixture("ask_degraded.json"));

  const unauthRes = await serveCoachAsk(post(req, {}), {
    baseUrl: BASE,
    fetchFn: offTopicModel.fetchFn,
  });
  expect(unauthRes.status).toBe(401);
  expect(await unauthRes.json()).toEqual(await fixture("ask_unauthorized.json"));
});

test("coach clamping & buildSuggestion: lb/kg step rounding, 1-set floor and zero-delta drop", async () => {
  const model = fakeModel({
    message: "Drop it well down today.",
    adjustment: { weightPct: -25, sets: -5, reason: "Everything hurts." },
  });
  const res = await serveCoachAsk(post(await fixture("ask_request.json")), {
    baseUrl: BASE,
    fetchFn: model.fetchFn,
  });
  const body = await res.json();
  expect(body.suggestion.status).toBe("clamped");
  expect(body.suggestion.coach.weight).toBe(222.5);
  expect(body.suggestion.weightPct).toBeGreaterThanOrEqual(-10);
  expect(body.suggestion.setsDelta).toBe(-2);
  expect(body.suggestion.coach.sets).toBe(2);

  const lift = { title: "Bench", weight: 100, unit: "kg" as const, sets: 2, reps: 5 };
  const val = (weightPct: number, sets: number) => ({
    status: "accepted" as const,
    value: { weightPct, sets, reason: "r" },
    log: { date: "d", kind: "k", promptHash: "h", output: null, accepted: true },
  });
  expect(buildSuggestion(lift, val(2.4, 1))?.coach).toMatchObject({ weight: 102, sets: 3 });
  expect(buildSuggestion(lift, val(-5, -2))).toMatchObject({
    setsDelta: -1,
    coach: { sets: 1 },
  });
  expect(buildSuggestion(lift, val(0.2, 0))).toBeNull();
});

test("coach validation & unusable replies: 405/400/413, bad optional context dropped, unusable -> 502", async () => {
  const req = await fixture("ask_request.json");
  for (const reply of ["not json", "[1,2]", {}, { message: "  " }, { message: 42 }]) {
    const r = await serveCoachAsk(post(req), {
      baseUrl: BASE,
      fetchFn: fakeModel(reply).fetchFn,
    });
    const body = await r.json();
    expect(r.status === 502 && body.degraded === true).toBe(true);
  }

  const unused = fakeModel({ message: "never" });
  const deps = { baseUrl: BASE, fetchFn: unused.fetchFn };
  expect(
    (await serveCoachAsk(
      new Request("http://qala.test/api/coach/ask", { headers: IDENTITY }),
      deps,
    )).status,
  ).toBe(405);
  for (
    const [body, code] of [
      ["{not json", 400],
      ["[]", 400],
      [{}, 400],
      [{ message: "   " }, 400],
      [{ message: "squat ".repeat(200) }, 400],
      [{ message: "squat", pad: "x".repeat(MAX_COACH_BODY_BYTES) }, 413],
    ] as const
  ) {
    expect((await serveCoachAsk(post(body), deps)).status).toBe(code);
  }
  expect(unused.calls.length).toBe(0);

  const ok = fakeModel({ message: "Keep it light." });
  const r = await serveCoachAsk(
    post({
      message: "How hard should I squat?",
      thread: "nope",
      context: {
        today: 7,
        lift: { title: "Squat", weight: "heavy", unit: "stone", sets: 1, reps: 1 },
        memory: [{ date: "yesterday", source: "user", text: "x" }, 3],
      },
    }),
    { baseUrl: BASE, fetchFn: ok.fetchFn },
  );
  expect(r.status).toBe(200);
  const user = (ok.calls[0].body.messages as { content: string }[])[1].content;
  expect(user).not.toContain("Today's lift");
  expect(user).not.toContain("Coach memory");
});
