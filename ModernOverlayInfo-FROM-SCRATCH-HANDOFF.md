# ModernOverlayInfo — From-Scratch Handoff Specification

**Date:** 2026-12-26 · **Reference state:** v1.7.0-beta (versionCode 49)
**Audience:** Another AI agent building this app from scratch.

> ## Design the UI/UX yourself from scratch
> This document deliberately contains **no UI design, no layout, no visual
> direction, and no appearance prescriptions**. You must design the entire
> UI/UX yourself. What follows is only: functions, data, behaviour, device
> facts, honesty/safety rules, hard-won bug lessons, acceptance tests, and
> clearly-separated unapproved ideas. Where a function implies some surface
> (a battery dashboard, a charger diagnostics view, a debug log, a version
> changelog), the requirement is stated as *data/function that must exist
> and be reachable* — how it looks and where it sits is your decision.

---

## 1. Purpose

ModernOverlayInfo is a minimalist Android system-monitor **overlay** app — a
better version of Cool Tool — built for one owner's own phone. It shows
user-chosen live metrics as plain text in/along the status-bar area,
organised into modes (Normal, Landscape, Charging, Gaming, plus custom
modes) that switch automatically or manually. It measures battery
charge/discharge sessions and daily totals, estimates actual capacity and
health, alerts at battery milestones, shows a charging notification, and
can use **root** or **Shizuku** for precise values normal Android APIs
cannot provide (live PD/charger V/A/W, FPS, GPU, CPU/GPU/skin temperatures).

Core principles (owner-mandated, non-negotiable):

- **Minimalist plain-text overlay.** No card/pill/background box by default.
- **Honest values only.** Never fake, estimate, or placeholder a precise
  value. If a precise source is unavailable, hide the label (§8).
- **Battery-side vs charger-side honesty.** Android's BatteryManager values
  are battery-side; label them as battery. Charger-side values only from
  real root/Shizuku extraction (§8).
- **Minimal background resource/battery**, normal optimisation only (§13).
- **Live adjustment.** Every adjustment updates the real overlay instantly;
  no Apply button.
- **Owner controls the steps.** When the owner says "listen first / don't
  build", collect the full adjustment list, confirm it back, and wait.
  Build only when the owner says build. Report plainly what changed, what
  was tested in code, and what remains device-unproven — claimed fixes are
  not trusted until tested on the phone.

## 2. Target device and platform

- Phone: **REDMAGIC 10 Air (NX779J)**, Android 16 / RedMagicOS 11,
  Snapdragon 8 Gen 3, 12 GB physical RAM, 256 GB storage,
  2480 × 1116 AMOLED up to 120 Hz.
- Battery: **6000 mAh design** (prefilled, editable), 80 W wired PD
  charging, bypass charging / charge separation support.
- **Actual full charge ≈ 4,975–5,034 mAh** (health ≈ 83–84%, wear ≈ 16–17%),
  **cycle_count 804** (803 a day earlier). Health must be derived from real
  data (§10), not stuck on "Measuring" when charge_full exists.
- Phone is **rooted**; root access was granted to the app. **Shizuku** access
  can also be granted. The app must still work (non-precise features)
  without either.
- Package: `com.modern.overlayinfo`, app label **ModernOverlayInfo**,
  min SDK 26, target SDK 35. Same package + same signing key across
  versions so updates install over the previous build keeping settings
  (test/debug signing, not a Play Store release; state this on delivery).
- Optimise for this phone: design capacity 6000; RAM label = physical RAM
  only (no virtual expansion); refresh-rate label handles 60/90/120 Hz and
  is never presented as FPS; bypass detection (§10.3); avoid shoulder-
  trigger areas in Gaming; survive RedMagicOS background restrictions
  (overlay permission, Usage Access, autostart, battery unrestricted, lock
  in Recents — surface guidance + tappable permission status somewhere).

## 3. Overlay engine (behaviour)

### 3.1 Rendering model — separate window per label
- **Each label is its own overlay window in a fixed slot.** A coordinator
  positions slots. Only the label whose text changed updates/animates;
  neighbours stay **pixel-still** — no flash, no move, no whole-line redraw.
  This was the single biggest stability fix; a single-TextView line fails
  the owner's flashing tests.
- Plain text, transparent background, small text, white by default with
  per-label colours (§7.1). Redraw only on actual text change.
- Sign convention: charging current/power positive, discharging negative
  (e.g. `-2.4W`, `4.06V-0.58A`).
- **Spacing 0 = compact**: inter-label gap is exactly one measured space
  plus the spacing value in px; no separator views, no hidden padding.
- **Slot-width hysteresis:** a slot grows immediately when its text widens,
  but shrinks only after the text has stayed narrower for ~10 s (to the
  widest narrower width seen). Width jitter must not move neighbours.
  Mode/style/group changes reset slots to exact width.
- **Value-change animation cooldown:** max once per 10 s per label; text
  still updates instantly. (Owner's debug log proved Bounce firing every
  1–4 s on Power jitter 5.2–5.7 W was the status-bar flashing culprit.)
- **Power label smoothing:** hold the displayed tenth through ±0.1 W
  flip-flop; update on ≥0.2 W change, state change, or same new tenth
  sustained 3 samples. Overlay/editor label only; dashboard raw watts
  unchanged.
- **Opacity = one alpha only** (window alpha; any preview mirrors it).
  View/text alpha stays 1, colours opaque, animation cancel resets alpha.
  100% must be exactly full bright (triple-alpha made text dim — real bug).

### 3.2 Position model — Left/Right groups, NO anchor
- **No anchor option at all.** Do not reintroduce anchor in any form.
- Per mode, labels are selected/ordered into a **Left group** and a
  **Right group**, each group with its own X/Y position and own order.
  - **Right group is right-anchored by behaviour:** its right edge stays
    still; adding/removing labels or width changes grow/shrink **left**
    only. Right X = right-edge coordinate. (Owner correction, repeated:
    "overlay text must right to left. Right side must stay still if add
    new label.")
  - Left group grows right from its Left X. Normal mode's Date label is in
    the Left group by default.
- Position editing must actually work on-device: directional pad (hold/drag
  = continuous move, further = faster), 1-step nudges, X/Y steppers and/or
  typed entry, step sizes. Page scrolling must not steal the drag; small
  movements must not round to zero (both were real faults).
- **Draggable overlay toggle** (per mode): ON = drag the overlay itself to
  reposition (saved to active mode; dragging moves only that group);
  OFF = touch-through, cannot be moved by touching (games).

### 3.3 Per-mode style
Stored **per mode** (every mode incl. custom; supersedes an earlier global
style): Left X/Y, Right X/Y, text size (fine steps, 0.1 sp), label spacing,
letter spacing, font style choice, opacity, update interval, draggable,
**outline on/off + strength, shadow on/off + strength** (default ON ~70%:
black outline stroke under the coloured fill + soft shadow, so white text
is readable over white video with no background box and no screen capture —
screen-capture auto-colour was explicitly rejected).
Copy style/labels from another mode; reset this mode only. All changes
live-update preview + real overlay instantly.

### 3.4 Intervals and screen-off
- Per-mode update interval, user-adjustable. Defaults: Gaming ~1 s,
  Normal/Landscape ~2 s, Charging ~5 s. Slow down at low battery.
- Screen off + unplugged: no polling at all (screen/power receivers wake).
  Screen off + charging: slow ~60 s session/alert tick. Overlay windows
  removed screen-off. No wake locks held.
- Only measure labels currently shown (§13).

### 3.5 Landscape adjustment
- Fullscreen immersive landscape **only after the user explicitly opens
  Adjust for the Landscape mode** — selecting the Landscape mode anywhere
  else stays portrait. During landscape adjust, the current mode
  temporarily switches to the Landscape edit mode so the **real** overlay
  position/labels are live; exit (close/Back/other mode) restores portrait
  and the previous mode. Rotation must not rebuild the page (declare
  configChanges; preserve scroll/search). Process-death guard restores the
  pre-adjust mode.

## 4. Modes

### 4.1 Defaults and management
Default modes **Normal, Landscape, Charging, Gaming** — not a maximum.
User can add modes (blank or copy), duplicate, rename any mode (renaming a
default changes display name only, not trigger behaviour), delete custom
modes, choose a trigger per custom mode. Each mode independently stores:
Left/Right label groups + order, position/style (§3.3), interval, trigger.

Default label sets (fresh install; existing users' modes are never
force-changed by updates):
- Normal: Left = Date; Right = Network, Battery temperature,
  Voltage-Current (Battery).
- Landscape: Network, Battery %, Battery temperature, Time.
- Charging: Battery %, Battery temperature, Voltage-Current (Battery),
  Power (Battery), PD charge protocol, Charger current (live),
  Estimated time to full.
- Gaming: Real-time FPS, Frametime, 1% low FPS, CPU temperature,
  GPU temperature, Skin temperature, Refresh rate. (Mostly precise labels:
  without root/Shizuku, Gaming shows almost only refresh rate — accepted.)

### 4.2 Auto-switching + manual override
Both. Manual selection locks until released back to Auto.
- **Landscape:** movie in landscape switches **silently, immediately**;
  portrait returns to Normal/previous. A landscape game stays Gaming.
- **Charging:** on charger connect, **ask** (Switch / Not now, 5 s
  countdown, no choice = stay; never force). On unplug while in Charging,
  **auto-return to previous mode**, no prompt.
- **Gaming:** opening a game switches **silently**; leaving returns to
  previous. Detection: user-selected game-app list + Android game category,
  needs Usage Access.
- **Custom triggers:** manual only, selected app opens, orientation,
  charger connect/disconnect, schedule, battery threshold, Wi-Fi state.
  (Silent-vs-ask per trigger and editable priority are unapproved ideas, §17.
  Conflict priority Gaming > Charging > Landscape > Normal is a proposal,
  not owner-confirmed — do not present it as settled.)

## 5. Labels — exactly 40

IDs are stable. Merged labels replaced old separate ones (charge/discharge
watt → Power; voltage/current → Voltage-Current; download/upload →
Network); old IDs exist only as migration inputs, deduped keeping first
position. Do not silently change the count.

Precise = needs root/Shizuku (§8). Default visibility per §7.3.

### 5.1 System / Network / Time / Thermal (18)

| ID | Name | Format / notes | Precise |
|---|---|---|---|
| cpu_pct | CPU % | e.g. `23%` | |
| cpu_freq | CPU frequency | e.g. `2.4GHz` | |
| ram | RAM used/free | physical only, e.g. `6.2/12GB` | |
| storage_free | Storage free | e.g. `84GB free` | |
| uptime | Uptime | e.g. `3d 4h` | |
| thermal_status | Thermal status | Android thermal status word | |
| fps | Real-time FPS | actual rendered FPS of foreground app, **not** refresh rate | ✓ |
| frametime | Frametime | ms per frame; spikes = stutter | ✓ |
| low1 | 1% low FPS | worst-frame performance | ✓ |
| gpu | GPU | busy % (+ freq if honestly read), e.g. `GPU 42% 680MHz` | ✓ |
| refresh | Refresh rate | `90Hz`; never presented as FPS | |
| time | Time | current time | |
| date | Date | bracketed, e.g. `[ Fri 25 Dec ]` | |
| network | Network | `↓238KB/s ↑87KB/s`; or single total `326KB/s` if combine-traffic setting ON. **Hidden completely at/below 10 KB/s total, shown only above** (3 s hide debounce; add/remove touches only this label's window) | |
| cpu_temp | CPU temperature | `57°C` | ✓ |
| gpu_temp | GPU temperature | `47°C` | ✓ |
| skin_temp | Skin temperature | `41°C` | ✓ |
| hottest_zone | Hottest thermal zone | hottest sensor °C | ✓ |

### 5.2 Battery Live (15)

| ID | Name | Format / notes | Precise |
|---|---|---|---|
| batt_pct | Battery % | `97%` | |
| batt_temp | Battery temperature | `36°C` | |
| volt_amp | Voltage-Current (Battery) | owner format `12V-3A`; battery-side, trimmed zeros, e.g. `4.06V-0.58A` discharging, `4.02V-3.32A` charging | |
| power | Power (Battery) | one label both directions: `36W` / `-2.4W` (smoothed §3.1) | |
| protocol | Charge protocol | generic only; never presented as precise PD, never guessed from wattage | |
| pd_protocol | PD charge protocol | `PD PPS 11V 5A · 55W`; fixed e.g. `PD 20V 3A · 60W` | ✓ |
| charger_live | Charger current (live) | **live** charger-side `9.02V-4.98A · 45W`; strictly same-node `voltage_now/current_now` pair; **never** max/contract/battery/mixed (§8.3) | ✓ |
| charger_type | Charger type | AC/USB/Wireless / Not plugged | |
| time_full | Estimated time to full | wording stays `Full X min` (owner declined rename) | |
| time_empty | Estimated time to empty | | |
| charge_speed | Charging speed | %/min | |
| elapsed_charge | Elapsed charging time | | |
| drain_rate | Drain rate | %/h with honesty guard (§10.4) | |
| max_charge_current | Max battery charge current | | |
| max_charge_voltage | Max battery charge voltage | | |

### 5.3 Battery Statistics (7)

| ID | Name | Notes |
|---|---|---|
| health | Actual battery health | % (§10.2) |
| actual_mah | Actual battery capacity | mAh |
| design_mah | Design capacity | `6000 mAh design` |
| wear | Battery wear | % loss |
| cycles | Charge cycles | `804 cycles` |
| mah_added | mAh added this charge | session |
| mah_used | mAh used since unplug | session |

Statistics also appear in the battery dashboard (§9); as overlay labels
they are optional, not in default lines unless added.

### 5.4 Charging state line
Owner format: `Charging = AC (PD PPS 11V 5A · 55W)` — plug type, then PD
mode + negotiated V/A/W. Without precise data: battery-side, labelled
honestly, e.g. `Charging = AC · Battery 4.02V-3.32A · 13.3W`. Never fake
the PD part.

### 5.5 Label editor (functional requirements)
- Per mode: Left group / Right group / Available; **ON/OFF switch per
  label**; **drag-to-sort** (handle drag, rows shift, order persisted per
  mode, editor order = overlay order); move label To Left / To Right;
  search; live preview (preview stays visible while adjusting — pinned);
  copy label setup from another mode; reset to defaults.
- Precise labels without access: dimmed, switch disabled, "requires
  root/Shizuku" note instead of a fake value; selections kept, reappear on
  reconnect; already-selected dimmed labels can still be reordered/hidden.
- Row shows current value + hidden reason when hidden by condition (§7.3).
- **In-place updates only:** live value ticks / precise-fetch callbacks must
  never rebuild the editor page (destroying scroll/search/focus was the
  "Labels page flashing" bug). Update text only when changed.
- Rearrange must not crash (stale drag index, duplicate segments — dedupe).


## 6. Overlay on/off controls
Three synced toggles must exist: one in the app's main/battery area, one in
the modes area, and a **Quick Settings tile** (tap toggles, tile shows
current mode, long-press opens app). Permission-aware (request overlay
permission if missing). There is intentionally **no** overlay master switch
in Settings (owner removed it).

## 7. Per-label customisation (global per label ID, across modes)

### 7.1 Colour
Default (white) / Dynamic (Android system dynamic colours, API 31+, stable
palette slot per label) / Custom (palette + RGB sliders + hex). Applies to
overlay + preview; persisted; export/import validated (known IDs only);
reset clears.

### 7.2 Animation
Per label: ON/OFF; trigger **Auto duration** (3/5/10/30/60 s chips + custom
2–120 s) **or Value change only**; show/hide always animates; choice
**Set animation** or **Random from a ticked pool** (min 1, default all 18);
speed Slow 1500 ms / Normal 850 ms / Fast 200 ms; Preview (sample + real
overlay label, temporary window if hidden, works even if animation OFF).
**18 types:** Barrel Roll, Fade, Slide, Scale, Flip, Bounce, Wave (letters
rise), Pulse, Wiggle, Spin, Swing, Typewriter (letters appear), Glow,
Shimmer (light sweep), Elastic, Roll Side, Pop, Blur In (real RenderEffect
blur API 31+, alpha fallback below) — plus None.
Rules: only that label's window animates, neighbours pixel-still, group
edges fixed; latest-wins, no queue; auto animations staggered per label
(deterministic 0–2 s offset, one scheduler runnable per visible auto label,
cancelled on hide/screen-off/overlay-off/mode snap); mid-animation
show/hide flip reverses from current fraction; value-change cooldown 10 s
(§3.1); running animations survive text ticks and style edits.
There is **no** global Traffic Animation setting (owner removed it) —
Network's animation lives in its own label sheet like every other label.
**Bounce is unresolved** — see §15.1 before touching it.

### 7.3 Visibility condition (every label)
Always / Charging only (actively charging; full/bypass hides) /
Discharging only (unplugged) / Plugged in / Unplugged / Battery below % /
Battery above % / Value above threshold / Value below threshold (numeric
threshold input; battery clamped 0–100; value = label's main number in
shown unit, 5% hysteresis band against flapping).
Defaults (user-changeable): time-to-full, charging speed, elapsed,
mAh added = Charging only; time-to-empty, drain, mAh used = Discharging
only; PD, Charger live, charger type, max current/voltage = Plugged in;
Network = Always **plus** the >10 KB/s rule; everything else Always.
Hidden by condition: only its window removed, group closes the gap, editor
shows `hidden · <reason>`, preview respects it. Labels with no numeric
value (date/time/protocol/charger type/thermal status) and unknown battery
% safely **show** under value/battery conditions.

## 8. Root / Shizuku precise mode

### 8.1 Availability and honesty
- **10 precise labels:** PD protocol, Charger current (live), FPS,
  frametime, 1% low, GPU, CPU/GPU/skin temps, hottest thermal zone.
- Available if **(Root ON + granted) OR (Shizuku ON + connected/granted)**;
  root preferred, Shizuku fallback. Root OFF = no root reads (Shizuku
  fallback); Shizuku OFF does not block root; both OFF = precise hidden.
- Without access: precise labels **omitted entirely** from overlay/preview
  (no `--`, no placeholder, no estimate, no `PD?`), dimmed + switch
  disabled in editor. Selections kept; reappear on reconnect. If access
  stops mid-session, labels hide automatically.
- Transient fetch failure / one missing parse: keep last good value
  (60 s hysteresis); never retain PD/charger values when clearly unplugged.
- Both Root and Shizuku need user-facing **ON/OFF switches + status +
  grant flow** (Shizuku: Connected / Running-tap-to-grant / Installed not
  running / Not installed, with real Shizuku API registration so the app
  appears in Shizuku's Application management and the grant prompt appears;
  binder received/dead listeners. Root: Not requested / Checking / Granted
  / Denied / No su + Request root).
- **Root safety:** fixed read-only commands only (`su -c` with a hardcoded
  script), no arbitrary input, no writes, timeout/kill, only the initial
  request prompts. Grant never exported/imported (only an enabled boolean).
  Root persistence: transient timeout/unknown must **not** clear a recorded
  grant (only explicit denial does); silent `su id` re-check once per
  process if grant recorded; no repeated auto-prompting.
- **Fetch economy:** needs-mask from currently visible precise labels only
  (charger categories stripped when unplugged); coalesced, no overlap;
  min fetch interval ~5 s; partial output on timeout still parsed; section
  timing recorded for diagnostics. A naive script once took **32 s** per
  fetch (duplicate node reads, glob/cat forks, dumpsys everything) — the
  fast version reads direct known keys with shell builtins, caches charger
  max ~30 s, learns thermal zone paths, and fetches in ~60–540 ms.

### 8.2 Device evidence (proven on this phone — trust this, not assumptions)
- **Shizuku shell CANNOT read** `/sys/class/power_supply/{usb,ucsi*,wireless}`
  or `/sys/class/typec` on this phone — Permission denied (owner
  diagnostics). Battery node is readable. So via Shizuku only honest
  **Charger max** (dumpsys battery max charging V/A) + battery-side values
  exist; live PD/Charger-live via Shizuku is impossible here.
- **Root CAN read them.** Proven live: `PD PPS 8.58V 1.49A · 13W`, Charger
  live identical from the usb node, ~60 ms fetch. UCSI node reports
  `usb_type=[C] PD PD_PPS`; typec reports PD revision 3.0.
- Power-supply nodes present: `battery`, `policy`,
  `ucsi-source-psy-soc:qcom,pmic_glink:qcom,ucsi1`, `usb`, `wireless`.
  Glob reads (`*/usb_type`) match nothing; listing a node shows a symlink —
  read each node's files individually, follow resolved paths, capture
  stderr verbatim (permission vs missing). UCSI `voltage_now` was once
  implausible; the usb node pair was correct — validate plausibility
  (charger V roughly 3–24 V, A 0–12 A; 80 W PPS can be 11 V × 7.3 A, so a
  5 A cap silently drops real readings).
- Negotiated **max available** (contract ceiling) observed: **18.76 V
  3.3 A · 62 W at 87%**, **9 V 5 A · 45 W at 93–100%**. It changes with
  charge state; it is not the adapter nameplate.
- Thermal: ~73 zones; CPU/GPU/skin/hottest readable via root/Shizuku.
  GPU busy/freq via KGSL (`gpubusy` ticks → %). FPS/frametime/1% low via
  gfxinfo framestats for the foreground app, fresh frames only, else hide.

### 8.3 PD / Charger live / max / adapter identity rules
- **PD label:** protocol + negotiated V/A + W (`PD PPS 11V 5A · 55W`).
  PPS only on PPS/APDO evidence or a non-standard voltage step (not
  5/9/12/15/20 V). Plain/QC live voltage alone is **not** PD evidence;
  supported-protocol lists are never evidence. No PD evidence + explicit
  charger max = honest `Charger max 9V 5A · 45W` fallback, labelled max.
- **Charger live:** strictly live same-node `voltage_now/current_now` pair
  (ucsi > usb > policy priority, node online, plugged in). **Never**
  `*_max`, contract/limit keys, dumpsys max, battery node, or mixed-node
  pairs. Unavailable = hidden, no fallback. (Clearly-current vendor live
  fields or a <3-min-old vendor log line are acceptable fallback sources;
  old logs/max are report-only.)
- **Adapter max available W:** negotiated contract ceiling available to the
  phone now (dumpsys max pair or same-node max pair), **not** nameplate.
  Hide if unknown; never guess.
- **Adapter name/ID:** only if PD identity / manufacturer / model / VID:PID
  nodes honestly expose it; otherwise ID only, otherwise omit / "Not
  reported". **Never hardcode a mockup name** (a mockup once showed an
  invented adapter name; the owner asked what it was — it was not real).
  Sanitise identity strings; clear per-plug cache on unplug.
- **Available protocols list:** passive root read only — PD revision, fixed
  PDOs (V/A/W), PPS APDO ranges, QC/proprietary **only if reported**,
  active protocol highlighted, `Not reported` if the kernel exposes none.
  **No active probing/simulation:** never send PD requests, force PDOs, or
  simulate QC handshakes from the phone (can switch voltage, interrupt
  charging, trigger protection; Android/UCSI doesn't expose the PD
  controller to apps anyway). Full protocol probing belongs to an external
  USB-C PD tester — that is an idea for the owner, not an app feature (§17).

### 8.4 Charger diagnostics function ("Charger Data Check (Root Mode)")
A dedicated, on-demand diagnostics surface (owner-named **Charger Data
Check (Root Mode)**): entry point must be minimal and show **no adapter
data until opened**; deep reading happens only when opened/refreshed.
Inside: root status, adapter name/ID, protocol + PD revision, max
available, available protocols/PDOs (§8.3), charger live, battery V/A/W,
temperature, session started, data source node, Refresh, Copy diagnostics
(sanitised). Root OFF/not granted: guidance, no fake data. Deep diagnostics
elsewhere (precise reading test) follow the same rules: summary + parsed
values + source + raw sanitised node/dumpsys sections, Copy/Refresh,
explicit loading/error/timeout states, deep results retained/merged (never
silently dropped or overwritten by a later light fetch), Copy refuses
while loading instead of copying stale text.

## 9. Battery dashboard data (Home function)
Battery-related data only — **no network traffic, no overlay adjustment,
no greeting** in this surface. Must include, live-updating in place:
- Phone model name; subtitle data: unplugged `6000 mAh · Root mode ON/OFF`
  (append `· not granted` if switch ON but not granted); plugged: charger
  name/ID · Max available W · Root mode status, unknown parts omitted.
  (No static filler like "USB-C" — owner rejected it.)
- Large battery %, state (Charging/Discharging/Bypass/Fully charged),
  charging line (§5.4), Voltage-Current (battery), Power, current mA,
  temperature (+ Warm/Mild/Cool), ETA to 80%/100% charging or 20%/empty
  discharging ("Reached"/"Fully charged" at 100%, speed 0 · Full; PD
  subline must wrap, never truncate).
- In/Out: charging/discharging current, V·W, Today in/out mAh·Wh.
- Detail: remaining mAh, battery V/A/W, drain or charging speed, ETAs,
  screen-on time, avg/peak power, mAh added/used this session, elapsed,
  temperature, bypass state, charger live vs PD/max distinct rows.
- **Today totals — TEXT ONLY, NO GRAPH** (owner: "Dont make graph. Just
  text"; supersedes all earlier Today graph designs). Rows: Charged today
  mAh + Wh; Used today mAh + Wh; Net mAh + Wh; Avg charge mA · W · Wh +
  Peak mA · W; Avg discharge mA · W · Wh + Peak mA · W. Date/range shown.
  Small totals show 1-decimal mAh so movement is visible within a minute.
- Battery health: health %, actual/design mAh, wear %, cycles.
- Session history: current + past sessions, each with **Started** time;
  completed also **Ended + duration**; mAh delta sign follows session type
  (discharging never shows +mAh — §10.5), avg W.
- Charger Data Check entry (§8.4), minimal, no data shown at entry.
- Gentle/slow animation only if you animate (owner rejected fast motion);
  animations/refresh stop when not foreground; values update in place
  (no page rebuilds, no stale "updated Xs ago").

## 10. Battery measurement

### 10.1 Sessions
Every charge session: start/end %, start/end counter, mAh added, elapsed,
avg/peak W, peak temp, charger/protocol, Started/Ended. Every discharge
session: mAh used, % used, elapsed, screen-on, avg/peak W, drain rate,
peak temp, Started/Ended. Plug-flag flicker debounced ~15 s (at 100% the
plugged flag bounces; elapsed/mAh must not reset). Sessions feed health.

### 10.2 Actual capacity / health
Priority: (1) `charge_full` from battery node/root/Shizuku, persisted;
(2) charge counter at ≥99%; (3) median of good session estimates
(mAh ÷ % gained; large ranges weighted, reject outside 40–115% of design).
Health = actual/design, wear = 100 − health, cycles from system.
"Measuring" only when there is truly no data. On this phone expect
≈4,975–5,034 / 6000 ≈ 83–84%, wear 16–17%, cycles 804.

### 10.3 Bypass
Plugged + current near zero + % not rising + below 100% → Bypass state;
pause time-to-full; not a normal measurement session; no fully-charged
alert below 100%.

### 10.4 Drain/ETA honesty
Drain %/h must never show implausible values (19.9%/h beside 2.4 W was a
real fault). Until enough data (≥10 min and ≥1% drop), show "measuring";
then smooth against watt-implied rate and cap. Same for charging speed/ETA.
Unknown ETA in notification: omit the line (no `Full --` there).

### 10.5 Today totals — method and the two bugs that broke it for days
- **Integrate signed live current** (trapezoid of last/current amps) on
  existing ticks/battery events; split charge vs discharge at zero-crossing
  so they never cancel; fractional mAh persisted every tick; Wh from
  mAh × voltage; split proportionally across midnight; keep ≥7 days
  (14 kept); Avg charge/discharge = mAh ÷ time in that state (time counts
  only while |current| > ~50 mA so sitting full doesn't dilute avg);
  Peak = max sampled mA/W today, persisted. Seed once from the current
  session (integrated mAh) if Today is zero after update/process death,
  then reset baseline so nothing double-counts. First day counts from
  install; earlier charge cannot be reconstructed — say so.
- **Charge counter is NOT primary on this phone:** it is frozen/stepped for
  long stretches (delta 0 while the session used −100 mAh) and recalibrates
  in jumps (+50 mAh while discharging). Use it only to reconcile long
  (>30 min) gaps when it clearly moved **and** sign agrees with current;
  otherwise bounded integration (≤30 min at trapezoid current). Session
  delta sign follows session type/integrated current; opposite-sign counter
  jumps are ignored/clamped.
- **The NaN bug (v1.6.7–v1.6.9 Today stuck at exactly 0):**
  `JSONObject.optDouble(key)` with no fallback returns **NaN for a missing
  key**; first tick of a day computed NaN + delta, `put(NaN)` threw, the
  catch swallowed it, totals stayed missing forever, UI displayed 0, and
  the seed reset the baseline every tick. Fix: every numeric JSON read uses
  a fallback-0, finite-sanitised helper; grep-clean bare `optDouble(key)`;
  corrupt persisted JSON logged + reset. Lesson: pure-function tests passed
  while org.json (a JVM stub in tests) never exercised the real path — test
  persistence round-trips, not just math.
- Concurrency: multiple components hold separate store/session objects;
  `synchronized` per-instance does not protect shared prefs. Use one global
  lock for daily/session mutation and write totals+baseline atomically
  (commit), or single-writer. Wrong-typed persisted prefs must never crash
  startup (type-safe getters coercing Number/String, else default).

## 11. Charging notification
- Appears while plugged/charging, updates live, removed on unplug. Silent,
  low priority, own channel, no sound/vibration/badge, tap opens app.
  Settings toggle, default ON. Works with overlay off best-effort
  (charge-only service from power-connected receiver / boot-while-plugged;
  state the Android background-start limit honestly if blocked).
- **Full data, no truncation:** collapsed = short title/text
  (`96% · Charging · 6.4W` / `PD PPS 8.67V 1.24A · 11W · 40°C`); expanded =
  separate lines: Adapter name/ID (if honest), Adapter max available,
  Charger (PD contract), Charger live, Battery V/A/W, Temp · ETA, Session
  mAh · Wh · Started. Omit unknown PD/live/ETA/adapter parts; never fake;
  unchanged notification not reposted.

## 12. Alerts
1. **80% alert** — separate toggle, once per charging session.
2. **Fully charged alert** — **100% AND battery current near zero sustained**
   (e.g. <50 mA for 60 s), once per session. Owner-confirmed:
   **battery-current only** — charger/adapter draw is ignored even if the
   adapter still supplies phone power at 100%. 100% alone: no alert.
   No-current below 100% (bypass): no alert.
Per alert independently: Notify / Sound / Vibrate / Flash (overlay flash)
toggles. Alert sound chooser via system ringtone picker (notification type,
default + silent), preview, persist URI + name, fallback to default sound.

## 13. Background / resource rules
- **If the app is not foreground, do not read unnecessary label data.**
  Background reads only active-mode ON + currently-visible labels (state-
  hidden checked before any network/CPU/RAM/storage read) plus battery
  essentials for session/Today/alerts/charging notification. Precise fetch
  needs-mask is strict; charger deep/identity reads only when the charger
  diagnostics surface is opened (notification/Home subtitle use the
  already-fetched precise cache only).
- Normal optimisation only — **no extreme** schemes, no battery-budget UI.
  Owner budget ≈ **2%/day**. No wake locks, no network for monitoring, no
  ads/analytics, batch persistence, skip unchanged pref writes, cache parsed
  JSON (no per-tick re-parse), one Battery snapshot per tick, foreground-
  only refresh/animation/precise UI callbacks, release page hierarchy on
  stop/trim, precise fetch thread exits when idle. Verify with measured
  PSS/battery, don't just claim it (323 MB PSS was reported once).

## 14. Settings / system functions (data that must exist)
- Root + Shizuku ON/OFF switches with status (§8.1). No overlay master
  switch here (§6). No Traffic Animation section (§7.2).
- Combine up/down traffic toggle (Network label single total), default OFF.
- Charging notification toggle (§11); alerts (§12); start on boot;
  auto/manual mode switching; design capacity display/edit; game apps list
  (Gaming detection); burn-in protection toggle (1-px shift/dimming);
  permissions checklist, every row tappable, status correct + refresh on
  resume (overlay, Usage Access, notifications, autostart, battery
  unrestricted).
- Monitor/data: app's own CPU/RAM/battery use, honestly measured or
  labelled as target (<2%/day), never placeholder numbers presented as real.
- **Debug log function:** ON/OFF (default ON), ~500-event ring + batched
  file persistence, sanitised (no serial/IMEI/MAC/address; long digit runs
  masked), overlay Add/Remove/Update-per-minute counters, root fetch
  count/ok%/duration, filters (All/Overlay/Root/Errors), monospace event
  list, Copy / Share / Clear, and **Export log (.md)** via system file
  picker, filename `ModernOverlayInfo-debug-v<version>-YYYYMMDD-HHMM.md`.
  Log: window add/remove/update/text per label with geometry, show/hide
  reason, mode switches, animation starts (+cooldown suppressions), fetch
  duration/result + parsed PD/charger, Today accumulation lines (throttled:
  dt, amps, added, totals), service/screen/power, errors, uncaught-crash
  handler (log + flush + delegate). This log is how the owner reports bugs —
  it must be genuinely diagnostic.
- **Version changelog:** Settings → **App version** → **What's new!**
  (version changes). Tapping App version opens What's new; **no separate
  What's new row/card**. Every version adds an entry, newest first, single
  changelog data source. (Owner rule for every app built for them.)
  Version also in the APK filename (§16).
- **Import/export:** modes, labels/order/groups, per-mode style, per-label
  colour/animation/visibility, alerts + sound, triggers, preferences;
  import with preview/confirmation, validated + clamped, label migrations
  applied, root/Shizuku grants never imported (enabled booleans only),
  local grant preserved. Export allowlist only — no identifiers.
- Reset all settings (clears per-label maps, root state, etc.).
- Persistence: modes, current mode, auto/manual, overlay on/off, boot,
  game packages, design capacity, sessions, daily totals, alerts, toggles,
  precise enabled booleans. Migrations on load/import: anchored → free
  positions, merged label IDs, global style → per-mode, Normal Date → Left
  group, old export versions default new fields sensibly.

## 15. Known open items and bug lessons

### 15.1 Bounce — unresolved, do not claim fixed
Owner wants "the very first Bounce version"; later versions repeatedly
rejected ("still same / not fixed / I see no changes at all") even when the
debug log proved the code ran (scale 0.55→1, alpha 0.35→1,
BounceInterpolator, centre pivot, no hop, 1500 ms). What movement they
liked (grow/shrink vs jump up/down vs squash/stretch) is **unanswered**; a
picker was sent — **A** grow/shrink+fade (current), **B** jump up/down,
**C** squash/stretch — pick pending. Build only the picked movement.
First-version facts: added v1.4.8, show/hide only originally, speeds
Slow 1500 / Normal 850 / Fast 200 ms. A v1.5.2 upward hop was rejected.

### 15.2 Other lessons (each was a real on-device fault)
- **Crash:** calling `window.insetsController` before decor exists
  (`getWindowInsetsController()` on null DecorView) crashed launch on
  RedMagicOS. Apply window/insets styling only after content view/decor
  exists, guarded; insets callbacks must never rebuild the page (rebuild
  loop). Startup must survive bad persisted data (safe fallback + log,
  never crash-loop).
- Labels page flashing = fetch callbacks rebuilding the page (§5.5).
  Overlay flashing = animation spam + slot width jumps (§3.1), not window
  add/remove. Rearrange crash = stale drag index. Opacity dim = triple
  alpha. Root "lost" = transient su failure clearing grant. Deep
  diagnostics empty = glob/symlink reads + masked stderr. PD missing =
  Shizuku permission wall (§8.2), not parser. Today 0 = NaN + frozen
  counter (§10.5). Avg/Peak wrong scale = instantaneous current mislabelled
  Avg, per-session peak reset on plug flicker. Health "Measuring" beside
  real capacity = requiring session estimates while ignoring charge_full.
- Phone once appeared stuck at 91% plugged in (battery 0 W, charger ~2 W,
  no pause/limit/bypass on); later charged to 100%. Unresolved; don't
  invent a cause in-app.
- Mockup numbers/names are illustrative only — never ship them as data.
- Never save/repeat private identifiers from owner screenshots.

### 15.3 Device-unproven at v1.7.0 (verify, don't assume)
Today Used visibly counting up; seed with existing persisted state; session
sign; adapter name/ID/PDO exposure (may honestly be Not reported);
notification/subtitle adapter lines; overlay stillness/flashing; root grant
persistence across restart/update; FPS/frametime/1% low in a real game;
80 W PPS live above 7 A (test at 20–40% battery, cool, screen off,
original 5 A e-marked cable — 80 W is a peak, taper/heat/cable/PPS range
all cap it; adapter total 80 W ≠ PPS 80 W to this phone); background
PSS/battery per day; QS tile; import/export round-trip; alerts; landscape
adjust position/cutout.

## 16. Build / delivery
- Pure native Android (reference build: manual pure-Java, no Gradle/
  AndroidX app code, Shizuku API jars; toolchain JDK 17 + Android 35).
  Your stack choice, but keep the APK small (~220 KB reference) and
  dependency-light.
- **APK filename includes version + beta:** `ModernOverlayInfo-v1.7.0-beta.apk`
  (plus `ModernOverlayInfo-beta.apk` / `ModernOverlayInfo.apk` copies if
  useful). Version shown in Settings (§14). Sign + verify signature
  (apksigner v2/v3), same key every version, installs over keeping settings.
- Unit tests for pure logic (parsers with device fixtures, integration,
  visibility, animation config, migrations, sign/NaN guards) — reference
  suite 323 tests. Tests must include persistence round-trips (§10.5).
- Delivery report: what changed, test count, APK size, what is
  device-unproven, exact on-device test steps. Never claim a fix works
  before the owner tests it.

## 17. Ideas / future — UNAPPROVED, do not build without owner approval
Clearly separated proposals, none decided: hide ETA label when unknown
instead of `Full --` (wording `Full X min` itself stays); home-screen
widget; custom %/temperature/RAM/drain alerts; per-label format/decimals/
warning thresholds; overlay tap/long-press actions; auto-hide overlay in
chosen apps; dim-background option; QS add-tile flow; editable trigger
priority + silent-vs-ask per trigger; session export; live power/session
graphs (note: Today graph was explicitly removed — do not re-add);
external USB-C PD tester for full protocol probing (hardware, not app);
personal vs Play Store publication. Recommendations are welcome when
invited, clearly marked as yours, never silently turned into builds.

## 18. Superseded — do not reintroduce
Anchor option · floating pill/card overlay · exactly-four-modes maximum ·
42 labels / separate merged labels · network data on battery dashboard ·
overlay adjustment on the dashboard surface · global overlay style ·
Settings Traffic Animation section · Settings overlay master switch ·
expandable debug section (debug is its own surface with .md export) ·
separate What's new row · Today graph (text only) · PD guessing / `PD?` /
`PD --` / precise `--` placeholders · charger values faked from battery
data · Charger live from max/contract · adapter name guessing · active
protocol probing/simulation · extreme battery optimisation/budget UI ·
apply-button adjustment · display-only permission/Shizuku rows.

## 19. Acceptance tests
1. Install/upgrade keeps settings; permission flows work; survives
   RedMagicOS restrictions with guidance followed; app opens even with
   corrupt persisted data (no crash-loop).
2. Overlay: plain text, separate window per label; changing one label
   leaves neighbours pixel-still for 1 min (debug counters prove it);
   spacing 0 compact; Right group right edge still when labels added/
   removed; Left group independent; no anchor anywhere.
3. Modes: add/rename/copy/delete custom; Landscape silent, Gaming silent,
   Charging prompt 5 s dismiss, unplug auto-return, manual override;
   per-mode style/position isolation; landscape fullscreen only via Adjust.
4. Labels: 40 exactly; ON/OFF + drag-sort + Left/Right move persist;
   search; preview pinned + live; colour/animation/visibility per label;
   Network hidden ≤10 KB/s, shown above, only its window changes;
   value-animation cooldown respected; editor never flashes/rebuilds.
5. Precise: root/Shizuku OFF or ungranted → 10 labels hidden + dimmed, no
   placeholders; root granted → real `PD PPS …` + Charger live while
   charging, temps/GPU/FPS real or hidden with limitation reported;
   Shizuku-only → honest Charger max, no fake PD/live; root grant persists
   across restart/update; fetch ≪1 s typical.
6. Charger diagnostics: no data until opened; adapter name/ID/max/
   protocols honest or Not reported; no probing; copy diagnostics sanitised.
7. Dashboard: battery data only; subtitle Root mode (+charger/max plugged);
   Today text rows accumulate (Used moves within ~1 min discharging),
   reset at midnight, survive restart/update, no baseline jump; health
   ≈83–84% from real data; session Started/Ended + correct signs.
8. Notification: full expanded data, no truncation, silent, gone on
   unplug, toggle works, overlay-off best effort.
9. Alerts: 80% once/session; fully charged only 100% AND battery current
   ~0 sustained (adapter draw ignored); Notify/Sound/Vibrate/Flash +
   sound chooser/preview work.
10. Settings functions: switches, combine traffic, game apps, burn-in,
    design capacity, permissions tappable + accurate, debug log + Export
    .md, App version → What's new (no separate row), import/export
    round-trip with migrations, reset, QS tile synced.
11. Background: only visible-label data read (debug/fetch evidence);
    screen-off behaviour §3.4; measured battery ≈ ≤2%/day, PSS sane.
12. Bounce: only the owner-picked movement (§15.1), verified by owner.

---

*End of handoff. Reminder: functions/data/behaviour above are the contract;
the UI/UX is yours to design from scratch.*
