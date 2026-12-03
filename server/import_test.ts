import { mkdir, readFile, stat, writeFile } from "node:fs/promises";
import { expect, test } from "bun:test";

import type { ChatMessage, ChatTransport } from "../packages/llm/mod.ts";
import {
  type CommandResult,
  type CommandRunner,
  type CommandSpec,
  createGate,
  runCommand,
} from "./exec.ts";
import {
  describeSyntaxErrors,
  importDepsOnce,
  type ImportRouteDeps,
  liveImportDeps,
  llamaTransport,
  MAX_IMPORT_BODY_BYTES,
  serveImportText,
} from "./import.ts";
import {
  handlePdfImport,
  PDF_LIMITS,
  type PdfImportDeps,
  SCAN_MESSAGE,
} from "./importPdf.ts";
import { type MineruConfig, redactLogLine } from "./mineru.ts";
import {
  cleanPdftotext,
  contentListToMarkdown,
  htmlTableToText,
  MAX_PDF_TEXT_CHARS,
} from "./pdfText.ts";

const live = await liveImportDeps("http://127.0.0.1:1");
const fixture = (name: string) =>
  readFile(new URL(`../testdata/import/${name}`, import.meta.url));

function depsWith(canned: unknown): { deps: ImportRouteDeps; calls: ChatMessage[][] } {
  const calls: ChatMessage[][] = [];
  const transport: ChatTransport = (m) => {
    calls.push(m);
    return Promise.resolve(canned);
  };
  return { deps: { ...live, transport }, calls };
}

const postText = (body: unknown) =>
  new Request("http://localhost/api/import/text", {
    method: "POST",
    body: typeof body === "string" ? body : JSON.stringify(body),
  });

const postPdf = (bytes: BodyInit, url = "http://x/api/import/pdf") =>
  new Request(url, {
    method: "POST",
    body: bytes,
    headers: { "content-type": "application/pdf" },
  });

const MINERU: MineruConfig = {
  python: "/fake/sonoro/.venv/bin/python",
  adapter: "/fake/sonoro/mineru_adapter.py",
  vlmUrl: "http://127.0.0.1:30000",
  vlmModel: "MinerU2.5-Pro-2605-1.2B",
};

const CONTENT_LIST = [
  { type: "header", text: "Beginner Strength", page_idx: 0 },
  { type: "text", text: "Beginner Strength, 2 weeks", text_level: 1, page_idx: 0 },
  { type: "text", text: "Week 1", text_level: 2, page_idx: 0 },
  { type: "text", text: "Day 1 - Squat day", text_level: 3, page_idx: 0 },
  {
    type: "table",
    table_body:
      "<table><tr><td>Squat</td><td>3x5</td><td>135</td></tr><tr><td>Bench Press</td><td>3x8</td><td>95</td></tr></table>",
    page_idx: 0,
  },
  { type: "text", text: "Day 2 - Press day", text_level: 3, page_idx: 0 },
  { type: "list", list_items: ["Overhead Press 3x8 65", "Pull Up 3x6"], page_idx: 0 },
  { type: "page_number", text: "1", page_idx: 0 },
  { type: "text", text: "Week 2", text_level: 2, page_idx: 0 },
  { type: "text", text: "Day 1 - Squat day", text_level: 3, page_idx: 0 },
  {
    type: "table",
    table_body:
      "<table><tr><td>Squat</td><td>3x5</td><td>140</td></tr><tr><td>Bench Press</td><td>3x8</td><td>100</td></tr></table>",
    page_idx: 0,
  },
  { type: "text", text: "Day 2 - Press day", text_level: 3, page_idx: 0 },
  { type: "list", list_items: ["Overhead Press 3x8 70", "Pull Up 3x7"], page_idx: 0 },
];

type MineruMode = "ok" | "exit2" | "leaky" | "missing" | "timeout" | "empty" | "junk";

const OK_RES: CommandResult = {
  code: 0,
  stdout: new Uint8Array(0),
  stderr: "",
  timedOut: false,
  truncated: false,
  spawnFailed: false,
};

const LEAKY_STDERR =
  "Traceback ...\n[adapter] error: auth failed for Bearer sk-live1234567890abcdef at http://127.0.0.1:30000/v1/models?api_key=hunter2 token=AbCdEf0123456789AbCdEf0123456789";

function pdfDeps(
  mode: MineruMode | "off",
  over: Partial<PdfImportDeps> & {
    transport?: ChatTransport;
    seen?: ChatMessage[][];
    specs?: CommandSpec[];
    fakePdfinfo?: CommandResult;
  } = {},
): PdfImportDeps {
  const seen = over.seen ?? [];
  const specs = over.specs ?? [];
  const run: CommandRunner = async (spec) => {
    specs.push(spec);
    if (spec.cmd === MINERU.python) {
      const out = spec.args[spec.args.indexOf("--out") + 1];
      if (mode === "missing") {
        return { ...OK_RES, code: null, spawnFailed: true, stderr: "cannot run python" };
      }
      if (mode === "timeout") return { ...OK_RES, code: null, timedOut: true };
      if (mode === "leaky") return { ...OK_RES, code: 1, stderr: LEAKY_STDERR };
      if (mode === "exit2") {
        return {
          ...OK_RES,
          code: 2,
          stderr: "[adapter] error: VLM server at http://127.0.0.1:30000 did not answer /v1/models",
        };
      }
      await mkdir(out, { recursive: true });
      const body = mode === "empty" ? "[]" : mode === "junk" ? "not json {" : JSON.stringify(CONTENT_LIST);
      await writeFile(`${out}/in_content_list.json`, body);
      return OK_RES;
    }
    if (spec.cmd.endsWith("pdfinfo") && over.fakePdfinfo) return over.fakePdfinfo;
    return runCommand(spec);
  };
  const transport: ChatTransport = over.transport ?? ((messages) => {
    seen.push(messages);
    const items = [];
    for (const line of messages[1].content.split("\n")) {
      const m = /(Squat|Bench Press|Overhead Press|Pull Up)\D+(\d+)x(\d+)(?:\D+(\d+))?/.exec(line);
      if (!m) continue;
      const item: Record<string, unknown> = {
        week: 1,
        day: 1,
        exercise: m[1],
        sets: Number(m[2]),
        reps: Number(m[3]),
      };
      if (m[4]) item["weight"] = Number(m[4]);
      items.push(item);
    }
    return Promise.resolve({ items });
  });
  return {
    run,
    imports: () => Promise.resolve({ ...live, transport }),
    mineru: mode === "off" ? null : MINERU,
    gate: createGate(1),
    pdfinfo: "/usr/bin/pdfinfo",
    pdftotext: "/usr/bin/pdftotext",
    readGate: createGate(4),
    log: () => {},
    ...over,
  };
}

test("wasm validator & describeSyntaxErrors", () => {
  expect(live.validatorFor("lb")("# Week 1\n## Day 1\nBench Press / 3x8 ?+\n")).toEqual([]);
  const unk = live.validatorFor("lb")("# Week 1\n## Day 1\nFoo Bar Baz / 3x8 ?+\n");
  expect(unk[0]).toContain("unknownExercise");
  const syn = live.validatorFor("lb")("# Week 1\n## Day 1\nBench Press / 3x\n");
  expect(syn.length === 1 && syn[0].startsWith("syntax error at line 3, column ") && syn[0].includes("rep count"))
    .toBe(true);

  const at = (line: number, col: number, suggestion?: string) => ({
    from: 0,
    to: 1,
    message: "Syntax error",
    line,
    col,
    endLine: line,
    endCol: col + 1,
    suggestion,
  });
  expect(describeSyntaxErrors([at(4, 26, "add }"), at(4, 27), at(5, 1)])).toEqual([
    "syntax error at line 4, column 26: Syntax error (add })",
    "syntax error at line 5, column 1: Syntax error",
  ]);
  const capped = describeSyntaxErrors(Array.from({ length: 8 }, (_, i) => at(i + 1, 1)), 3);
  expect(capped[3]).toBe("and 5 more lines with errors");
});

test("/api/import/text: real wasm validation, 250-item confirm and client editList validation", async () => {
  const { deps, calls } = depsWith({
    items: [
      { day: 1, dayLabel: "Push", exercise: "bench press", sets: 3, reps: 5 },
      { day: 1, exercise: "Pull Up", sets: 3, reps: 8, amrap: true },
      { day: 2, exercise: "Squat", sets: 5, reps: 5, weight: 100, unit: "kg" },
    ],
  });
  const res = await serveImportText(postText({ text: "my program" }), deps);
  const body = await res.json();
  expect(res.status === 200 && body.status === "ready").toBe(true);
  expect(body.programText).toContain("Bench Press / 3x5 ?+");
  expect(body.programText).toContain("## Day 1: Push");
  expect(body.programText).toContain("Squat / 5x5 100kg");

  const names = ["Squat", "Bench Press", "Incline Bench Press", "Pull Up", "Overhead Press"];
  const bigItems = Array.from({ length: 250 }, (_, i) => ({
    week: Math.floor(i / 20) + 1,
    day: Math.floor((i % 20) / 5) + 1,
    exercise: names[i % 5],
    sets: 3,
    reps: 5,
  }));
  const confirm = await serveImportText(postText({ editList: { items: bigItems } }), deps);
  const cBody = await confirm.json();
  expect(confirm.status === 200 && cBody.status === "ready" && cBody.items.length === 250).toBe(true);
  expect(calls.length).toBe(1);

  const badList = await serveImportText(
    postText({ editList: { items: [{ day: 1, exercise: "Squat", sets: 99999, reps: 5 }] } }),
    deps,
  );
  expect(badList.status === 422 && (await badList.json()).status === "invalid").toBe(true);
});

test("/api/import/text: request validation, 502 degraded, llamaTransport and importDepsOnce", async () => {
  const { deps, calls } = depsWith({ items: [] });
  expect((await serveImportText(new Request("http://x/", { method: "GET" }), deps)).status).toBe(405);
  for (
    const [b, s] of [
      ["not json", 400],
      [[1], 400],
      [{}, 400],
      [{ text: "x".repeat(13_000) }, 413],
      [{ text: "x".repeat(MAX_IMPORT_BODY_BYTES + 1) }, 413],
    ] as const
  ) expect((await serveImportText(postText(b), deps)).status).toBe(s);
  expect(calls.length).toBe(0);

  const down = await serveImportText(postText({ text: "x" }), {
    ...live,
    transport: () => Promise.reject(new Error("connection refused")),
  });
  expect(down.status === 502 && (await down.json()).degraded === true).toBe(true);

  const good = (() =>
    Promise.resolve(Response.json({ choices: [{ message: { content: '{"items":[]}' } }] }))) as unknown as typeof fetch;
  expect(await llamaTransport("http://x", good)([], {})).toEqual({ items: [] });
  const bad = (() =>
    Promise.resolve(Response.json({ choices: [{ message: { content: "not json" } }] }))) as unknown as typeof fetch;
  await expect(llamaTransport("http://x", bad)([], {})).rejects.toThrow();
  await expect(
    llamaTransport("http://x", (() => Promise.reject(new TypeError("refused"))) as unknown as typeof fetch)([], {}),
  ).rejects.toThrow();

  let builds = 0;
  const url = "http://127.0.0.1:1/importDepsOnce-test";
  const build = () => ++builds === 1 ? Promise.reject(new Error("wasm not built")) : Promise.resolve(live);
  const quiet = console.error;
  console.error = () => {};
  try {
    await expect(importDepsOnce(url, build)).rejects.toThrow(/wasm not built/);
  } finally {
    console.error = quiet;
  }
  const [a, b] = await Promise.all([importDepsOnce(url, build), importDepsOnce(url, build)]);
  expect(a === live && b === live && builds === 2).toBe(true);
});

test("pdfText: contentListToMarkdown, htmlTableToText and cleanPdftotext", () => {
  const md = contentListToMarkdown([
    { type: "header", text: "Running header" },
    { type: "text", text: "Program", text_level: 1 },
    { type: "text", text: "Week 1", text_level: 2 },
    { type: "list", list_items: ["Squat 3x5", " ", "Row 3x8"] },
    { type: "table", table_caption: ["T1"], table_body: "<table><tr><td>A</td><td>B</td></tr></table>" },
    { type: "page_number", text: "7" },
    { type: "footer", text: "footer" },
  ]);
  expect(md).toBe("# Program\n\n## Week 1\n\n- Squat 3x5\n- Row 3x8\n\nT1\nA | B");
  expect(contentListToMarkdown(null)).toBe("");
  expect(
    contentListToMarkdown([
      null,
      { type: "text", text: "kept", text_level: 99 },
      { type: "text", text: "neg", text_level: -3 },
      { type: "list", list_items: "nope" },
    ]),
  ).toBe("###### kept\n\nneg");
  expect(
    contentListToMarkdown(Array.from({ length: 2000 }, () => ({ type: "text", text: "x".repeat(1000) }))).length,
  ).toBeLessThanOrEqual(MAX_PDF_TEXT_CHARS);

  expect(
    htmlTableToText(
      '<table><tr><th>Lift</th><th colspan="2">Sets &amp; reps</th></tr>' +
        "<tr><td>Bench&nbsp;Press<script>alert(1)</script></td><td>3&#x78;8</td><td>&#39;95&#39;</td></tr></table>",
    ),
  ).toBe("Lift | Sets & reps\nBench Press alert(1) | 3x8 | '95'");
  expect(htmlTableToText("&#0;&#xD800;&#99999999;")).toBe("&#99999999;");

  expect(cleanPdftotext("Week 1\r\n\tSquat        3x5      135\u0000\u0007\n\n\n\n\nDay 2\fBench 3x8\n"))
    .toBe("Week 1\nSquat  3x5  135\n\nDay 2\n\nBench 3x8");
  expect(cleanPdftotext("y".repeat(MAX_PDF_TEXT_CHARS + 50)).length).toBeLessThanOrEqual(
    MAX_PDF_TEXT_CHARS,
  );
});

test("/api/import/pdf: MinerU happy path, args, scratch cleanup, units=kg, multipart and gate", async () => {
  const seen: ChatMessage[][] = [];
  const specs: CommandSpec[] = [];
  const pdf = await fixture("workout.pdf");
  const res = await handlePdfImport(postPdf(pdf), pdfDeps("ok", { seen, specs }));
  const body = await res.json();
  expect(res.status === 200 && body.status === "ready").toBe(true);
  expect(body.source).toMatchObject({ engine: "mineru", fallback: false, pages: 1, chunks: 4 });
  expect(seen.length).toBe(4);
  expect(body.items.map((i: Record<string, unknown>) => [i.week, i.day, i.exercise, i.weight])).toEqual([
    [1, 1, "Squat", 135],
    [1, 1, "Bench Press", 95],
    [1, 2, "Overhead Press", 65],
    [1, 2, "Pull Up", undefined],
    [2, 1, "Squat", 140],
    [2, 1, "Bench Press", 100],
    [2, 2, "Overhead Press", 70],
    [2, 2, "Pull Up", undefined],
  ]);

  const adapter = specs.find((s) => s.cmd === MINERU.python)!;
  expect(adapter.ownSession).toBe(true);
  expect(adapter.args[0]).toBe(MINERU.adapter);
  expect(adapter.args.includes("--no-image-analysis")).toBe(true);
  const out = adapter.args[adapter.args.indexOf("--out") + 1];
  expect(await stat(out.replace(/\/mineru$/, "")).then(() => false, () => true)).toBe(true);
  expect(specs.some((s) => s.cmd.endsWith("pdftotext"))).toBe(false);

  const form = new FormData();
  form.set("file", new Blob([pdf], { type: "application/pdf" }), "w.pdf");
  const kg = await handlePdfImport(
    new Request("http://x/api/import/pdf?units=kg", { method: "POST", body: form }),
    pdfDeps("ok"),
  );
  expect((await kg.json()).programText).toContain("135kg");

  const gate = createGate(1);
  const held = gate.tryEnter()!;
  expect((await handlePdfImport(postPdf(pdf), pdfDeps("ok", { gate }))).status).toBe(429);
  held();
});

test("/api/import/pdf: MinerU fallback table and secret redaction", async () => {
  const pdf = await fixture("workout.pdf");
  const logged: string[] = [];
  const modes: [MineruMode | "off", string][] = [
    ["exit2", "MinerU is not ready"],
    ["leaky", "MinerU failed"],
    ["missing", "not installed"],
    ["timeout", "timed out"],
    ["empty", "found no text"],
    ["junk", "MinerU failed"],
    ["off", "switched off"],
  ];
  for (const [mode, reason] of modes) {
    const res = await handlePdfImport(
      postPdf(pdf),
      pdfDeps(mode, { log: (m) => logged.push(m) }),
    );
    const body = await res.json();
    expect(res.status === 200 && body.source.engine === "pdftotext" && body.items.length === 8, mode)
      .toBe(true);
    expect(body.source.notice, mode).toContain(reason);
    const raw = JSON.stringify(body);
    for (const secret of ["hunter2", "sk-live", "127.0.0.1", "AbCdEf", "http://", "v1/models"]) {
      expect(raw.includes(secret), `${mode} leaks ${secret}`).toBe(false);
    }
  }
  const allLogs = logged.join("\n");
  for (const secret of ["hunter2", "sk-live", "127.0.0.1", "AbCdEf"]) {
    expect(allLogs.includes(secret)).toBe(false);
  }
  expect(redactLogLine("see https://user:pw@host:8443/p?x=1 now")).toBe("see <url> now");
  expect(redactLogLine("Bearer abc.def api-key = hunter2 sk-abcdefgh12345678")).toBe(
    "Bearer <redacted> api-key=<redacted> <redacted>",
  );
});

test("/api/import/pdf: scan.pdf, pre-model rejections and degraded downstream", async () => {
  const seen: ChatMessage[][] = [];
  const specs: CommandSpec[] = [];
  const scan = await fixture("scan.pdf");
  const pdf = await fixture("workout.pdf");

  const scanDown = await handlePdfImport(postPdf(scan), pdfDeps("exit2", { seen }));
  const sb = await scanDown.json();
  expect(scanDown.status === 422 && sb.error === SCAN_MESSAGE && sb.scan === true).toBe(true);

  const scanEmpty = await handlePdfImport(postPdf(scan), pdfDeps("empty", { seen }));
  expect(scanEmpty.status === 422 && (await scanEmpty.json()).error === "No text could be read from this PDF.")
    .toBe(true);

  const big = new Uint8Array(PDF_LIMITS.maxBytes + 4096);
  big.set(new TextEncoder().encode("%PDF-1.4"));
  expect((await handlePdfImport(postPdf(big), pdfDeps("ok", { specs, seen }))).status).toBe(413);
  expect(specs.length).toBe(0);

  expect(
    (await handlePdfImport(
      postPdf(pdf),
      pdfDeps("ok", { seen, fakePdfinfo: { ...OK_RES, stdout: new TextEncoder().encode("Pages: 41\n") } }),
    )).status,
  ).toBe(413);
  expect(
    (await handlePdfImport(
      postPdf(pdf),
      pdfDeps("ok", { seen, fakePdfinfo: { ...OK_RES, code: 1, stderr: "Incorrect password" } }),
    )).status,
  ).toBe(422);
  expect(
    (await handlePdfImport(postPdf(new TextEncoder().encode("%PDF-1.4\nnot a pdf\n")), pdfDeps("ok", { seen }))).status,
  ).toBe(422);
  expect((await handlePdfImport(postPdf("just text"), pdfDeps("ok", { seen }))).status).toBe(415);
  expect(
    (await handlePdfImport(postPdf(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0, 0, 0, 0])), pdfDeps("ok", { seen }))).status,
  ).toBe(415);
  expect((await handlePdfImport(new Request("http://x/", { method: "GET" }), pdfDeps("ok"))).status).toBe(405);
  expect(seen.length).toBe(0);

  const noWasmSpecs: CommandSpec[] = [];
  const noWasm = await handlePdfImport(
    postPdf(pdf),
    pdfDeps("ok", { specs: noWasmSpecs, imports: () => Promise.reject(new Error("wasm not built")) }),
  );
  expect(noWasm.status === 503 && (await noWasm.json()).degraded === true).toBe(true);
  expect(noWasmSpecs.some((s) => s.cmd === MINERU.python)).toBe(false);

  const down = await handlePdfImport(
    postPdf(pdf),
    pdfDeps("ok", { transport: () => Promise.reject(new Error("connection refused")) }),
  );
  const db = await down.json();
  expect(down.status === 502 && db.degraded === true && db.source.engine === "mineru").toBe(true);
});
