// Reading a request body (an upload, or a JSON route's text) with a hard size
// cap. The cap is enforced while reading, not from Content-Length, which a
// client can omit or lie about.
//
// An upload comes in two shapes: the file as the raw request body (what the web app
// sends and `curl --data-binary` does), or a multipart form with a `file` part
// (`curl -F file=@clip.wav`).

import {
  createGate,
  createKeyedGate,
  type Gate,
  type KeyedGate,
} from "./exec.ts";
import { userIdFromRequest } from "./auth.ts";

export class UploadError extends Error {
  status: number;
  /** True when the server is saturated, not the request at fault. */
  degraded: boolean;
  constructor(status: number, message: string, degraded = false) {
    super(message);
    this.name = "UploadError";
    this.status = status;
    this.degraded = degraded;
  }
}

export interface Upload {
  bytes: Uint8Array;
  /** The part's or the request's declared type. Informational only. */
  contentType: string;
}

export function uploadErrorResponse(err: unknown): Response | null {
  if (err instanceof UploadError) {
    return Response.json(
      err.degraded
        ? { degraded: true, error: err.message }
        : { error: err.message },
      { status: err.status },
    );
  }
  return null;
}

async function readCapped(
  body: ReadableStream<Uint8Array>,
  maxBytes: number,
  timeoutMs: number,
  idleMs: number,
): Promise<Uint8Array<ArrayBuffer>> {
  const reader = body.getReader();
  const parts: Uint8Array[] = [];
  let total = 0;
  // Two clocks. The total deadline stops a client that trickles bytes from
  // holding a connection (and whatever the caller holds) open indefinitely.
  // The idle clock gives the slot back quickly when nothing arrives at all.
  let timer: ReturnType<typeof setTimeout> | undefined;
  let idleTimer: ReturnType<typeof setTimeout> | undefined;
  const expired = new Promise<never>((_, reject) => {
    timer = setTimeout(
      () => reject(new UploadError(408, "the upload took too long")),
      timeoutMs,
    );
  });
  expired.catch(() => {});
  try {
    for (;;) {
      const idle = new Promise<never>((_, reject) => {
        idleTimer = setTimeout(
          () => reject(new UploadError(408, "the upload stalled")),
          idleMs,
        );
      });
      idle.catch(() => {});
      const { value, done } = await Promise.race([
        reader.read(),
        expired,
        idle,
      ]);
      clearTimeout(idleTimer);
      if (done) break;
      total += value.length;
      if (total > maxBytes) {
        throw new UploadError(
          413,
          `upload is larger than ${describe(maxBytes)}`,
        );
      }
      parts.push(value);
    }
  } catch (err) {
    // Not awaited: a stalled source may never settle its cancel.
    reader.cancel().catch(() => {});
    if (err instanceof UploadError) throw err;
    throw new UploadError(400, "could not read the upload");
  } finally {
    clearTimeout(timer);
    clearTimeout(idleTimer);
  }
  const out = new Uint8Array(total);
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}

function describe(bytes: number): string {
  return bytes >= 1024 * 1024
    ? `${Math.round(bytes / (1024 * 1024))} MB`
    : `${Math.round(bytes / 1024)} KB`;
}

/** Default total time allowed to receive an upload. */
export const DEFAULT_UPLOAD_TIMEOUT_MS = 30_000;
/** Default time allowed between two chunks of an upload. */
export const DEFAULT_UPLOAD_IDLE_MS = 5_000;

export interface ReadOptions {
  /** Total time for the whole body. */
  timeoutMs?: number;
  /** Time allowed with no chunk arriving. */
  idleTimeoutMs?: number;
}

/**
 * The whole body, at most `maxBytes` bytes plus `slack` (multipart framing adds
 * a little to the file itself), or an UploadError: 400 for a Content-Length that
 * is not a number, 413 over the cap, 408 when it does not arrive in time.
 */
async function readBody(
  req: Request,
  maxBytes: number,
  options: ReadOptions,
  slack = 0,
): Promise<Uint8Array<ArrayBuffer>> {
  // Content-Length is only a shortcut for an honest client. The real cap is
  // the bounded read, which also covers chunked bodies with no header.
  const declared = req.headers.get("content-length");
  const bad = declared !== null && !/^\d{1,15}$/.test(declared.trim());
  if (bad || Number(declared) > maxBytes + slack) {
    // Not awaited: a stalled source may never settle its cancel.
    req.body?.cancel().catch(() => {});
    throw bad
      ? new UploadError(400, "invalid Content-Length")
      : new UploadError(413, `upload is larger than ${describe(maxBytes)}`);
  }
  if (req.body === null) return new Uint8Array(0);
  return await readCapped(
    req.body,
    maxBytes + slack,
    options.timeoutMs ?? DEFAULT_UPLOAD_TIMEOUT_MS,
    options.idleTimeoutMs ?? DEFAULT_UPLOAD_IDLE_MS,
  );
}

export type BodyResult =
  | { ok: true; text: string }
  | { ok: false; status: number; error: string };

/** The request body as UTF-8 text, at most `maxBytes` bytes, for the JSON routes. */
export async function readTextCapped(
  req: Request,
  maxBytes: number,
): Promise<BodyResult> {
  try {
    const bytes = await readBody(req, maxBytes, {});
    return { ok: true, text: new TextDecoder().decode(bytes) };
  } catch (err) {
    if (!(err instanceof UploadError)) throw err;
    return { ok: false, status: err.status, error: err.message };
  }
}

/**
 * Read the upload, or throw an UploadError carrying the HTTP status: 413 over
 * the cap, 408 when the body does not finish inside `timeoutMs` or goes quiet
 * for `idleTimeoutMs`.
 */
export async function readUpload(
  req: Request,
  maxBytes: number,
  options: ReadOptions = {},
): Promise<Upload> {
  const contentType = req.headers.get("content-type") ?? "";
  const raw = await readBody(req, maxBytes, options, 1024);
  if (/^multipart\/form-data/i.test(contentType)) {
    let form: FormData;
    try {
      form = await new Response(raw, {
        headers: { "content-type": contentType },
      })
        .formData();
    } catch {
      throw new UploadError(400, "could not read the multipart form");
    }
    for (
    const [name, value] of form.entries() as Iterable<
      [string, FormDataEntryValue]
    >
  ) {
      if (
        typeof value === "string" ||
        (name !== "file" && name !== "audio" && name !== "pdf")
      ) {
        continue;
      }
      if (value.size > maxBytes) {
        throw new UploadError(
          413,
          `upload is larger than ${describe(maxBytes)}`,
        );
      }
      if (value.size === 0) throw new UploadError(400, "the upload is empty");
      return {
        bytes: new Uint8Array(await value.arrayBuffer()),
        contentType: value.type,
      };
    }
    throw new UploadError(400, "the form has no file part");
  }
  if (raw.length > maxBytes) {
    throw new UploadError(413, `upload is larger than ${describe(maxBytes)}`);
  }
  if (raw.length === 0) throw new UploadError(400, "the upload is empty");
  return { bytes: raw, contentType };
}

/**
 * Uploads being received at once, across every upload route. Each holds up to
 * its route's cap in memory, so the total buffered is slots times the larger
 * cap (4 x 10 MB for PDFs). A slot is held only while bytes are arriving.
 */
export const UPLOAD_READ_SLOTS = 4;
export const uploadReadGate: Gate = createGate(UPLOAD_READ_SLOTS);
/** One upload being received per user identity, across every upload route. */
export const uploadIdentityGate: KeyedGate = createKeyedGate(1);

export interface GatedReadOptions extends ReadOptions {
  /** Defaults to the shared read gate. */
  gate?: Gate;
  /** Defaults to the shared per-identity gate. */
  identityGate?: KeyedGate;
}

/**
 * readUpload inside a read slot. A second upload from the same Tailscale
 * identity while one is still arriving is a 429. Requests with no identity
 * header (local use, tests) skip that check and only compete for slots. When
 * every slot is taken the answer is 503 in the degraded shape. Both are freed
 * as soon as the bytes are in (or the read fails or times out), before the
 * caller takes any processing slot.
 */
export async function readUploadGated(
  req: Request,
  maxBytes: number,
  options: GatedReadOptions = {},
): Promise<Upload> {
  const who = userIdFromRequest(req);
  const releaseIdentity = who === null
    ? (() => {})
    : (options.identityGate ?? uploadIdentityGate).tryEnter(who);
  if (releaseIdentity === null) {
    throw new UploadError(
      429,
      "you already have an upload in progress, wait for it to finish",
    );
  }
  const releaseSlot = (options.gate ?? uploadReadGate).tryEnter();
  if (releaseSlot === null) {
    releaseIdentity();
    throw new UploadError(
      503,
      "too many uploads are in progress, try again shortly",
      true,
    );
  }
  try {
    return await readUpload(req, maxBytes, options);
  } finally {
    releaseSlot();
    releaseIdentity();
  }
}
