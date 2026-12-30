# ModernOverlayInfo

Minimalist Android system-monitor overlay app (a better Cool Tool) for REDMAGIC 10 Air (NX779J), Android 16 / RedMagicOS 11, rooted, Shizuku supported. Pure Java, min SDK 26, target 35, package `com.modern.overlayinfo`. Current version: v1.10.15-stable (versionCode 87), 1233 tests.

Features: per-mode plain-text overlay labels (41), battery/Home statistics, charging notification, alerts, lyrics label, Broadcast Feed (news/weather/holidays/calendar/count days), root/Shizuku precise labels (PD PPS, charger live, FPS, GPU, temps), Debug page with per-function health + CPU profiling + .md export.

Key rules: never fake precise readings (hide/dim without root/Shizuku; charger-side never from battery-side; live never from max/contract); disabled section/label = zero work; minimal background RAM/battery; connectivity check before fetch, no stale weather cache.

See `ModernOverlayInfo-FROM-SCRATCH-HANDOFF.md` for full function spec, `CODE_AUDIT_2026-12-26.md` for prior audit, `PLAN-disabled-sections-fix.md` for known disabled-section leaks (plan only, not yet built).

Build: `./build.sh` (manual toolchain, JDK17 + Android 35). Tests: `tests/run.sh`. Signing keystore is NOT included.
