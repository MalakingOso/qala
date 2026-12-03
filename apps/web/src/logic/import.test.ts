import { expect, test } from "bun:test";

import type { ConfirmItem } from "../../../../packages/llm/importPipeline.ts";
import { type ImportRouteDeps, serveImportText } from "../../../../server/import.ts";
import { THETA_PRIOR, thetaFree, thetaShown } from "./calibration.ts";
import { pickRecorderMime, sendClip } from "./dictation.ts";
import { deserialize } from "./offlineQueue.ts";
import {
  checkImportText,
  checkPdf,
  importFailure,
  MAX_IMPORT_CHARS,
  MAX_PDF_BYTES,
  readProposal,
  sendImportConfirm,
  sendImportPdf,
  sendImportText,
  SKIP,
  unanswered,
} from "./programImport.ts";

function fakeFetch(
  status: number,
  body: unknown,
  seen: { url: string; init?: RequestInit }[] = [],
): typeof fetch {
  return ((url: string | URL | Request, init?: RequestInit) => {
    seen.push({ url: String(url), init });
    return Promise.resolve(
      typeof body === "string"
        ? new Response(body, { status })
        : Response.json(body, { status }),
    );
  }) as unknown as typeof fetch;
}

const confirm: ConfirmItem = {
  key: "split squat",
  raw: "split squat",
  reason: "ambiguous",
  candidates: [
    { id: "splitsquat", name: "Split Squat" },
    { id: "bulgariansplitsquat", name: "Bulgarian Split Squat" },
  ],
  itemIndexes: [1],
};

test("programImport: up-front guards, readProposal, unanswered and 422 proposal result", async () => {
  expect(checkImportText("  \n ")).not.toBeNull();
  expect(checkImportText("x".repeat(MAX_IMPORT_CHARS))).toBeNull();
  expect(checkImportText("x".repeat(MAX_IMPORT_CHARS + 1))).not.toBeNull();

  const pdf = { name: "plan.pdf", size: 2048, type: "application/pdf" };
  expect(checkPdf(pdf)).toBeNull();
  expect(checkPdf({ ...pdf, type: "" })).toBeNull();
  expect(checkPdf({ ...pdf, size: 0 })).not.toBeNull();
  expect(checkPdf({ name: "plan.docx", size: 10, type: "application/msword" })).not.toBeNull();
  expect(checkPdf({ ...pdf, size: MAX_PDF_BYTES + 1 })).not.toBeNull();

  expect(readProposal({ status: "degraded" })).toBeNull();
  expect(readProposal({ status: "ready", items: [] })).toBeNull();
  expect(readProposal({ status: "needs_confirm", confirms: [confirm] })?.confirms.length).toBe(1);

  expect(unanswered([confirm], {})).toBe(1);
  expect(unanswered([confirm], { "split squat": "squat" })).toBe(1);
  expect(unanswered([confirm], { "split squat": "splitsquat" })).toBe(0);
  expect(unanswered([confirm], { "split squat": SKIP })).toBe(0);

  const p422 = await sendImportText(
    "Squat",
    { units: "lb" },
    fakeFetch(422, {
      status: "invalid",
      items: [],
      rejected: [{ index: 0, reason: "bad" }],
      confirms: [],
      errors: ["no usable items"],
    }),
  );
  expect(p422.ok && p422.result.proposal.status === "invalid").toBe(true);
});

test("programImport: sendImportPdf wire shape and importFailure status branches", async () => {
  const seen: { url: string; init?: RequestInit }[] = [];
  const pdf = new Blob(["%PDF-1.7"], { type: "application/pdf" });
  const out = await sendImportPdf(
    pdf,
    { units: "kg" },
    fakeFetch(
      200,
      {
        status: "ready",
        items: [],
        rejected: [],
        confirms: [],
        programText: "# Week 1\n",
        diff: [],
        errors: [],
        source: { engine: "pdftotext", pages: 2, chunks: 3, fallback: true },
        notes: ["fallback"],
      },
      seen,
    ),
  );
  expect(out.ok && out.result.source?.engine === "pdftotext").toBe(true);
  expect(seen[0].url).toBe("/api/import/pdf?units=kg");
  expect(new Headers(seen[0].init?.headers).get("content-type")).toBe("application/pdf");

  expect(importFailure(502, { degraded: true, error: "timed out" }, "text"))
    .toContain("not available");
  expect(importFailure(413, { error: "text is longer than 12000 characters" }, "text"))
    .toContain("12,000");
  expect(importFailure(422, { error: "Scan msg.", scan: true }, "pdf")).toBe("Scan msg.");
  expect(importFailure(504, "not json", "text")).toContain("504");
  const badJson = await sendImportText("Squat", { units: "lb" }, fakeFetch(200, { hello: 1 }));
  expect(!badJson.ok).toBe(true);
  const netErr = await sendImportText(
    "Squat",
    { units: "lb" },
    (() => Promise.reject(new TypeError("refused"))) as unknown as typeof fetch,
  );
  expect(!netErr.ok && netErr.message.includes("reach")).toBe(true);
});

test("programImport: round trip through real serveImportText route", async () => {
  const deps: ImportRouteDeps = {
    transport: () =>
      Promise.resolve({
        items: [
          { day: 1, exercise: "Squat", sets: 3, reps: 5, weight: 245 },
          { day: 1, exercise: "split squat", sets: 3, reps: 8, repsMax: 10 },
        ],
      }),
    catalog: [
      { id: "squat", name: "Squat" },
      { id: "splitSquat", name: "Split Squat" },
      { id: "bulgarianSplitSquat", name: "Bulgarian Split Squat" },
    ],
    validatorFor: () => () => [],
  };
  const route = ((input: RequestInfo | URL, init?: RequestInit) =>
    serveImportText(new Request(new URL(String(input), "http://localhost"), init), deps)) as unknown as typeof fetch;

  const first = await sendImportText("Squat 3x5 at 245", { units: "lb" }, route);
  expect(first.ok && first.result.proposal.status === "needs_confirm").toBe(true);
  if (!first.ok) return;
  const key = first.result.proposal.confirms[0].key;

  const picked = await sendImportConfirm(
    first.result.proposal.items,
    { [key]: "bulgarianSplitSquat" },
    { units: "lb" },
    route,
  );
  expect(picked.ok && picked.result.proposal.programText).toBe(
    "# Week 1\n## Day 1\nSquat / 3x5 245lb\nBulgarian Split Squat / 3x8-10 ?+\n",
  );
  const skipped = await sendImportConfirm(
    first.result.proposal.items,
    { [key]: SKIP },
    { units: "lb" },
    route,
  );
  expect(skipped.ok && skipped.result.proposal.programText).toBe(
    "# Week 1\n## Day 1\nSquat / 3x5 245lb\n",
  );
});

test("dictation: pickRecorderMime and sendClip wire shape + error mapping", async () => {
  expect(pickRecorderMime(() => true)).toBe("audio/webm;codecs=opus");
  expect(pickRecorderMime((t) => t === "audio/mp4")).toBe("audio/mp4");
  expect(pickRecorderMime(() => false)).toBeUndefined();
  expect(
    pickRecorderMime(() => {
      throw new Error("no MediaRecorder");
    }),
  ).toBeUndefined();

  const seen: { url: string; init?: RequestInit }[] = [];
  const clip = new Blob([new Uint8Array([1, 2, 3])], { type: "audio/webm" });
  const ok = await sendClip(
    clip,
    fakeFetch(200, { text: "squat 5x5", engine: "e4b", fallback: false, durationSec: 4 }, seen),
  );
  expect(ok.ok && ok.result.text === "squat 5x5").toBe(true);
  expect(seen[0].url).toBe("/api/transcribe");
  expect((seen[0].init?.headers as Record<string, string>)["content-type"]).toBe("audio/webm");

  for (
    const [status, body] of [
      [502, { degraded: true, error: "unavailable" }],
      [422, { error: "too long" }],
      [429, { error: "busy" }],
      [500, "<html>oops</html>"],
    ] as const
  ) {
    const r = await sendClip(clip, fakeFetch(status, body));
    expect(!r.ok && r.message.length > 0).toBe(true);
  }
  const off = await sendClip(
    clip,
    (() => Promise.reject(new TypeError("offline"))) as unknown as typeof fetch,
  );
  expect(!off.ok).toBe(true);
});

test("calibration threshold and offlineQueue deserialize guard", () => {
  expect(thetaFree(19)).toBe(false);
  expect(thetaFree(20)).toBe(true);
  expect(thetaShown({ theta: 3.1, obs: 19 })).toMatchObject({
    value: THETA_PRIOR,
    source: "prior",
  });
  expect(thetaShown({ theta: 3.62, obs: 20 })).toMatchObject({
    value: 3.62,
    source: "estimate",
  });

  expect(deserialize(null)).toEqual([]);
  expect(deserialize("not json")).toEqual([]);
  expect(deserialize('{"x":1}')).toEqual([]);
  const kept = deserialize(
    JSON.stringify([
      { id: "a", kind: "log-set", at: "2026-09-13T17:00:00Z", payload: {}, attempts: 0 },
      { id: 7 },
    ]),
  );
  expect(kept.map((o) => o.id)).toEqual(["a"]);
});
