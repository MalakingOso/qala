// Ground height under a run's track (docs/PLAN.md section 8a); GPS altitude is never used.
// USGS 3DEP 1 arc-second (bare earth, US) first, Copernicus GLO-30 where USGS has no tile.
// A 1-degree tile is downloaded the first time it is needed and kept, so only the tile
// name leaves the machine, never the route.

import { mkdir, readdir, rename, rm, stat } from "node:fs/promises";
import { fromFile } from "geotiff";
import { isCrossSite, requireUser } from "./auth.ts";
import { readTextCapped } from "./upload.ts";

/** About 14 hours of fixes at 1 Hz. */
export const MAX_POINTS = 50_000;
export const MAX_BODY_BYTES = 4 * 1024 * 1024;
/** A run can cross a tile corner; more than that is not a run, and each tile is about 50 MB. */
const MAX_TILES = 4;
const DOWNLOAD_MS = 150_000;
/** Kept tiles, about 2 GB; the oldest go first and are fetched again if needed. */
export const MAX_DEM_TILES = 40;
const TILE_FILE = /^(USGS_1_[ns]\d{2}[ew]\d{3}|Copernicus_DSM_COG_10_[NS]\d{2}_00_[EW]\d{3}_00_DEM)\.tif$/;

export type Point = [lat: number, lon: number];
export type FetchTile = (url: string, init: { signal: AbortSignal }) => Promise<Response>;

const pad = (v: number, width: number) => String(Math.abs(v)).padStart(width, "0");

/** USGS names a tile by its north-west corner, like `USGS_1_n43w084.tif`. */
export function usgsTileName(lat: number, lon: number): string {
  const north = Math.floor(lat) + 1;
  const west = Math.floor(lon);
  return `USGS_1_${north > 0 ? "n" : "s"}${pad(north, 2)}${west < 0 ? "w" : "e"}${pad(west, 3)}.tif`;
}

/** Copernicus names one by its south-west corner, like `Copernicus_DSM_COG_10_N42_00_W084_00_DEM.tif`. */
export function glo30TileName(lat: number, lon: number): string {
  const south = Math.floor(lat);
  const west = Math.floor(lon);
  return `Copernicus_DSM_COG_10_${south >= 0 ? "N" : "S"}${pad(south, 2)}_00_${west >= 0 ? "E" : "W"}${pad(west, 3)}_00_DEM.tif`;
}

const usgsUrl = (name: string) =>
  `https://prd-tnm.s3.amazonaws.com/StagedProducts/Elevation/1/TIFF/current/${name.slice(7, -4)}/${name}`;
const glo30Url = (name: string) =>
  `https://copernicus-dem-30m.s3.amazonaws.com/${name.slice(0, -4)}/${name}`;

/** Download `url` to `path`. False when the source has no tile there; throws when it could not be had. */
async function download(url: string, path: string, fetchTile: FetchTile): Promise<boolean> {
  const res = await fetchTile(url, { signal: AbortSignal.timeout(DOWNLOAD_MS) });
  if (res.status === 404) {
    await res.body?.cancel();
    return false;
  }
  if (!res.ok) throw new Error(`HTTP ${res.status} from ${url}`);
  const part = `${path}.part`;
  try {
    const written = await Bun.write(part, res);
    const declared = res.headers.get("content-length");
    if (declared !== null && Number(declared) !== written) throw new Error(`short download from ${url}`);
    await rename(part, path);
  } catch (err) {
    await rm(part, { force: true });
    throw err;
  }
  return true;
}

/** Remove the oldest tiles past `MAX_DEM_TILES`. A reader that has one open keeps it until it closes. */
async function pruneTiles(dir: string): Promise<void> {
  const names = (await readdir(dir)).filter((n) => TILE_FILE.test(n));
  if (names.length <= MAX_DEM_TILES) return;
  const files = await Promise.all(
    names.map(async (n) => ({ path: `${dir}/${n}`, at: (await stat(`${dir}/${n}`)).mtimeMs })),
  );
  files.sort((a, b) => b.at - a.at);
  for (const { path } of files.slice(MAX_DEM_TILES)) await rm(path, { force: true });
}

/** Heights at `points`, which all lie on this tile, interpolated between cell centres. Null where it has no data. */
async function sampleTile(path: string, points: Point[]): Promise<(number | null)[]> {
  const tiff = await fromFile(path);
  try {
    const image = await tiff.getImage();
    const [originX, originY] = image.getOrigin();
    const [stepX, stepY] = image.getResolution(); // stepY is negative: rows run south
    const width = image.getWidth();
    const height = image.getHeight();
    // GLO-30 puts cell centres on the grid (PixelIsPoint, 2); USGS puts them half a cell in.
    const half = image.getGeoKeys()?.GTRasterTypeGeoKey === 2 ? 0 : 0.5;
    const clamp = (v: number, max: number) => Math.min(Math.max(v, 0), max);
    const at = points.map(([lat, lon]) => ({
      x: clamp((lon - originX) / stepX - half, width - 1),
      y: clamp((lat - originY) / stepY - half, height - 1),
    }));

    // Read only the window the points cover.
    let [left, top, right, bottom] = [width, height, 0, 0];
    for (const { x, y } of at) {
      left = Math.min(left, Math.floor(x));
      top = Math.min(top, Math.floor(y));
      right = Math.max(right, Math.min(Math.floor(x) + 2, width));
      bottom = Math.max(bottom, Math.min(Math.floor(y) + 2, height));
    }
    const [band] = await image.readRasters({ window: [left, top, right, bottom] }) as unknown as ArrayLike<number>[];
    const nodata = image.getGDALNoData();
    const cell = (x: number, y: number) => {
      const v = band[(Math.min(y, height - 1) - top) * (right - left) + Math.min(x, width - 1) - left];
      return Number.isFinite(v) && (nodata === null || v !== Math.fround(nodata)) ? v : null;
    };

    return at.map(({ x, y }) => {
      const [i, j] = [Math.floor(x), Math.floor(y)];
      const [a, b, c, d] = [cell(i, j), cell(i + 1, j), cell(i, j + 1), cell(i + 1, j + 1)];
      if (a === null || b === null || c === null || d === null) return null;
      const [fx, fy] = [x - i, y - j];
      const v = (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy;
      return Math.round(v * 100) / 100;
    });
  } finally {
    tiff.close();
  }
}

function parsePoints(text: string): Point[] | null {
  let points: unknown;
  try {
    points = (JSON.parse(text) as { points?: unknown } | null)?.points;
  } catch {
    return null;
  }
  const valid = (p: unknown) =>
    Array.isArray(p) && p.length === 2 &&
    typeof p[0] === "number" && Math.abs(p[0]) <= 90 &&
    typeof p[1] === "number" && Math.abs(p[1]) <= 180;
  return Array.isArray(points) && points.length <= MAX_POINTS && points.every(valid) ? points as Point[] : null;
}

/**
 * `POST /api/elevation {points: [[lat, lon], ...]}` returns `{ele: [metres | null, ...]}` in the same order.
 * Null means neither source has data there; a tile that could not be fetched or read is a 502, so the caller retries.
 * A request can start a download, so it needs an identity and must not come from another site's page.
 */
export function createElevationHandler(
  demDir: string,
  fetchTile: FetchTile = fetch,
): (req: Request) => Promise<Response> {
  const dir = demDir.replace(/\/+$/, "");
  let queue: Promise<unknown> = Promise.resolve();

  /** The tile file for the cell holding a point, downloading it if need be; null when neither source has one. */
  async function tileFor([lat, lon]: Point): Promise<string | null> {
    const usgs = usgsTileName(lat, lon);
    const glo30 = glo30TileName(lat, lon);
    const cached = async () => {
      for (const name of [usgs, glo30]) {
        if (await Bun.file(`${dir}/${name}`).exists()) return `${dir}/${name}`;
      }
      return null;
    };
    const have = await cached();
    if (have !== null) return have;
    // One download at a time; whoever waited may find the tile already there.
    const job = queue.then(async () => {
      const now = await cached();
      if (now !== null) return now;
      await mkdir(dir, { recursive: true });
      const path = await download(usgsUrl(usgs), `${dir}/${usgs}`, fetchTile)
        ? `${dir}/${usgs}`
        : await download(glo30Url(glo30), `${dir}/${glo30}`, fetchTile)
        ? `${dir}/${glo30}`
        : null;
      if (path !== null) await pruneTiles(dir).catch((err) => console.error("could not prune tiles:", err));
      return path;
    });
    queue = job.catch(() => {});
    return await job;
  }

  return async function handleElevation(req: Request): Promise<Response> {
    if (req.method !== "POST") return Response.json({ error: "method not allowed" }, { status: 405 });
    requireUser(req);
    if (isCrossSite(req)) return Response.json({ error: "cross-site request" }, { status: 403 });
    const body = await readTextCapped(req, MAX_BODY_BYTES);
    if (!body.ok) return Response.json({ error: body.error }, { status: body.status });
    const points = parsePoints(body.text);
    if (points === null) {
      return Response.json({ error: `points must be at most ${MAX_POINTS} [lat, lon] pairs` }, { status: 400 });
    }

    const cells = new Map<string, number[]>();
    points.forEach(([lat, lon], i) => {
      const key = `${Math.floor(lat)},${Math.floor(lon)}`;
      const cell = cells.get(key);
      if (cell) cell.push(i);
      else cells.set(key, [i]);
    });
    if (cells.size > MAX_TILES) return Response.json({ error: "the points span too large an area" }, { status: 400 });

    const ele: (number | null)[] = points.map(() => null);
    try {
      for (const indices of cells.values()) {
        const path = await tileFor(points[indices[0]]);
        if (path === null) continue;
        const heights = await sampleTile(path, indices.map((i) => points[i]));
        indices.forEach((i, k) => ele[i] = heights[k]);
      }
    } catch (err) {
      console.error("elevation failed:", err);
      return Response.json({ error: "could not get heights" }, { status: 502 });
    }
    return Response.json({ ele });
  };
}
