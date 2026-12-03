import { mkdtemp, readFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expect, test } from "bun:test";

import { type CommandSpec, createGate, runCommand } from "./exec.ts";
import {
  cleanTranscript,
  E4B_DEFAULTS,
  E4B_INSTRUCTION,
  serveTranscribe,
  sniffAudio,
  TRANSCRIBE_LIMITS,
  type TranscribeDeps,
  wavInfo,
  WHISPER_DEFAULTS,
  WHISPER_PROMPT,
} from "./transcribe.ts";

const fixture = (name: string) =>
  readFile(new URL(`../testdata/import/${name}`, import.meta.url));
const upload = (bytes: BodyInit, type = "audio/wav") =>
  new Request("http://x/api/transcribe", {
    method: "POST",
    body: bytes,
    headers: { "content-type": type },
  });

type Behaviour = "ok" | "down" | "http500" | "notjson";

function fakeBackends(opts: {
  e4b: Behaviour;
  whisper: Behaviour;
  whisperText?: string;
  hold?: Promise<void>;
}) {
  const seen = {
    e4b: [] as { url: string; body: Record<string, unknown> }[],
    whisper: [] as { url: string; form: FormData }[],
  };
  const behave = (b: Behaviour, ok: () => Response): Response => {
    if (b === "down") throw new TypeError("connection refused");
    if (b === "http500") return Response.json({ error: { message: "boom" } }, { status: 500 });
    if (b === "notjson") return new Response("<html>nope</html>");
    return ok();
  };
  const fetchFn = (async (input: string | URL | Request, init?: RequestInit) => {
    const url = String(input);
    if (url.startsWith(E4B_DEFAULTS.baseUrl)) {
      seen.e4b.push({ url, body: JSON.parse(String(init?.body)) });
      if (opts.hold) await opts.hold;
      return behave(opts.e4b, () =>
        Response.json({
          choices: [{ message: { content: " bench press 3 sets of 5 at 135 " } }],
        }));
    }
    if (url.startsWith(WHISPER_DEFAULTS.baseUrl)) {
      seen.whisper.push({ url, form: init?.body as FormData });
      return behave(opts.whisper, () =>
        Response.json({
          text: opts.whisperText ?? " Bench press 3 sets of 5 at 135.\n",
        }));
    }
    throw new Error(`unexpected fetch ${url}`);
  }) as unknown as typeof fetch;
  return { fetchFn, seen };
}

function depsWith(fetchFn: typeof fetch, extra: Partial<TranscribeDeps> = {}) {
  const specs: CommandSpec[] = [];
  const deps: TranscribeDeps = {
    run: (s) => (specs.push(s), runCommand(s)),
    fetchFn,
    e4bUrl: E4B_DEFAULTS.baseUrl,
    whisperUrl: WHISPER_DEFAULTS.baseUrl,
    ffmpeg: "/usr/bin/ffmpeg",
    gate: createGate(2),
    ...extra,
  };
  return { deps, specs };
}

test("sniffAudio: accepts real containers and rejects playlists, PDFs and empty", async () => {
  expect(sniffAudio(await fixture("tone-8k.wav"))?.label).toBe("wav");
  expect(sniffAudio(await fixture("tone.webm"))?.label).toBe("webm");
  expect(sniffAudio(new TextEncoder().encode("OggS...."))?.label).toBe("ogg");
  expect(sniffAudio(new Uint8Array([0xff, 0xfb, 0x90, 0x00]))?.label).toBe("mp3");
  expect(sniffAudio(new TextEncoder().encode("....ftypM4A "))?.label).toBe("mp4");
  expect(sniffAudio(new TextEncoder().encode("#EXTM3U\nfile:///etc/passwd"))).toBeNull();
  expect(sniffAudio(new TextEncoder().encode("ffconcat version 1.0\n"))).toBeNull();
  expect(sniffAudio(new Uint8Array(0))).toBeNull();
  expect(sniffAudio(await fixture("workout.pdf"))).toBeNull();
});

test("E4B happy path: WAV + WebM decoded via pinned ffmpeg args to 16 kHz mono WAV", async () => {
  const { fetchFn, seen } = fakeBackends({ e4b: "ok", whisper: "down" });
  const { deps, specs } = depsWith(fetchFn);
  const res = await serveTranscribe(upload(await fixture("tone-8k.wav")), deps);
  const body = await res.json();
  expect(res.status === 200 && body.engine === "e4b" && !body.fallback).toBe(true);
  expect(body.text).toBe("bench press 3 sets of 5 at 135");
  expect(Math.abs(body.durationSec - 0.6)).toBeLessThan(0.11);
  expect(seen.whisper.length).toBe(0);

  const messages = seen.e4b[0].body["messages"] as {
    content: { type: string; text?: string; input_audio?: { data: string; format: string } }[];
  }[];
  expect(messages[0].content.find((p) => p.type === "text")?.text).toBe(E4B_INSTRUCTION);
  const b64 = messages[0].content.find((p) => p.type === "input_audio")!.input_audio!.data;
  const info = wavInfo(Uint8Array.from(atob(b64), (c) => c.charCodeAt(0)));
  expect([info?.sampleRate, info?.channels, info?.bits]).toEqual([16000, 1, 16]);

  const args = specs[0].args;
  expect(args[args.indexOf("-f") + 1]).toBe("wav");
  expect(args[args.indexOf("-protocol_whitelist") + 1]).toBe("file");
  expect(args[args.indexOf("-t") + 1]).toBe("31");

  const webm = await serveTranscribe(upload(await fixture("tone.webm"), "audio/webm"), deps);
  expect(webm.status === 200 && (await webm.json()).engine === "e4b").toBe(true);
});

test("whisper fallback, cleanup and both-down 502", async () => {
  const wav = await fixture("tone-8k.wav");
  for (const mode of ["down", "http500", "notjson"] as const) {
    const { fetchFn, seen } = fakeBackends({ e4b: mode, whisper: "ok" });
    const res = await serveTranscribe(upload(wav), depsWith(fetchFn).deps);
    const body = await res.json();
    expect(res.status === 200 && body.engine === "whisper" && body.fallback, mode).toBe(true);
    if (mode === "down") {
      const form = seen.whisper[0].form;
      expect(form.get("prompt")).toBe(WHISPER_PROMPT);
      const info = wavInfo(new Uint8Array(await (form.get("file") as File).arrayBuffer()));
      expect([info?.sampleRate, info?.channels, info?.bits]).toEqual([16000, 1, 16]);
    }
  }

  const blank = fakeBackends({ e4b: "down", whisper: "ok", whisperText: " [BLANK_AUDIO]\n" });
  expect((await (await serveTranscribe(upload(wav), depsWith(blank.fetchFn).deps)).json()).text)
    .toBe("");
  expect(cleanTranscript(' "squat 5 by 5\nat 225" ')).toBe("squat 5 by 5 at 225");
  expect(cleanTranscript("x".repeat(5000)).length).toBe(TRANSCRIBE_LIMITS.maxTranscriptChars);

  const bothDown = await serveTranscribe(
    upload(wav),
    depsWith(fakeBackends({ e4b: "down", whisper: "down" }).fetchFn).deps,
  );
  const b = await bothDown.json();
  expect(bothDown.status === 502 && b.degraded === true && b.error.includes("E4B") && b.error.includes("whisper"))
    .toBe(true);
});

test("rejections: >30s clip, non-audio/M3U 415, corrupt 422, empty 400, oversize 413, missing ffmpeg 503", async () => {
  const { fetchFn, seen } = fakeBackends({ e4b: "ok", whisper: "ok" });
  const { deps, specs } = depsWith(fetchFn);

  const tooBig = new Uint8Array(TRANSCRIBE_LIMITS.maxUploadBytes + 2048);
  tooBig.set(new TextEncoder().encode("RIFF\0\0\0\0WAVE"));
  expect((await serveTranscribe(upload(tooBig), deps)).status).toBe(413);
  expect((await serveTranscribe(upload(await fixture("workout.pdf")), deps)).status).toBe(415);
  expect((await serveTranscribe(upload("#EXTM3U\nfile:///etc/passwd\n"), deps)).status).toBe(415);
  expect((await serveTranscribe(upload(new Uint8Array(0)), deps)).status).toBe(400);
  expect(specs.length).toBe(0);

  const junk = new Uint8Array(2000);
  junk.set(new TextEncoder().encode("RIFF\0\0\0\0WAVEfmt "));
  expect((await serveTranscribe(upload(junk), deps)).status).toBe(422);

  const noFfmpeg = await serveTranscribe(
    upload(await fixture("tone-8k.wav")),
    depsWith(fetchFn, { ffmpeg: "/nonexistent/ffmpeg" }).deps,
  );
  expect(noFfmpeg.status === 503 && (await noFfmpeg.json()).degraded === true).toBe(true);

  const dir = await mkdtemp(join(tmpdir(), "qala-test-"));
  try {
    const long = `${dir}/long.wav`;
    const made = await runCommand({
      cmd: "/usr/bin/ffmpeg",
      args: [
        "-nostdin", "-y", "-loglevel", "error", "-f", "lavfi",
        "-i", "anullsrc=r=8000:cl=mono", "-t", "33", "-c:a", "pcm_s16le", long,
      ],
      timeoutMs: 20_000,
    });
    expect(made.code).toBe(0);
    const over = await serveTranscribe(upload(await readFile(long)), deps);
    expect(over.status).toBe(422);
    expect((await over.json()).error).toContain("longer than 30 seconds");
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
  expect(seen.e4b.length).toBe(0);
});

test("method 405 and processing gate 429", async () => {
  const wav = await fixture("tone-8k.wav");
  let release!: () => void;
  const slow = fakeBackends({
    e4b: "ok",
    whisper: "ok",
    hold: new Promise<void>((r) => (release = r)),
  });
  const { deps } = depsWith(slow.fetchFn, { gate: createGate(1) });
  expect((await serveTranscribe(new Request("http://x/", { method: "GET" }), deps)).status)
    .toBe(405);

  const first = serveTranscribe(upload(wav), deps);
  for (let i = 0; i < 100 && slow.seen.e4b.length === 0; i++) {
    await new Promise((r) => setTimeout(r, 20));
  }
  expect((await serveTranscribe(upload(wav), deps)).status).toBe(429);
  release();
  expect((await first).status).toBe(200);
  expect((await serveTranscribe(upload(wav), deps)).status).toBe(200);
});
