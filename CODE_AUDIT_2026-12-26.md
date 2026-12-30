# ModernOverlayInfo — Professional Code Audit

Date: 2026-12-26 · Version audited: v1.8.3-beta source · Mode: read-only (no code changed, no APK built)

Scope: correctness, lifecycle, threading/races, memory/resources, battery/background, overlay windows, root/Shizuku shell safety, lyrics network/cache/privacy/keys, notification/QS, persistence/migration/export, accessibility/UI, tests, dead code, duplication, fragile parsing, exception swallowing, security.

Size: ~18,877 lines Java in 35 files. Largest: `MainActivity.java` 5,586 · `Lyrics.java` 3,324 · `OverlayService.java` 1,691 · `Precise.java` 1,545 · `Store.java` 873. Tests: one JVM file `tests/DebugTests.java` 1,569 lines.

Severity: P1 = fix first (battery/stability/data/privacy), P2 = should fix, P3 = quality/hardening. "Proven" = verified in code; "Risk" = depends on platform/distribution.

---

## Executive summary

No critical remote-exploitable hole was found. Exported surface is small, PendingIntents are immutable, shell scripts are fixed, endpoints are HTTPS, no hardcoded API keys, no WebView/cleartext.

The real problems are architectural debt from rapid feature growth:

1. **Battery/main-thread cost** — prefs `getAll()` copies on every getter, precise `su`/Shizuku fetch every 3s, lyrics fast loop re-querying media sessions several times per frame, whole-prefs writes with a large lyrics cache inside.
2. **Race-prone singletons** — duplicate tick loops, concurrent `su`, Shizuku bind race, unsynchronized cache read-modify-write, unbounded lyric fetch threads with no overall deadline.
3. **Data/privacy** — `allowBackup=true` backs up plaintext API keys + listening/battery history; import is non-atomic and can silently re-enable privileged features; export can falsely report success.
4. **Maintainability** — two god classes (5.6k + 3.3k lines), 159 catch blocks (94 `ignored`), dead code shipping without R8, persistence/import/UI effectively untested, zero accessibility descriptions.

Fix order recommended at the end.

---

## P1 — Fix first

### 1. Duplicate/zombie overlay tick loops (Proven race)
- Evidence: `OverlayService.java:24` non-volatile `instance`; `:74-79` `refreshNow()` does `removeCallbacks(tickLoop); post(tickLoop)` from any thread; `Lyrics.java:1707,1729` fetch thread calls it directly; `OverlayService.java:1259-1260` running tick unconditionally reschedules itself in `finally`.
- Impact: fetch completing during a tick leaves two permanent tick chains → multiplied battery/CPU/window work; repeated races add more. Same race after `onDestroy` can re-add windows/notifications into a destroyed service. This class of bug plausibly contributes to overlay flashing/instability.
- Fix: single main-thread "request tick" runnable guarded by `tickQueued/tickRunning/destroyed`; volatile instance re-checked on main thread.

### 2. `SharedPreferences.getAll()` copy on every getter + whole-file writes (Proven perf/IO)
- Evidence: `Store.java:359,372,383,394` every `getBool/getStr/getInt/getLong` copies the entire prefs map. Called dozens of times per tick and up to ~30fps in lyrics loop. `Sessions.java:245-256` `commit()` on main-thread tick; `OverlayService.java:1332-1344` screen-on prefs write nearly every tick. Lyrics cache (50 songs) lives in same prefs file (`Lyrics.java:1017,1132`), so each `apply()` can rewrite a large XML.
- Impact: allocation/GC, disk IO, flash wear, jank, battery — directly against the minimal-background requirement; worsens as cache/history grow.
- Fix: typed getters with try/catch (keep wrong-type guard without `getAll()`), or snapshot invalidated by change listener. Split lyrics cache/history into separate files. Batch session/screen-on persistence to 30–60s + transitions; `apply()` instead of `commit()` except grant/migration.

### 3. Precise labels spawn `su`/Shizuku shell every 3s (Proven battery cost)
- Evidence: `Metrics.java:177-178` ensure interval `max(3000, mode.intervalMs)`; `Precise.java:329,431` 3s throttle; `RootHelper.java:221-228` new `su -c` process per fetch; FPS mask runs `dumpsys activity` + `dumpsys gfxinfo framestats` (`ShellService.java:198-203`); charger mask `dumpsys battery` (`ShellService.java:189-193`).
- Impact: continuous process creation/sysfs/dumpsys whenever PD/charger/FPS/temp/GPU label visible; likely major background drain and status-bar churn.
- Fix: per-category cadence (charger/thermal 5–10s, FPS only Gaming/foreground game, GPU 2–5s), one coalesced ensure per tick, skip labels hidden by visibility conditions.

### 4. Lyrics fast loop re-queries media sessions per frame (Proven)
- Evidence: `OverlayService.java:1267-1303` calls `currentLine()`, `richKey()`, `currentRich()`; `Lyrics.java:1574-1665` those re-call `currentLine()/nowPlaying()/displayLines()`; `Lyrics.java:1138-1159` each `nowPlaying()` = `Settings.Secure` read + `getActiveSessions()` IPC + metadata. Interval 33–60ms (`Lyrics.java:1670-1676`). No `MediaController.Callback`/session listener anywhere; any app's notification wakes overlay (`LyricsListenerService.java:41-48`).
- Impact: multiple IPC/provider queries per frame on UI thread → jank/CPU/battery while lyrics animate.
- Fix: one `Song` snapshot per frame passed through line/rich/key; cache controller + notification-access, invalidate via callbacks; filter listener callbacks to media/visible-label.

### 5. No overall lyric fetch deadline; unbounded threads (Proven)
- Evidence: `Lyrics.java:2907-2930` read timeout is per-read (slow-drip hangs forever), no `disconnect()`, status ignored; `fetchAll` (`:2389-2488`) sequential ~18 providers × variants, no deadline (only notification-cycle has one, checked only between providers); `fetchAsync` (`:1700-1731`) dedups one key only — rapid skipping spawns unbounded `new Thread`s, each full chain; manual/test/apply threads uncoalesced, callbacks capture Activity views.
- Impact: lyrics stuck fetching whole song, battery/data burn, rate-limit bans, metadata still sent after skip/master-OFF.
- Fix: bounded executor (1–2 threads), generation/cancellation token per song, 20–30s deadline threaded into HTTP read loop, cancel superseded, coalesce manual/test/apply.

### 6. Backup leaks plaintext API keys + history (Proven config, Risk impact)
- Evidence: `AndroidManifest.xml:24` `allowBackup="true"`, no `dataExtractionRules`/`fullBackupContent` in `res/`; keys plaintext `lyrics_key_*` (`Lyrics.java:227-242`) in same prefs as cache/overrides/session/daily history; `debug.log` in filesDir (`DebugLog.java:241-242`). Export correctly excludes keys — backup does not. UI promises "Keys stay on this phone" (`MainActivity.java:3980,4299`).
- Impact: cloud backup/device transfer copies keys + listening/battery history + root grant state off-device; restored root state can appear granted on a new phone.
- Fix: backup rules excluding prefs file + `debug.log` (per-file granularity), or keys in separate excluded file / Keystore-backed storage; re-validate root after restore; fix UI wording.

### 7. Signing key + password in source tree (Proven config, Risk by distribution)
- Evidence: `build.sh:43-45` signs with `debug.keystore`, alias/passwords literally `androiddebugkey`/`android`; keystore in project root.
- Impact: anyone obtaining tree can build same-certificate APK accepted as update. Safe only while tree/keystore never shared (stated practice — verify every share).
- Fix: keep keystore out of shared zips/repos, or private release keystore outside tree with env password; document debug lineage cannot rotate without reinstall.

---

## P2 — Should fix

### 8. Import non-atomic, unbounded, can enable privileged features (Proven)
- `Store.java:742-864`: no `app`/version-upper-bound check; unbounded mode count/name lengths (1MB UI cap still allows thousands); duplicate IDs persisted before in-memory dedupe; X/Y only clamped `>=0` (overlay can be placed permanently off-screen); `current_mode` unvalidated. Modes saved (`:754-756`) before rest applied — mid-failure = half-import. Allowlist includes `overlay_on/start_boot/root_enabled/shizuku_enabled/debug_log_enabled` (`:763-764`) and preserves local root grant (`:797-808`): importing another person's file can re-enable root-precise + boot overlay behind a generic confirm.
- Fix: validate detached (version range, caps, dedupe, clamp to display, current_mode exists), apply in one commit, strip/separately confirm privileged keys, pre-import snapshot/undo.

### 9. Export false success; overrides not exported (Proven)
- `Store.java:738` catch returns `"{}"`; caller writes + toasts success (`MainActivity.java:5548-5551`). `lyrics_overrides` in neither allowlist — restore silently loses manual song corrections.
- Fix: fail loudly; add overrides to export/import with disclosure, or warn excluded.

### 10. Corruption recovery destroys data; type guards bypassed (Proven)
- Corrupt modes/colours/anims/visibility/daily/cache → reset + overwrite, no quarantine (`Store.java:316-318,407-418,469-481,573-585`; `Sessions.java:83-88`; `Lyrics.java:1030-1033`). Type-safe getters bypassed by direct typed reads in many files (Store/Metrics/Precise/RootHelper/DebugLog/Lyrics) → wrong-typed pref can crash startup, the exact v1.6.9 failure. Migration flags persisted before data (`Store.java:243-244,293-296`) with swallowed save failure.
- Fix: quarantine raw corrupt value with timestamp; route all reads through safe getters; flag+data in one `commit()`.

### 11. Cache/memo races and stale-state traps (Proven)
- Unsynchronized read-whole-JSON→modify→apply for cache/negative/overrides (`Lyrics.java:997-1135,1750-1792,2059-2064`) with unbounded writers → lost entries, resurrected clears. Memoized candidate lists shared/mutated: tier siblings inherit wrong provider/tier (`Lyrics.java:2618-2631,2743-2790`), persisted into overrides/exclusions. Fingerprint excludes key presence → adding API key doesn't refetch failed song; `clearCache` doesn't clear memo → cleared lyrics/misses re-served; memo unbounded, retains session lyrics in RAM beyond TTL.
- Fix: one lock/executor for RMW; immutable memo copies stamped per tier; key-presence in fingerprint; clear negative+memo on key save/cache clear; bound memo.

### 12. HTTP status ignored; transient failures negative-cached (Proven)
- `Lyrics.java:2917-2930` returns error body for any status; 401/403/429/5xx indistinguishable from not-found; Musixmatch in-body status unchecked; some families abort on one HTML error page without trying next variant. Total failure (offline/429) → 10-min negative cache blocks retry.
- Fix: surface status/Retry-After; key-rejected UI state; transient = short/no negative cache + backoff; uniform per-query try; log status in attempts.

### 13. Foreground-service contract risks (Risk, Android 12–15)
- Lyric actions `PendingIntent.getService` (`OverlayService.java:1621-1626`) handled before `startForeground()` (`:119-135`) → possible non-foreground sticky zombie. `stopSelf()` before `startForeground()` (`:146,148-155`) after `startForegroundService` risks `ForegroundServiceDidNotStartInTimeException`.
- Fix: `startForeground()` first always, then decide stop; `getForegroundService()` for lyric actions.

### 14. Shizuku/root single-flight absent (Proven races)
- Shizuku: late connect fetches after timeout, `fetchNow` doesn't set `fetching`, disconnect clears flag while transact runs, no `unbindUserService` ever (`Precise.java:104-142,444-478`) — shell-uid service stays bound when OFF. Root: auto-check/request/periodic fetch concurrent, `checking` boolean cleared by first finisher, unsynchronized grant record RMW (`RootHelper.java:28,110-205`) — "root access lost" bug class.
- Fix: generation-checked single-flight state machines; unbind on OFF/destroy; one root executor/lock; serialize record.

### 15. Charge-only/alert gating inconsistent (Proven)
- `MainActivity.java:452-460` starts charge-only for notification OR alerts; tile/receivers/other paths check only `charging_notification` (`MainActivity.java:899-903`, `OverlayTileService.java:16-20`, `Receivers.java:13-25`) → alerts silently don't run after boot/plug/tile-off. Conversely charge-only doesn't stop when notification turned OFF until unplug (`OverlayService.java:1384`).
- Fix: one shared `shouldRunChargeOnly()` predicate everywhere, re-evaluated per tick.

### 16. QS tile / overlay-permission desync (Proven)
- Tile ON without permission flips state + shows ACTIVE, opens nothing (`OverlayTileService.java:13-31`); start failures swallowed (`OverlayService.java:52-58`). Permission revoked while running: tick doesn't recheck, keeps attempting addView + error logging, notification still "Overlay on". No `requestListeningState` for overlay tile → stale QS state.
- Fix: permission flow from tile without flipping state; recheck `canDrawOverlays()` in tick; request tile refresh after app-side changes.

### 17. Privacy breadth (Proven)
- Song metadata sent sequentially to ~7+ providers (18 enabled by default), continuing while fallback held; manual search to every family; Test sends current song or "Imagine" on user quota. Google fallback sends entire lyric text in GET to unofficial `translate.googleapis.com/translate_a/single?client=gtx` (`Lyrics.java:2540-2542`) — also URL-length failures. Attempts with song titles persisted in default-ON debug log; diagnostics copy exposes raw metadata/package; lyric notification no `setVisibility` → lock-screen exposure per defaults. Master-ON read failure defaults ON (`Lyrics.java:169`).
- Fix: disclose fan-out; stop when good-enough held or opt-in best-tier; warn/drop unofficial translate; redact titles from persisted log; notification visibility private/secret; default master OFF on error.

### 18. Best-candidate-only + Bini override corruption (Proven)
- Search families try only candidate #1; empty lyric fetch fails provider instead of #2 (`Lyrics.java:2682-2704,3112-3156`). Bini inline lyrics stored as override `ref`, then `safe()` collapses newlines (`LyricMatch.java:584-601`) → broken override after restart/cache expiry.
- Fix: iterate top-N; never persist lyric bodies as refs.

### 19. Accessibility absent (Proven)
- Zero `setContentDescription` app-wide; icon/tab/drag/stepper controls unnamed for TalkBack; reorder drag-only; `ToggleView` 44×26dp plain View without checked semantics (`Theme.java:136-157`); pill/small buttons ≈29–32dp < 48dp minimum; 69 single-line truncations; canvas dp text ignores font scale. Contrast mostly good (FAINT on PANEL2 4.0:1 only sub-4.5).
- Fix: descriptions, toggle semantics + 48dp hit area (visual can stay small), min button height, accessible move actions.

### 20. Tests don't execute persistence/UI (Proven gap)
- No `importJson/exportJson/loadModes/saveModes/resetAll/Mode.fromJson` calls in tests; org.json JVM stub acknowledged (`tests/DebugTests.java:736,1243-1244`) → whole Store JSON path untested. 32 source-text `contains()` assertions pass even if wiring dead. No instrumentation/Robolectric for MainActivity/OverlayService/manifest/backup/a11y.
- Fix: real org.json jar or Robolectric; round-trip + old-version fixtures + corrupt/wrong-type/duplicate/oversized cases.

---

## P3 — Quality / hardening

21. **God classes / duplication:** MainActivity 5,586 + Lyrics 3,324 lines; export/import allowlists hand-duplicated ~70 keys each (already diverged — cause of finding 9); three near-identical label-JSON blocks (`Store.java:407-636`). Split by feature; single settings-key table driving export/import.
22. **Dead code ships (no R8):** Theme Ring/Bars/HeroRing/PowerGraph views never instantiated (`Theme.java:211-702`); many dead methods (Store/Sessions/OverlayService/Lyrics `onUpdate` never assigned, `stripTags`, etc.); `build.sh` no minify/shrink. Delete + enable R8 for release.
23. **Exception swallowing:** 159 catch, 94 `ignored`, 66 `catch(Throwable)`, 83 empty. No TODO/printStackTrace/Log — good. But import/export/save/cache failures silent or generic, no DebugLog entry. Log category+exception class for user-facing ops.
24. **Parser fragility:** TTML double-quote attrs only, `dur` ignored, numeric entities undecoded, x-bg leaks to plain; LRC repeated-timestamp word times wrong, hour format misparses; YRC/QRC/KRC unbounded `parseLong` kills whole result; KuGou KRC parsed as LRC (dead path); companion alignment O(n·m) can misalign; translate newline-count assumption; 900k truncation cached as complete; charset hardcoded UTF-8. Cap ingest sizes/counts, guard parses, fail on truncation.
25. **Arbitrary-URL fetch:** Bini `lyricsUrl` fetched as-is (`Lyrics.java:3136-3139,2878-2880`), no HTTPS/host allowlist, persisted in overrides. Musixmatch key in query string; keyed redirects not disabled. Allowlist HTTPS hosts, strip key headers cross-host.
26. **Deep diagnostics truncation:** adapter section last after many timeouts, 220k cap, partial marked OK (`ShellService.java:216-254`, `Precise.java:929-931`); watchdog kills only su/sh PID, grandchildren may survive. Move adapter earlier, report partial, kill process tree.
27. **Overlay geometry recorded applied on failure** (`OverlayService.java:578-596`) → never retried; no config-change relayout; Y unbounded below. Mark applied only on success; clamp to display.
28. **Notification dedupe side effect** before notify succeeds + throttle without retry (`OverlayService.java:1592,1682-1689`) → stale text. Set dedupe after success; schedule throttled retry.
29. **Reset incomplete:** prefs only; debug log, lyric/precise statics, Theme accent, running service keep old state (`Store.java:867-872`). Clear all or rename with disclosure.
30. **Multiple Store instances / static state:** ≥9 `new Store`, each caching modes — stale instance can overwrite edits; ~25 non-volatile Precise statics from fetch threads; Battery statics unsynchronized; DebugLog flush thread-per-flush no file lock, unbounded unsanitized load. Single shared Store; guard/document confinement; serialize log writes, cap+sanitize load.
31. **Shell defense-in-depth:** `ShellService.onTransact` no calling-UID check, destroy exits before interface enforcement (`ShellService.java:34-38`); bare `su` from PATH first; grant accepts `uid=0` substring anywhere. Verify UID, absolute su paths, parse ID section only. Baseline otherwise good: fixed scripts, validated thermal zones, quoted FPS package.
32. **Minor:** User-Agent still `1.7.5` in v1.8.3 (`Lyrics.java:2912`); key dialog pre-fills existing key, no FLAG_SECURE (`MainActivity.java:4290-4311`); auto-mode `queryUsageStats` main-thread every 3s even when unneeded; debug log default ON with full-file rewrites.

---

## What's already done well

- Minimal exported surface; QS/listener permission-gated; receivers not exported; Shizuku provider standard.
- Immutable PendingIntents; HTTPS only; no custom TLS; no hardcoded keys; export/import allowlists exclude keys/grant.
- Fixed shell scripts, mask bit-limiting, thermal-zone regex, FPS package quoting.
- HTTP timeouts + 900k cap; lyric master-OFF gating at most entry points; cache TTL + auto-delete; matcher scoring/diagnostics unusually thorough for a personal app.
- No TODO/FIXME/printStackTrace/Log spam; sp text; good contrast; nav-state persistence.

## Recommended fix order

1. Tick single-flight (1) + prefs getters/writes (2) + precise cadence (3) + lyrics snapshot loop (4) — biggest battery/stability win.
2. Lyric executor/deadline/cancellation (5) + cache/memo locking (11) + HTTP status (12).
3. Backup rules (6) + import validation/atomicity (8) + export honesty (9) + corruption quarantine (10).
4. FGS contract (13), Shizuku/root single-flight (14), charge-only predicate (15), QS/permission sync (16).
5. Privacy disclosure/redaction (17), candidate iteration (18).
6. Persistence tests (20), accessibility (19), dead-code/R8, god-class split (21–22).
