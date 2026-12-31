import { copyFile, mkdir, mkdtemp, readdir, rm, utimes, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expect, test } from "bun:test";

import {
  assertLoopbackBind,
  AuthError,
  isLoopbackHost,
  normalizeLogin,
  requireUser,
  userIdFromRequest,
} from "./auth.ts";
import { readTextCapped } from "./body.ts";
import { glo30TileName } from "./elevation.ts";
import {
  diagnostics,
  fmt,
  loadLspp,
  loadLsppFrom,
  LsppUnavailableError,
} from "./lspp.ts";
import { createHandler, createState, startServer } from "./mod.ts";
import {
  parseRange as parseStaticRange,
  resolveStaticPath,
  serveStatic,
} from "./static.ts";
import {
  createRegionHandler,
  createTilesHandler,
  MAX_REGIONS,
  parseRange as parseTileRange,
  resolveTilePath,
} from "./tiles.ts";

function post(
  body: BodyInit | null,
  headers: Record<string, string> = {},
): Request {
  return new Request("http://qala.test/x", {
    method: "POST",
    headers,
    body,
    // @ts-ignore fetch needs duplex for stream bodies
    duplex: "half",
  });
}

function countingStream(chunks: number, size: number) {
  const state = { pulled: 0, canceled: false };
  let sent = 0;
  const stream = new ReadableStream<Uint8Array>({
    pull(c) {
      if (sent >= chunks) return c.close();
      sent++;
      state.pulled += size;
      c.enqueue(new Uint8Array(size).fill(0x61));
    },
    cancel() {
      state.canceled = true;
    },
  });
  return { stream, state };
}

test("auth: Tailscale identity, 401 and loopback bind refusal", () => {
  const req = (h: Record<string, string> = {}) =>
    new Request("http://127.0.0.1:8500/sync", { headers: h });
  expect(userIdFromRequest(req({ "Tailscale-User-Login": "Berkley" }))).toBe(
    "berkley",
  );
  expect(normalizeLogin("  Alice@Example  ")).toBe("alice@example");
  expect(userIdFromRequest(req())).toBeNull();
  expect(userIdFromRequest(req({ "Tailscale-User-Login": "  " }))).toBeNull();
  expect(() => requireUser(req())).toThrow(AuthError);

  for (const ok of ["127.0.0.1", "127.0.0.2", "::1", "localhost"]) {
    assertLoopbackBind(ok);
  }
  for (const bad of ["0.0.0.0", "192.168.1.5", "100.105.14.62", "example.com"]) {
    expect(() => assertLoopbackBind(bad)).toThrow();
  }
  expect(isLoopbackHost("128.0.0.1")).toBe(false);
  expect(isLoopbackHost("127.255.255.255")).toBe(true);
});

test("readTextCapped: streaming 413, lying/oversize Content-Length and byte counting", async () => {
  const c1 = countingStream(10_000, 1024);
  const r1 = await readTextCapped(post(c1.stream), 4096);
  expect(r1).toEqual({ ok: false, status: 413, error: "request body too large" });
  expect(c1.state.pulled).toBeLessThan(4096 + 8 * 1024);
  expect(c1.state.canceled).toBe(true);

  const lying = await readTextCapped(
    post("x".repeat(5000), { "content-length": "10" }),
    1000,
  );
  expect(!lying.ok && lying.status === 413).toBe(true);

  const c2 = countingStream(10, 100);
  const over = await readTextCapped(
    post(c2.stream, { "content-length": "5000" }),
    1000,
  );
  expect(!over.ok && over.status === 413 && c2.state.pulled <= 100 && c2.state.canceled)
    .toBe(true);

  expect(!(await readTextCapped(post("ééé"), 5)).ok).toBe(true);
  expect(await readTextCapped(post("ééé"), 6)).toEqual({ ok: true, text: "ééé" });
});

test("readTextCapped: split UTF-8, exact fit, empty, invalid Content-Length and errored stream", async () => {
  const bytes = new TextEncoder().encode('{"text":"café ☕"}');
  const split = bytes.indexOf(0xe2) + 1;
  const splitStream = new ReadableStream<Uint8Array>({
    start(c) {
      c.enqueue(bytes.slice(0, split));
      c.enqueue(bytes.slice(split));
      c.close();
    },
  });
  expect(await readTextCapped(post(splitStream), 1000)).toEqual({
    ok: true,
    text: '{"text":"café ☕"}',
  });
  expect(await readTextCapped(post("hello", { "content-length": "5" }), 5))
    .toEqual({ ok: true, text: "hello" });
  expect(await readTextCapped(new Request("http://qala.test/x"), 100)).toEqual({
    ok: true,
    text: "",
  });

  for (const bad of ["abc", "-5", "1e3", "12 34", "", "0x10", "1.5"]) {
    const r = await readTextCapped(post("hello", { "content-length": bad }), 1000);
    expect(!r.ok && r.status === 400, bad).toBe(true);
  }
  const broken = new ReadableStream<Uint8Array>({
    pull(c) {
      c.error(new Error("reset"));
    },
  });
  expect(await readTextCapped(post(broken), 100)).toEqual({
    ok: false,
    status: 400,
    error: "could not read body",
  });
});

test("serveStatic: traversal, MIME, SPA fallback, 206/416 and ignored ranges", async () => {
  const dir = await mkdtemp(join(tmpdir(), "qala-dist-"));
  try {
    const video = Uint8Array.from({ length: 1000 }, (_, i) => i % 251);
    await mkdir(`${dir}/assets`, { recursive: true });
    await mkdir(`${dir}/wasm/a`, { recursive: true });
    await writeFile(`${dir}/index.html`, "<html>qala</html>");
    await writeFile(`${dir}/assets/app.js`, "console.log(1)");
    await writeFile(`${dir}/assets/intro.mp4`, video);
    await copyFile(`${dir}/assets/intro.mp4`, `${dir}/assets/intro.webm`);
    await writeFile(`${dir}/wasm/a/mod.wasm`, new Uint8Array([0, 0x61, 0x73, 0x6d]));

    expect(resolveStaticPath(dir, "/")).toBe(`${dir}/index.html`);
    expect(resolveStaticPath(dir, "/../mod.ts")).toBeNull();
    expect(resolveStaticPath(dir, "/%2e%2e/mod.ts")).toBeNull();

    const js = await serveStatic(new Request("http://127.0.0.1:8500/assets/app.js"), dir);
    expect(js.status).toBe(200);
    expect(js.headers.get("content-type")).toContain("javascript");

    const spa = await serveStatic(new Request("http://127.0.0.1:8500/plan"), dir);
    expect(spa.status).toBe(200);
    expect(await spa.text()).toContain("qala");

    expect((await serveStatic(new Request("http://127.0.0.1:8500/assets/gone.js"), dir)).status)
      .toBe(404);

    const wasm = await serveStatic(new Request("http://127.0.0.1:8500/wasm/a/mod.wasm"), dir);
    expect(wasm.headers.get("content-type")).toBe("application/wasm");
    await wasm.body?.cancel();

    const webm = await serveStatic(new Request("http://127.0.0.1:8500/assets/intro.webm"), dir);
    expect(webm.headers.get("content-type")).toBe("video/webm");
    await webm.body?.cancel();

    const getRange = (range: string, method = "GET", extra: Record<string, string> = {}) =>
      serveStatic(
        new Request("http://127.0.0.1:8500/assets/intro.mp4", {
          method,
          headers: { range, ...extra },
        }),
        dir,
      );

    const r1 = await getRange("bytes=10-19");
    expect(r1.status).toBe(206);
    expect(r1.headers.get("content-range")).toBe("bytes 10-19/1000");
    expect(new Uint8Array(await r1.arrayBuffer())).toEqual(video.subarray(10, 20));

    const suffix = await getRange("bytes=-5");
    expect(suffix.headers.get("content-range")).toBe("bytes 995-999/1000");
    expect(new Uint8Array(await suffix.arrayBuffer())).toEqual(video.subarray(995));

    const clamped = await getRange("bytes=900-5000");
    expect(clamped.status === 206 && clamped.headers.get("content-range") === "bytes 900-999/1000")
      .toBe(true);
    await clamped.body?.cancel();

    const head = await getRange("bytes=0-99", "HEAD");
    expect(head.status === 206 && head.headers.get("content-length") === "100" && head.body === null)
      .toBe(true);

    for (const bad of ["bytes=1000-", "bytes=5000-6000", "bytes=-0"]) {
      const r = await getRange(bad);
      expect(r.status === 416 && r.headers.get("content-range") === "bytes */1000", bad)
        .toBe(true);
      await r.body?.cancel();
    }
    for (const ign of ["bytes=0-1,5-6", "items=0-5", "bytes=9-3", "nonsense"]) {
      const r = await getRange(ign);
      expect(r.status, ign).toBe(200);
      await r.body?.cancel();
    }
    const ifRange = await getRange("bytes=0-9", "GET", { "if-range": '"etag"' });
    expect(ifRange.status).toBe(200);
    await ifRange.body?.cancel();
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
});

test("tiles, parseRange and GLO-30 tile naming", async () => {
  for (const fn of [parseStaticRange, parseTileRange]) {
    expect(fn("bytes=0-9", 100)).toEqual({ start: 0, end: 9 });
    expect(fn("bytes=90-", 100)).toEqual({ start: 90, end: 99 });
    expect(fn("bytes=-10", 100)).toEqual({ start: 90, end: 99 });
    expect(fn("bytes=0-999", 100)).toEqual({ start: 0, end: 99 });
    expect(fn("bytes=100-200", 100)).toBe("unsatisfiable");
    expect(fn("items=0-9", 100)).toBeNull();
    expect(fn("bytes=9-3", 100)).toBeNull();
    expect(fn(null, 100)).toBeNull();
  }

  expect(glo30TileName(52.37, 4.9)).toBe("Copernicus_DSM_COG_10_N52_00_E004_00_DEM.tif");
  expect(glo30TileName(-33.8, 151.2)).toBe("Copernicus_DSM_COG_10_S34_00_E151_00_DEM.tif");
  expect(glo30TileName(0, -0.5)).toBe("Copernicus_DSM_COG_10_N00_00_W001_00_DEM.tif");

  const dir = await mkdtemp(join(tmpdir(), "qala-tiles-"));
  try {
    const tile = new Uint8Array(100).map((_, i) => i % 256);
    await mkdir(`${dir}/12/654`, { recursive: true });
    await writeFile(`${dir}/12/654/1583.mvt`, tile);
    await writeFile(`${dir}/region.pmtiles`, tile);

    expect(resolveTilePath(dir, "/tiles/12/654/1583.mvt")).toBe(`${dir}/12/654/1583.mvt`);
    expect(resolveTilePath(dir, "/tiles/region.pmtiles")).toBe(`${dir}/region.pmtiles`);
    for (
      const bad of [
        "/tiles/../mod.ts",
        "/tiles/%2e%2e/mod.ts",
        "/tiles/12/654/",
        "/other/12/654/1.mvt",
        "/tiles/foo.txt",
      ]
    ) expect(resolveTilePath(dir, bad), bad).toBeNull();

    const handle = createTilesHandler(dir);
    const full = await handle(new Request("http://127.0.0.1:8500/tiles/12/654/1583.mvt"));
    expect(full.status === 200 && (await full.bytes()).length === 100).toBe(true);
    const part = await handle(
      new Request("http://127.0.0.1:8500/tiles/region.pmtiles", {
        headers: { Range: "bytes=10-19" },
      }),
    );
    expect(part.status === 206 && part.headers.get("content-range") === "bytes 10-19/100")
      .toBe(true);
    expect((await part.bytes()).length).toBe(10);
    expect((await handle(new Request("http://127.0.0.1:8500/tiles/9/1/1.mvt"))).status)
      .toBe(404);
    expect(
      (await handle(
        new Request("http://127.0.0.1:8500/tiles/12/654/1583.mvt", {
          headers: { Range: "bytes=500-600" },
        }),
      )).status,
    ).toBe(416);
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
});

test("region cuts need an identity, run one at a time and keep a bounded number", async () => {
  const dir = await mkdtemp(join(tmpdir(), "qala-regions-"));
  try {
    await writeFile(`${dir}/annarbor.pmtiles`, "kept");
    for (let i = 0; i < MAX_REGIONS; i++) {
      const old = `${dir}/region_10.00_${i}.00.pmtiles`;
      await writeFile(old, "x");
      await utimes(old, 1000 + i, 1000 + i);
    }
    let cuts = 0;
    let finish = () => {};
    const held = new Promise<void>((done) => finish = done);
    const handle = createRegionHandler(dir, async ({ args }) => {
      cuts++;
      await held;
      await writeFile(args![2], "tiles");
      return { code: 0, stdout: new Uint8Array(), stderr: "", timedOut: false, truncated: false, spawnFailed: false };
    }, () => Promise.resolve("planet"));
    const ask = (lat: number, headers: Record<string, string> = {}, method = "GET") =>
      handle(new Request(`http://127.0.0.1:8500/tiles/region?lat=${lat}&lon=-83.7`, {
        method,
        headers: { "tailscale-user-login": "me@example.com", ...headers },
      }));

    const anonymous = new Request("http://127.0.0.1:8500/tiles/region?lat=42.3&lon=-83.7");
    await expect(handle(anonymous)).rejects.toThrow(AuthError);
    expect((await ask(42.3, { "sec-fetch-site": "cross-site" })).status).toBe(403);
    expect((await ask(42.3, {}, "POST")).status).toBe(405);
    expect(cuts).toBe(0);

    const both = [ask(42.3), ask(42.3)];
    while (cuts === 0) await Bun.sleep(1);
    expect((await ask(50)).status).toBe(503);
    finish();
    expect((await Promise.all(both)).map((r) => r.status)).toEqual([200, 200]);
    expect(cuts).toBe(1);
    expect((await ask(50)).status).toBe(200);

    const left = await readdir(dir);
    expect(left.filter((n) => n.startsWith("region_")).length).toBe(MAX_REGIONS);
    expect(left).not.toContain("region_10.00_0.00.pmtiles");
    expect(left).toContain("region_42.30_-83.70.pmtiles");
    expect(left).toContain("annarbor.pmtiles");
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
});

test("router smoke: health, elevation, transcribe, pdf, coach auth, static and loopback bind", async () => {
  const root = await mkdtemp(join(tmpdir(), "qala-mod-"));
  try {
    await mkdir(`${root}/dist`, { recursive: true });
    await writeFile(`${root}/dist/index.html`, "<html>qala</html>");
    const state = createState({
      dataRoot: `${root}/data`,
      distDir: `${root}/dist`,
      tilesDir: `${root}/tiles`,
      demDir: `${root}/dem`,
      llmBaseUrl: "http://127.0.0.1:1",
    });
    const handle = createHandler(state);

    for (const p of ["/health", "/api/health"]) {
      const r = await handle(new Request(`http://127.0.0.1:8500${p}`));
      expect(r.status === 200 && (await r.json() as { ok: boolean }).ok).toBe(true);
    }
    const elev = await handle(new Request("http://127.0.0.1:8500/api/elevation?lat=52.37&lon=4.9"));
    expect(elev.status === 200 && (await elev.json() as { elevationM: null }).elevationM === null)
      .toBe(true);
    expect((await handle(new Request("http://127.0.0.1:8500/api/elevation?lat=x"))).status)
      .toBe(400);
    expect((await handle(new Request("http://127.0.0.1:8500/api/transcribe"))).status).toBe(405);
    expect((await handle(new Request("http://127.0.0.1:8500/api/import/pdf"))).status).toBe(405);
    expect(
      (await handle(
        new Request("http://127.0.0.1:8500/api/coach/ask", { method: "POST", body: "{}" }),
      )).status,
    ).toBe(401);
    expect((await handle(new Request("http://127.0.0.1:8500/plan"))).status).toBe(200);
    expect((await handle(new Request("http://127.0.0.1:8500/assets/gone.js"))).status).toBe(404);
    expect(() => startServer(state.options, { hostname: "0.0.0.0", port: 0 })).toThrow();
  } finally {
    await rm(root, { recursive: true, force: true });
  }
});

test("lspp wasm: singleton, diagnostics (with UTF-16 emoji), fmt and missing build error", async () => {
  const [a, b] = await Promise.all([loadLspp(), loadLspp()]);
  expect(a).toBe(b);

  expect(await diagnostics("# Week 1\n## Day 1\nSquat / 3x5 100lb\n")).toEqual({
    ok: true,
    value: [],
  });
  const broken = await diagnostics("Squat / 3x");
  expect(broken.ok && broken.value.length === 1).toBe(true);
  if (broken.ok) {
    const d = broken.value[0];
    expect([d.line, d.col, d.endLine, d.endCol]).toEqual([1, 10, 1, 11]);
    expect(d.suggestion).toContain("rep count");
  }
  const emojiText = "// 💪 heavy\nSquat / 3x\n";
  const emoji = await diagnostics(emojiText);
  expect(emoji.ok && emoji.value[0].line === 2 && emoji.value[0].from === emojiText.indexOf("3x") + 2)
    .toBe(true);

  expect(await fmt("Squat/3x5   100lb")).toEqual({
    ok: true,
    value: { ok: true, text: "Squat / 3x5 100lb\n", changed: true },
  });
  const cleanFmt = await fmt("# Week 1\n## Day 1\nSquat / 3x5 100lb\n");
  expect(cleanFmt.ok && cleanFmt.value.ok && !cleanFmt.value.changed).toBe(true);
  const badFmt = await fmt("Squat / 3x");
  expect(badFmt.ok && !badFmt.value.ok && badFmt.value.reason === "syntax").toBe(true);

  await expect(loadLsppFrom(new URL("file:///nonexistent-lspp-build/")))
    .rejects.toThrow(LsppUnavailableError);
});
