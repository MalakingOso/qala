import { mkdtemp, readFile, rm, stat } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expect, test } from "bun:test";

import { createGate, createKeyedGate, runCommand } from "./exec.ts";
import { readUpload, readUploadGated, UploadError } from "./upload.ts";

const text = (b: Uint8Array) => new TextDecoder().decode(b);
const post = (body: BodyInit, headers: Record<string, string> = {}) =>
  new Request("http://x/up", { method: "POST", body, headers });

async function statusOf(p: Promise<unknown>): Promise<number> {
  try {
    await p;
    return 200;
  } catch (err) {
    if (err instanceof UploadError) return err.status;
    throw err;
  }
}

function stalledRequest(first: Uint8Array): Request {
  let sent = false;
  return new Request("http://x/up", {
    method: "POST",
    body: new ReadableStream<Uint8Array>({
      pull(c) {
        if (!sent) {
          sent = true;
          c.enqueue(first);
          return;
        }
        return new Promise<void>(() => {});
      },
    }),
    // @ts-expect-error duplex is required for stream bodies
    duplex: "half",
  });
}

test("runCommand: literal args, scrubbed env, stdin, missing binary, timeout and stdout cap", async () => {
  const echo = await runCommand({
    cmd: "/bin/echo",
    args: ["$(echo pwned); `id` && x", "a b"],
    timeoutMs: 5000,
  });
  expect(echo.code).toBe(0);
  expect(text(echo.stdout).trim()).toBe("$(echo pwned); `id` && x a b");

  process.env.QALA_TEST_SECRET = "hunter2";
  try {
    const env = await runCommand({ cmd: "/usr/bin/env", args: [], timeoutMs: 5000 });
    expect(text(env.stdout)).not.toContain("hunter2");
    const cat = await runCommand({
      cmd: "/bin/cat",
      args: [],
      stdin: new TextEncoder().encode("hello"),
      timeoutMs: 5000,
    });
    expect(text(cat.stdout)).toBe("hello");
  } finally {
    delete process.env.QALA_TEST_SECRET;
  }

  const missing = await runCommand({ cmd: "/nonexistent/qala-test", args: [], timeoutMs: 5000 });
  expect(missing.spawnFailed && missing.code === null && missing.stderr.includes("cannot run"))
    .toBe(true);

  const slow = await runCommand({ cmd: "/bin/sleep", args: ["30"], timeoutMs: 150 });
  expect(slow.timedOut && slow.code === null).toBe(true);

  const loud = await runCommand({
    cmd: "/usr/bin/yes",
    args: [],
    timeoutMs: 10_000,
    maxStdoutBytes: 4096,
  });
  expect(loud.truncated && loud.code === null && loud.stdout.length <= 4096).toBe(true);
});

test("runCommand: ownSession kills forked workers on timeout", async () => {
  const dir = await mkdtemp(join(tmpdir(), "qala-exec-"));
  try {
    const pidFile = `${dir}/pid`;
    const r = await runCommand({
      cmd: "/bin/sh",
      args: ["-c", `sleep 60 & echo $! > "${pidFile}"; wait`],
      timeoutMs: 250,
      ownSession: true,
    });
    expect(r.timedOut).toBe(true);
    const pid = (await readFile(pidFile, "utf8")).trim();
    let alive = true;
    for (let i = 0; i < 40 && alive; i++) {
      try {
        await stat(`/proc/${pid}`);
        await new Promise((res) => setTimeout(res, 50));
      } catch {
        alive = false;
      }
    }
    expect(alive).toBe(false);
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
});

test("gates: capacity, per-key isolation and idempotent release", () => {
  const gate = createGate(2);
  const a = gate.tryEnter();
  const b = gate.tryEnter();
  expect(a !== null && b !== null && gate.tryEnter() === null).toBe(true);
  a!();
  a!();
  expect(gate.tryEnter() !== null && gate.tryEnter() === null).toBe(true);

  const kg = createKeyedGate(1);
  const ka = kg.tryEnter("a");
  expect(ka !== null && kg.tryEnter("a") === null && kg.tryEnter("b") !== null).toBe(true);
  ka!();
  ka!();
  expect(kg.tryEnter("a")).not.toBeNull();
});

test("readUpload: raw, multipart, empty/oversize/chunked/malformed Content-Length", async () => {
  const raw = await readUpload(
    post(new Uint8Array([1, 2, 3]), { "content-type": "audio/wav" }),
    100,
  );
  expect([...raw.bytes]).toEqual([1, 2, 3]);
  expect(raw.contentType).toBe("audio/wav");

  const form = new FormData();
  form.set("file", new Blob([new Uint8Array([9, 8])], { type: "audio/webm" }), "c.webm");
  expect([...(await readUpload(post(form), 100)).bytes]).toEqual([9, 8]);

  expect(await statusOf(readUpload(post(new Uint8Array(0)), 100))).toBe(400);
  expect(await statusOf(readUpload(post(new Uint8Array(500_000)), 100))).toBe(413);

  let sent = 0;
  const chunked = new Request("http://x/up", {
    method: "POST",
    body: new ReadableStream<Uint8Array>({
      pull(c) {
        sent += 64;
        c.enqueue(new Uint8Array(64));
        if (sent > 1_000_000) c.close();
      },
    }),
    // @ts-expect-error duplex is required for stream bodies
    duplex: "half",
  });
  expect(await statusOf(readUpload(chunked, 1000))).toBe(413);
  expect(sent).toBeLessThan(100_000);

  const noFile = new FormData();
  noFile.set("note", "hi");
  expect(await statusOf(readUpload(post(noFile), 100))).toBe(400);
  const big = new FormData();
  big.set("file", new Blob([new Uint8Array(5000)]), "b.bin");
  expect(await statusOf(readUpload(post(big), 100))).toBe(413);

  for (const bad of ["abc", "-5", "1e3", "12 34", "0x10"]) {
    expect(
      await statusOf(
        readUpload(post(new Uint8Array([1, 2, 3]), { "content-length": bad }), 100),
      ),
      bad,
    ).toBe(400);
  }
});

test("readUpload timeouts: deadline 408, idle 408 and steady stream succeeds", async () => {
  expect(
    await statusOf(
      readUpload(stalledRequest(new Uint8Array(100)), 1000, {
        timeoutMs: 120,
        idleTimeoutMs: 60_000,
      }),
    ),
  ).toBe(408);

  const idleErr = await readUpload(stalledRequest(new Uint8Array(10)), 1000, {
    timeoutMs: 60_000,
    idleTimeoutMs: 100,
  }).catch((e) => e);
  expect(idleErr instanceof UploadError && idleErr.status === 408).toBe(true);

  let n = 0;
  const steady = new Request("http://x/up", {
    method: "POST",
    body: new ReadableStream<Uint8Array>({
      async pull(c) {
        await new Promise((r) => setTimeout(r, 35));
        if (++n > 5) return c.close();
        c.enqueue(new Uint8Array(10));
      },
    }),
    // @ts-expect-error duplex is required for stream bodies
    duplex: "half",
  });
  expect(
    (await readUpload(steady, 1000, { timeoutMs: 60_000, idleTimeoutMs: 150 })).bytes.length,
  ).toBe(50);
});

test("readUploadGated: per-identity 429, global 503, anonymous allowed and slots released", async () => {
  const withId = (req: Request, login: string) => {
    const headers = new Headers(req.headers);
    headers.set("tailscale-user-login", login);
    return new Request(req, { headers });
  };
  const identityGate = createKeyedGate(1);
  const gate = createGate(8);
  const opts = { timeoutMs: 200, idleTimeoutMs: 60_000, gate, identityGate };
  const mine = () => stalledRequest(new Uint8Array(10));

  const first = statusOf(readUploadGated(withId(mine(), "Me@Example.com"), 1000, opts));
  expect(await statusOf(readUploadGated(withId(mine(), " me@example.com "), 1000, opts))).toBe(429);
  const other = statusOf(readUploadGated(withId(mine(), "you@example.com"), 1000, opts));
  const anon = statusOf(readUploadGated(mine(), 1000, opts));
  expect([await first, await other, await anon]).toEqual([408, 408, 408]);

  const again = await readUploadGated(
    withId(post(new Uint8Array([7])), "me@example.com"),
    100,
    opts,
  );
  expect([...again.bytes]).toEqual([7]);

  const fullGate = createGate(0);
  expect(
    await statusOf(
      readUploadGated(post(new Uint8Array([1])), 100, { gate: fullGate }),
    ),
  ).toBe(503);
});

test("readUpload cuts off chunked oversize body over real HTTP", async () => {
  let seenLength: string | null = "unset";
  const server = Bun.serve({
    hostname: "127.0.0.1",
    port: 0,
    async fetch(req) {
      seenLength = req.headers.get("content-length");
      try {
        await readUpload(req, 1000);
        return new Response("ok");
      } catch (err) {
        return new Response("refused", {
          status: err instanceof UploadError ? err.status : 500,
        });
      }
    },
  });
  try {
    let sent = 0;
    const body = new ReadableStream<Uint8Array>({
      pull(c) {
        if (sent >= 20_000_000) return c.close();
        sent += 65_536;
        c.enqueue(new Uint8Array(65_536));
      },
    });
    const res = await fetch(`http://127.0.0.1:${server.port}/`, {
      method: "POST",
      body,
      // @ts-expect-error duplex is required for stream bodies
      duplex: "half",
    }).catch(() => null);
    if (res !== null) {
      expect(res.status).toBe(413);
      await res.body?.cancel();
    }
    expect(seenLength).toBeNull();
    expect(sent).toBeLessThan(20_000_000);
  } finally {
    await server.stop(true);
  }
});
