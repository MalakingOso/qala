// Map tile serving (docs/PLAN.md section 8a): self-hosted Protomaps PMTiles for
// the owner's region, plus the unpacked `z/x/y` fallback the phone app
// pre-caches (a service worker cannot cache 206 responses). Full Range
// support, since MapLibre and the PMTiles client fetch by byte range.

import { mkdir, readdir, rename, rm, stat } from "node:fs/promises";
import { requireUser } from "./auth.ts";
import { type CommandRunner, createGate, runCommand } from "./exec.ts";

const PMTILES_TYPE = "application/octet-stream";
const MVT_TYPE = "application/vnd.mapbox-vector-tile";

/** Resolve a tile request path inside `tilesDir`, or null when it escapes. */
export function resolveTilePath(
  tilesDir: string,
  requestPath: string,
): string | null {
  let rel: string;
  try {
    rel = decodeURIComponent(requestPath);
  } catch {
    return null;
  }
  const prefix = "/tiles/";
  if (!rel.startsWith(prefix)) return null;
  const rest = rel.slice(prefix.length);
  if (rest === "" || rest.includes("\0") || rest.includes("\\")) return null;
  const parts = rest.split("/");
  if (parts.includes("") || parts.includes(".") || parts.includes("..")) {
    return null;
  }
  // Allowed shapes: <name>.pmtiles, or <z>/<x>/<y>.mvt (also .pbf).
  const last = parts[parts.length - 1];
  const isArchive = parts.length === 1 && last.endsWith(".pmtiles");
  const isTile = parts.length === 3 &&
    /^\d+$/.test(parts[0]) && /^\d+$/.test(parts[1]) &&
    (last.endsWith(".mvt") || last.endsWith(".pbf"));
  if (!isArchive && !isTile) return null;
  const base = tilesDir.replace(/\/+$/, "");
  return `${base}/${parts.join("/")}`;
}

interface RangeSpec {
  start: number;
  end: number; // inclusive
}

/**
 * Parse a single `bytes=a-b`, `a-` or `-n` range against `size`. Null means
 * serve the whole file: no header, another unit, or syntax we do not
 * understand, which RFC 9110 lets us ignore.
 */
export function parseRange(
  header: string | null,
  size: number,
): RangeSpec | "unsatisfiable" | null {
  if (header === null) return null;
  const m = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!m || (m[1] === "" && m[2] === "")) return null;
  if (m[1] === "") {
    // Suffix range: last n bytes.
    const n = Number(m[2]);
    if (n === 0 || size === 0) return "unsatisfiable";
    return { start: Math.max(0, size - n), end: size - 1 };
  }
  const start = Number(m[1]);
  if (start >= size) return "unsatisfiable";
  const end = m[2] === "" ? size - 1 : Math.min(Number(m[2]), size - 1);
  if (end < start) return null;
  return { start, end };
}

/** Serve GET/HEAD for one tile file with Range support. */
export async function serveTileFile(
  req: Request,
  filePath: string,
): Promise<Response> {
  if (req.method !== "GET" && req.method !== "HEAD") {
    return Response.json({ error: "method not allowed" }, { status: 405 });
  }
  let st;
  try {
    st = await stat(filePath);
  } catch (err) {
    if ((err as { code?: string }).code === "ENOENT") {
      return Response.json({ error: "tile not found" }, { status: 404 });
    }
    throw err;
  }
  if (!st.isFile()) {
    return Response.json({ error: "tile not found" }, { status: 404 });
  }
  const size = st.size;
  const type = filePath.endsWith(".pmtiles") ? PMTILES_TYPE : MVT_TYPE;
  const baseHeaders = { "content-type": type, "accept-ranges": "bytes" };

  const range = parseRange(req.headers.get("range"), size);
  if (range === "unsatisfiable") {
    return Response.json(
      { error: "invalid range" },
      { status: 416, headers: { "content-range": `bytes */${size}` } },
    );
  }
  if (range === null) {
    const headers = new Headers({
      ...baseHeaders,
      "content-length": String(size),
    });
    if (req.method === "HEAD") return new Response(null, { headers });
    return new Response(await Bun.file(filePath).arrayBuffer(), { headers });
  }
  const len = range.end - range.start + 1;
  const headers = new Headers({
    ...baseHeaders,
    "content-length": String(len),
    "content-range": `bytes ${range.start}-${range.end}/${size}`,
  });
  if (req.method === "HEAD") {
    return new Response(null, { status: 206, headers });
  }
  const body = await Bun.file(filePath).slice(range.start, range.end + 1)
    .arrayBuffer();
  return new Response(body, { status: 206, headers });
}

// ---- regions cut on demand ----

/** A region is centred on a 0.05 degree grid point and reaches about 13 km each way, so a run from anywhere in the cell is on it. */
const GRID = 0.05;
const HALF_LAT = 0.12;
const HALF_LON = 0.16;
const BUILDS = "https://build.protomaps.com";
/** Under the phone's read timeout, so it hears the failure instead of giving up first. */
const EXTRACT_MS = 170_000;
/** Cut regions kept on disk, about 6 MB each; past this the oldest go. */
export const MAX_REGIONS = 40;
/** Only names `regionCell` makes, so a hand-placed archive is never removed. */
const REGION_FILE = /^region_-?\d+\.\d\d_-?\d+\.\d\d\.pmtiles$/;

/** The archive name and `min_lon,min_lat,max_lon,max_lat` of the region holding a point. */
export function regionCell(lat: number, lon: number): { name: string; bbox: string } {
  const snap = (v: number) => Math.round(v / GRID) * GRID;
  const [y, x] = [snap(lat), snap(lon)];
  const bbox = [x - HALF_LON, y - HALF_LAT, x + HALF_LON, y + HALF_LAT]
    .map((v) => v.toFixed(2)).join(",");
  return { name: `region_${y.toFixed(2)}_${x.toFixed(2)}.pmtiles`, bbox };
}

/** The newest daily planet build, looking back a week: today's may not be up yet. */
async function newestBuild(): Promise<string | null> {
  for (let back = 0; back < 8; back++) {
    const day = new Date(Date.now() - back * 86_400_000).toISOString().slice(0, 10).replaceAll("-", "");
    const url = `${BUILDS}/${day}.pmtiles`;
    const res = await fetch(url, { method: "HEAD", signal: AbortSignal.timeout(10_000) }).catch(() => null);
    if (res?.ok) return url;
  }
  return null;
}

/** Remove the oldest cut regions past `MAX_REGIONS`. */
async function pruneRegions(dir: string): Promise<void> {
  const names = (await readdir(dir)).filter((n) => REGION_FILE.test(n));
  if (names.length <= MAX_REGIONS) return;
  const files = await Promise.all(
    names.map(async (n) => ({ path: `${dir}/${n}`, at: (await stat(`${dir}/${n}`)).mtimeMs })),
  );
  files.sort((a, b) => b.at - a.at);
  for (const { path } of files.slice(MAX_REGIONS)) await rm(path, { force: true });
}

/**
 * `GET /tiles/region?lat=&lon=`: the region around a point, extracted the first time it is asked for and kept.
 * A request can start a download that fills the disk, so it needs an identity, must not come from another
 * site's page, and only one region is cut at a time.
 */
export function createRegionHandler(
  tilesDir: string,
  run: CommandRunner = runCommand,
  build: () => Promise<string | null> = newestBuild,
): (req: Request) => Promise<Response> {
  const dir = tilesDir.replace(/\/+$/, "");
  const cutting = new Map<string, Promise<boolean>>();
  const gate = createGate(1);

  async function cut(path: string, bbox: string): Promise<boolean> {
    const source = await build();
    if (source === null) return false;
    await mkdir(dir, { recursive: true });
    const part = `${path}.part`;
    const done = await run({
      cmd: `${process.env.HOME}/go/bin/go-pmtiles`,
      args: ["extract", source, part, `--bbox=${bbox}`, "--maxzoom=15"],
      timeoutMs: EXTRACT_MS,
    });
    if (done.code !== 0) {
      console.error("tile extract failed:", done.stderr);
      await rm(part, { force: true });
      return false;
    }
    await rename(part, path);
    await pruneRegions(dir).catch((err) => console.error("could not prune regions:", err));
    return true;
  }

  return async function handleRegion(req: Request): Promise<Response> {
    if (req.method !== "GET" && req.method !== "HEAD") {
      return Response.json({ error: "method not allowed" }, { status: 405 });
    }
    requireUser(req);
    // Browsers send this and the phone does not. The identity header alone would let any page open on the tailnet in.
    const site = req.headers.get("sec-fetch-site");
    if (site !== null && site !== "same-origin" && site !== "none") {
      return Response.json({ error: "cross-site request" }, { status: 403 });
    }
    const query = new URL(req.url).searchParams;
    const lat = Number(query.get("lat") || NaN);
    const lon = Number(query.get("lon") || NaN);
    if (!(Math.abs(lat) <= 85 && Math.abs(lon) <= 180)) {
      return Response.json({ error: "lat and lon are required" }, { status: 400 });
    }
    const { name, bbox } = regionCell(lat, lon);
    const path = `${dir}/${name}`;
    if (!(await Bun.file(path).exists())) {
      let job = cutting.get(name);
      if (!job) {
        const release = gate.tryEnter();
        if (release === null) {
          return Response.json({ error: "another region is being cut" }, { status: 503, headers: { "retry-after": "60" } });
        }
        job = cut(path, bbox).finally(() => {
          cutting.delete(name);
          release();
        });
        cutting.set(name, job);
      }
      if (!(await job)) return Response.json({ error: "could not cut that region" }, { status: 502 });
    }
    return await serveTileFile(req, path);
  };
}

/** Route `/tiles/*` requests to the tile directory. */
export function createTilesHandler(
  tilesDir: string,
): (req: Request) => Promise<Response> {
  const handleRegion = createRegionHandler(tilesDir);
  return async function handleTiles(req: Request): Promise<Response> {
    const url = new URL(req.url);
    if (url.pathname === "/tiles/region") return await handleRegion(req);
    const filePath = resolveTilePath(tilesDir, url.pathname);
    if (filePath === null) {
      return Response.json({ error: "bad tile request" }, { status: 400 });
    }
    return await serveTileFile(req, filePath);
  };
}
