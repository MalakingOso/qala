# Plan: friends-and-family accounts + logins

Status 2026-12-24: planned, not started. Condensed from the 750-line plan of 2026-11-16 (full text in git history); section numbers kept so citations land. Nothing here is built: `server/auth.ts` still reads only the Tailscale header, `deploy/` still holds the Tailscale notes, and no `explore/accounts-logins` branch exists. Settled points are DECISIONS S22 and `docs/adr/0002-friends-family-auth.md`; domain decided 2026-11-13 (D21, S33: intended `qala.fit`, app at `app.qala.fit`, RP ID the registrable domain), and phase 0 starts the day the owner registers it. The owner took accounts and sync out of the Android finish push the same day. Clients are the desktop shell and the native Android app (the web phone PWA and Capacitor shell are gone, S13, A7); how the native app carries a session (cookie or token, passkeys through Credential Manager) is not designed here and the cookie policy needs settling before phase 1. The 2026-10-01 library probes ran on the pre-Bun runtime, so re-run them on Bun before building (phase 0); Bun has `bun:sqlite` and `Bun.password`, which may replace `node:sqlite` and the argon2 package.

## 0. Operator inputs

Collect before phase 0. `VPS_HOST` (SSH/Caddy target), `VPS_SSH` (user + key, operations only), `PUBLIC_DOMAIN` = `app.qala.fit` (Caddy HTTPS name, WebAuthn origin; RP ID is `qala.fit`, so moving the host inside it keeps passkeys and changing the registrable domain breaks them), DNS A/AAAA `PUBLIC_DOMAIN -> VPS_HOST` before Caddy first runs, `OWNER_LOGIN` (first user, lowercase), `SESSION_DAYS` (default 30, sliding, section 3.2), `LOGIN_RL` (10 attempts / 10 min / IP + account, section 3.5).

## 1. Goals, non-goals, settled decisions

Goals: friends and family log in over public HTTPS with password + passkey; invite-only signup, owner-reset recovery, no email, no self-service; one choke point (`requireUser` resolves the session); per-user data isolated (S11); the Coach keeps working with the model absent (degrade gracefully). Non-goals: no open registration, OAuth/social, email/SMS, Tailscale anything, data migration (none exists, S11), iOS or watch work.

Settled (owner, 2026-10-01; DECISIONS S22, ADR 0002): users are friends and family, not on the tailnet; passwords plus passkeys, both (password at signup, passkey enrolled later); invite codes the owner hands out, no open registration; no Tailscale at all, everybody including the owner uses the VPS over public HTTPS and the `Tailscale-User-Login` path is removed; lockout recovery is owner reset only. Recommended shape, not settled: session cookie per 3.2, one Bun process on loopback behind Caddy, Argon2id hashes, single-use expiring invites, passkeys enrolled post-login with password as fallback, owner CLI reset in person, owner is a regular user (first invite redeems to the owner row), `deploy/tailscale-serve.md` retired.

## 2. Architecture

```
browser / native app --HTTPS--> Caddy (:443, PUBLIC_DOMAIN) --HTTP--> 127.0.0.1:8500 Bun (server/mod.ts)
```

One Bun process on the VPS bound to loopback (127.0.0.1:8500); Caddy terminates TLS (automatic HTTPS needs the real domain), owns redirects and HSTS, proxies to loopback, and has no app TLS code beside it. Bun owns session auth on every data route through `requireUser` (`/health` stays open), static files, and `/api/*`. Disk layout: one `auth.sqlite` (users, invites, sessions, credentials) plus per-user stores (4.3) and content-addressed blobs, backed up to callisto (section 8). No tailnet, identity header, or Funnel anywhere.

## 3. Auth design

All endpoints proposed (no `/api/auth/*` exists yet); error shape `{ error }` as in `server/auth.ts` today.

### 3.1 Endpoints

| Method + path | Auth | Success | Errors |
|---|---|---|---|
| POST /api/auth/invite/redeem `{code, login, password}` | no | 201 `{userId}` + session cookie | 400 bad input, 404 unknown code, 410 used/expired |
| POST /api/auth/login/password `{login, password}` | no | 200 `{userId}` + cookie | 401 generic, 429 rate-limited |
| POST /api/auth/logout | yes | 204 + clears cookie | 401 |
| GET /api/auth/me | yes | 200 `{userId, login, passkeys:[{id,name,createdAt}], createdAt}` (no hash) | 401 |
| POST /api/auth/webauthn/register/options `{name?}` | yes | 200 creation options | 401, 429 |
| POST /api/auth/webauthn/register/verify (attestation) | yes | 201 `{credentialId}` | 400, 401, 429 |
| POST /api/auth/webauthn/login/options `{login?}` (empty = discoverable) | no | 200 request options | 429 |
| POST /api/auth/webauthn/login/verify (assertion) | no | 200 `{userId}` + cookie | 401, 429 |
| DELETE /api/auth/webauthn/:id | yes | 204 | 401, 404 not yours |

Every existing data route (`/api/sync`, blobs, `/api/llm/chat`, elevation, tiles, coach, import) gains the session check and returns 401 without one; today only `/api/coach/ask` calls `requireUser`. The notify-only websocket (D22) authenticates by the same cookie at upgrade and is open only in the foreground; data stays on POST /api/sync.

### 3.2 Session cookie

Name `qala_session`, 256-bit random token, stored only as a server-side hash. Flags `HttpOnly; Secure; SameSite=Lax; Path=/` per ADR 0002 (the earlier SameSite=None draft was for the deleted Capacitor cross-site shell; revisit when the native sign-in is designed). Server record `sessions(token_hash, user_id, created_at, expires_at, last_seen_at, ip, user_agent)`, expiry enforced server-side. Lifetime default 30 days, sliding: refresh on use, re-issue the cookie when under 7 days remain; a second device is a separate row. CSRF by double-submit: login/redeem also set a readable `qala_csrf` cookie (Secure, not HttpOnly), every POST/DELETE carries it as `X-CSRF-Token`, mismatch is 403, no server store needed. Logout deletes the row and clears the cookie (`Max-Age=0`).

### 3.3 Password hashing

Argon2id. Library `argon2` pinned (0.44.0 probed 2026-10-01 on the pre-Bun runtime: hash + verify true, PHC string out; re-probe on Bun, `Bun.password` may replace it). Params explicit, above the OWASP floor: memory 65536 KiB, iterations 3, parallelism 4 (params live in the PHC string, so a later bump keeps old hashes valid). No pepper in v1. Policy: 12+ chars, no composition rules, max 256. Login failures never distinguish unknown login from wrong password.

### 3.4 WebAuthn

Library `@simplewebauthn/server` v13 pinned (13.3.0 probed; re-pin and re-probe on Bun; `@simplewebauthn/browser` on the client). RP ID `qala.fit` (registrable domain, one-way door: changing it invalidates every passkey), origin `https://app.qala.fit` exactly; the apex also resolves to the VPS and serves `/.well-known/assetlinks.json` (D21). Registration (authed, Settings): options, `navigator.credentials.create()`, verify; persist `{credentialId, publicKeyCOSE, counter, transports, name}`; `residentKey: preferred`, `userVerification: preferred`, `attestation: none`, timeout 60 s. Login: options (with a login, `allowCredentials` from stored ids; without, discoverable), `credentials.get()`, verify, session cookie; counter regression is 401 and flags the credential. Password stays as fallback always; deleting the last passkey leaves password login intact. V1 scope is the browser PWA; the native app's Credential Manager path is a later phase under the same RP ID.

### 3.5 Rate limits

Server-side in-memory buckets (one Bun process; a restart resets budgets, acceptable). Password login and WebAuthn verify: 10 fails / 10 min per IP and per account, then 429. Invite redeem: 20 / hour per IP. WebAuthn options: 30 / 10 min per IP. Sync and blobs: no extra limit in v1 beyond auth. 429 body `{error, retryAfterMs}`; log IP, login and route on 401/429, never passwords or tokens.

## 4. Storage

### 4.1 SQLite driver

One long-lived handle per DB file, synchronous, no pool at this write volume. Probe verdicts to re-confirm on Bun in phase 0: `node:sqlite` CRUD + WAL verified, `PRAGMA foreign_keys=ON` on every open, `db.backup()` absent so snapshots use `VACUUM INTO` (verified against a WAL DB; section 8 builds on it), and `bun:sqlite` is the likely replacement. Remaining gate: kill -9 mid-write, reopen, `PRAGMA integrity_check` clean.

### 4.2 Auth schema

One file, `data/auth.sqlite`. `users(id uuid, login unique, password_hash, created_at, is_owner)`. `invites(code = sha256 hex of the 128-bit code, prefix = first 6 chars for owner lookup, created_at, expires_at, redeemed_by, redeemed_at, label)`. `sessions(token_hash, user_id FK cascade, created_at, expires_at, last_seen_at, ip, user_agent)` plus an index on `user_id`. `webauthn_credentials(id base64url, user_id FK cascade, name, public_key COSE bytes, counter, transports JSON, created_at, last_used_at)` plus an index on `user_id`. Full DDL was in the uncondensed plan (git history).

### 4.3 Per-user S11 data layout

Today `data/users/<login>.json` plus chunks; S11 replaces it, and no data exists to migrate. Proposed: `data/users/<userId>.sqlite` per user (id, not login, so renames are free) holding record rows `(record_id, type, deleted)`, field rows `(record_id, field, hlc_wall, hlc_counter, hlc_node, value_json, seq)`, a `cursors(seq)` counter, and blob refcounts; blobs at `data/blobs/<sha256>` (rust-core section 5). The per-field row shape is settled (D22); column types and indexes settle in A3. Auth tables stay in the separate `auth.sqlite`; sync files never hold hashes or tokens; `requireUser` maps session to userId to path, so the URL never carries a user id. Test: session A cannot read user B's file.

### 4.4 Secrets

No secrets in the repo or a checked-in `.env`. VPS secrets in `/etc/qala/env` (root-only, 600), nothing required in v1 (no pepper, no mail keys). Invite codes are shown once, stored only as sha256 plus the 6-char prefix. Password hashes are never logged, returned (`GET /me` excludes them), or backed up off-VPS unencrypted (section 8 encrypts). File modes stay defense in depth: `auth.sqlite` 600, backups root-only on callisto.

## 5. Invite and owner-reset CLI

A new `server/cli.ts` over SSH; flag names are the contract, codes and one-time passwords print once to stdout and are never written to disk. Verbs: `invite-create --label X --days 14` (prints the code once), `invite-list` (prefixes only), `invite-revoke --code`, `user-reset --login` (one-time password, clears passkeys, revokes all sessions; in person only, the only recovery path), `user-clear-passkeys --login`, `user-revoke-sessions --login`, `user-delete --login --yes-i-know` (auth row and the user's sqlite go, blobs kept). Redeem creates the user row and an empty per-user store, sets the initial password, and logs the user in (201 + cookie).

## 6. Screens

Smallest set over the existing shells: `#/login` (password plus passkey button, link to signup), `#/signup?code=` (redeem), an auth gate (unauthed desktop visit redirects to `#/login?next=`, authed visit to login redirects back), Settings sections for Passkeys (list, enroll, delete per key), Password (change, with the fallback note), Sessions (list devices, revoke one or others), and Account (login name, reset instructions, logout). An expired session redirects to login with a signed-out notice and no data loss (the offline queue survives). The native app's sign-in screens are designed with its session path, not here.

## 7. VPS deploy and hardening

Layout: `/srv/qala/` git checkout, `data/` holds `auth.sqlite` + `users/` + `blobs/` (mode 700, `qala:qala`), `/etc/qala/env` (600, root), `/etc/caddy/Caddyfile`, `/etc/systemd/system/qala.service`. Caddy: one block for `PUBLIC_DOMAIN` (gzip; HSTS `max-age=63072000; includeSubDomains`, `nosniff`, `strict-origin-when-cross-origin`, `X-Frame-Options DENY`, CSP `frame-ancestors 'none'`; `/health` and `/` reverse-proxied to 127.0.0.1:8500; file log rolling at 100mb x5) plus the apex block from D21 serving `/.well-known/assetlinks.json` and redirecting the rest. systemd unit extends `deploy/qala.service`: runs as user `qala` from `/srv/qala`, Bun exec, `PORT=8500 HOST=127.0.0.1`, `EnvironmentFile=-/etc/qala/env`, restart on failure, hardening `NoNewPrivileges`, `PrivateTmp`, `ProtectSystem=strict`, `ReadWritePaths=/srv/qala/data /tmp`, `LimitNOFILE=4096` (verify each flag on the distro before ship). Deploy: install Bun + Caddy, create the `qala` user, clone, build, enable the unit, install the Caddyfile, reload Caddy, `curl https://PUBLIC_DOMAIN/health`. Checklist before the first invite: firewall allows 22/80/443 only (8500 denied from outside), SSH keys only with fail2ban, auto security updates on, `data/` 700 and `auth.sqlite` 600, valid TLS with HSTS present, Bun actually on loopback (`ss -tlnp`), `/health` public and no other unauthed data route, rate limits live (11th bad login is 429), backups running (section 8), log rotation live with 401/429 lines kept 90 days and no secrets in any log.

## 8. Backup and restore

What: `auth.sqlite`, `data/users/*.sqlite`, `data/blobs/`. On the VPS a systemd timer snapshots each DB with `VACUUM INTO` into a staging dir (read-consistent under WAL; never rsync live `-wal` files) and copies blobs as-is; callisto pulls the staging dir by rsync, keeps 7 daily hardlink rotations, spot-checks `PRAGMA integrity_check`, then encrypts the dated snapshot with age to the owner's public key (the private key never reaches the VPS; plaintext pruned after 2 days, since the backups hold password hashes). Restore is a downtime window: stop the unit, rsync the decrypted snapshot back, start, `curl` health. Test a restore quarterly (DBs open, row counts match). Point-in-time granularity stays daily in v1. Script text was in the uncondensed plan (git history).

## 9. Coach model reachability

Decided 2026-11-13 (D23, S34): the models stay on callisto (the home computer) and the VPS reaches them over an outbound reverse tunnel run by a systemd unit there, pointing `LLM_GATEWAY_URL` and the transcribe/PDF settings at its VPS-local ports; per-user caps are one LLM request in flight plus a per-minute limit, numbers set at build. When callisto or the link is down, `/api/llm/chat` keeps today's degrade contract (502 `{degraded:true}`, no client rewrite, Coach shows its resting state). CPU inference on the VPS was rejected for v1 (no sizing or latency evidence; revisit only with a named SKU and a first-token gate). Scale-up is the Elixir model gateway (ROADMAP Tooling) when queue waits, a second host, or concurrent streaming demands it; a hosted API behind it is the last step.

## 10. Migration and retirement

No data migrates. In order, each step keeping the tree green: (1) `server/auth.ts`: delete the identity-header and Capacitor paths, `requireUser` resolves the session cookie instead, keep `normalizeLogin`, `requireDocOwnership`, `authErrorResponse`. (2) Drop the refuse-non-loopback assert as an auth boundary (loopback stays a deploy fact behind Caddy, not a `throw`), and fix the "Tailscale serves this port" comments. (3) `server/mod.ts`: every data route gains `requireUser`, `/health` stays open. (4) `server/ws.ts`: cookie at upgrade as the notify-only channel, or delete it with the S11 sync replacement, never both. (5) Delete `deploy/tailscale-serve.md`, add `deploy/caddy.md` (section 7 plus DNS steps). (6) Rewrite `deploy/qala.service` per 7. (7) Convert header tests to cookie cases; grep gate: `tailscale-user-login` nowhere except ADR history and this plan. (8) Docs sweep: every "Tailscale identity through requireUser" sentence (PLAN, DECISIONS S3, rust-core 4-5, android-native) becomes session-cookie wording; ADR 0002 stays as history.

## 11. Tests

All inside `bun run test`, no new runner. Bun tests in `server/`: redeem happy path (201, cookie, user row, empty store), twice-used code 410, unknown 404, expired 410; password login ok / wrong / unknown (identical 401 body); logout (204, row gone); `GET /me` authed (200, no hash) and unauthed (401); expired and tampered sessions 401, sliding re-issue under 7 days, revoke-all kills every row; session A cannot touch user B's sync or blobs (401/404), deleting another user's passkey is 404; 11th bad login per IP and per account is 429 with `retryAfterMs`, redeem flood 429; WebAuthn register/verify and login/verify happy paths from fixture vectors, counter regression 401, deleting the last key leaves password login working; every data route without a cookie 401, `/health` 200; CLI verbs round-trip (`user-reset` OTP works once, sessions revoked, passkeys cleared); the 4.1 driver probe as a checked-in test. Device gates on the public domain: desktop Chrome signup to passkey login to password change to session revoke with two devices listed; Android Chrome installed PWA same loop plus the offline queue surviving an expired-session redirect; iOS Safari home-screen PWA password login with passkey outcome recorded as supported or not (no fail either way).

## 12. Phased rollout

Phase 0, inputs and probes (no behavior change): section 0 collected, DNS resolving, 4.1 probes re-run on the VPS (`bun:sqlite`, argon2, WebAuthn import) with versions pinned, kill -9 gate. Gate: probe script and pins committed, tests green. Phase 1, auth core on callisto: schema, section 3 endpoints, session `requireUser`, rate limits, section 5 CLI. Gate: section 11 Bun tests pass, no header auth in new paths. Phase 2, lockdown and retirement: section 10 steps 1-4 and 7. Gate: unauthed sweep green (data routes 401, `/health` 200), grep gate clean. Phase 3, screens: section 6. Gate: desktop and Android PWA loops against a local stub domain (RP ID stub exception documented). Phase 4, VPS deploy: section 7 and 8 live, restore drilled once for real. Gate: section 7 checklist complete. Phase 5, bootstrap: owner redeems, enrolls a passkey, hands out one invite, second user redeems on their own device, owner reset drilled. Gate: two users, two devices each, sessions isolated. Phase 6, docs and retirement: section 10 steps 5, 6, 8 plus the degraded-state copy. Gate: `tailscale` grep returns only ADR history, auth sentences updated everywhere, tests green.

## 13. Open questions

Nothing open. Closed by the 2026-10-01 probe round (pre-Bun, re-confirm in phase 0): U1 argon2id m=65536 t=3 p=4 in PHC strings; U2 SimpleWebAuthn v13, `userVerification: preferred`, 60 s timeouts, attestation none, browser PWA only in v1; U3 `node:sqlite` with WAL and foreign keys, `db.backup()` absent so `VACUUM INTO`; U4 30-day sliding sessions; U5 rate budgets as in 3.5; U8 `VACUUM INTO` snapshot plus rsync pull plus age-encrypted 7-daily rotation; U10 double-submit CSRF, frame and content headers, invite codes hashed at rest, log retention without secrets. Decided 2026-11-13: U6 the domain (D21, S33; phase 0 starts at registration, everything else can proceed against a stub); U7 sync and blob shape (D22; this plan constrains only the auth mapping in 4.3); U9 coach hosting (D23, S34; tunnel and caps owed, tracked in ROADMAP Owner decisions and section 9).
