# Plan only — Broadcast disabled-sections fix (v1.10.15 audit, 2026-12-28)

Status: **plan only, not approved to build.** User decision 2026-12-28 18:57 +08:
"မလုပ်သေးနဲ့ — plan ပဲ ထားထား" (don't build yet, keep it as a plan).
Rule behind it: a section/label/service that is OFF must do zero work —
no fetch, tick, cache, animation or rebuild. Only what is enabled may run.

## Evidence

- Code + v1.10.15 debug log 2026-12-28 18:23 +08 (audit same evening).
- v1.10.15 debug log 2026-12-28 18:57 +08: background CPU 1.09% over
  35 minutes, foreground 13.45%; broadcast = 361 calls, 515.5ms CPU,
  5.9% share of profiled CPU; "items EMPTY despite enabled" logged
  every 10s in background (18:34:10, :20, :30, :40, :50, 18:35:00…)
  while offline — leak 3 visible in the user's own latest log.

## Already correct (do not regress)

- News / Calendar / Count days / World / Local OFF: no fetch, no item
  building for that section (Broadcast.refreshDue + Broadcast.items gates).
- AQI/UV OFF: the second air-quality request is not made.

## Leaks to fix

1. Rain-only still fetches all weather: fetchConditions always requests
   temperature, humidity, feels-like, wind (+ rain fields) and caches
   every part, even when only Rain is ON.
2. One item still rotates: with only the conditions item showing, the
   rotation timer fires every 10s foreground / 20s background, rebuilds
   items and re-shows the same item.
3. Every overlay tick (5s foreground / 10s background) rebuilds all
   Broadcast items + state summary via rebuildOverlay -> updateBroadcast,
   even when nothing changed; EMPTY state logs every tick.

## Fix plan (when user approves a build)

1. Weather request asks only for enabled parts (rain-only =
   precipitation, rain, weather_code); cache only enabled parts;
   turning a part ON fetches it at once.
2. Single item = no rotation timer; banner updates only on fetch,
   settings, mode, lyric or screen change.
3. Tick no longer rebuilds Broadcast when inputs are unchanged;
   EMPTY logged once per state change, not every tick.
4. Tests: rain-only request fields, single-item no-rotate,
   disabled sections zero fetch/tick/cache.

## Honest limit

Broadcast was 5.9% share of profiled CPU in the 18:57 log and
background CPU was 1.09% over 35 minutes, so this removes real waste
but the <1% background proof still needs a long background debug
export after the fix, on the phone.
