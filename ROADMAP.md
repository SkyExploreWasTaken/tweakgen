# TweakGen Roadmap

## Completed (v1.0.0)
- **Runtime Java 21 Compilation & Hot-Loading**: In-process compilation via `ToolProvider.getSystemJavaCompiler()` with isolated `URLClassLoader` per tweak version.
- **Lifecycle Resource Tracking**: `TweakContext` & `BaseTweak` automatically track and clean up Bukkit `Listener`s, dynamic `Command`s, `BukkitTask`s, and `Recipe`s on unload/reload/rollback.
- **Versioned Rollbacks**: Every submission creates `v1`, `v2`, ... on disk with instant rollback via `/tweak rollback <id>` or `POST /api/tweaks/{id}/rollback`.
- **5 Permission & Approval Modes**: `EVERYONE`, `OPS_ONLY`, `ADMIN_APPROVED`, `AI_DECIDES`, `PERMISSION_AND_OPS`.
- **Embedded HTTP REST API**: Long-polling `/api/requests/next?wait=50`, request claim/reject, tweak CRUD, `/api/server/logs`, `/api/server/info`, optional Bearer token auth.
- **Live Paper 1.21.4 Verification**: Tested on Paper `1.21.4-232` with live `/tweak request` -> HTTP submit -> `/ping` command execution.
- **AI Agent Documentation**: `AI_GUIDE.md` including the Zero-Token-Burn Watcher Pattern for CLI coding agents.

## Cleanup & Polish (v1.0.1)
- [x] Add `.gitignore` for Gradle, build artifacts, IDE files, and local session scripts.
- [x] Implement `compiler.javac-path` external `javac` fallback when running on a JRE.
- [x] Add `/tweak info <id>` in-game command to inspect tweak metadata and version details.
- [x] Add `scripts/watch-requests.sh` ready-to-run zero-token-burn watcher script.
- [x] Add `examples/` sample tweaks and `CLAUDE.md` agent entrypoint.
- [x] Add GitHub Actions CI workflow (`.github/workflows/ci.yml`) running `./gradlew test jar`.

## v1.1 — Safety & Sandboxing (Completed)
- [x] Bytecode static scanner (`TweakSecurityScanner`) inspecting `.class` constant pools before loading to block `System.exit`, `Runtime.exec`, `ProcessBuilder`, reflection abuse, classloader creation, and unauthorized networking.
- [x] Runtime `TweakWatchdog` auto-disabling tweaks that exceed per-minute exception thresholds or stall the main thread.

## v1.2 — In-Game UX & Persistence (Completed)
- [x] Interactive 54-slot chest GUI (`/tweak gui`) for toggling tweaks, rolling back versions, and approving/denying pending requests.
- [x] Per-tweak YAML config (`ctx.getConfig()`, `saveConfig()`, `reloadConfig()`) and in-game `/tweak config <id> [key] [value]`.
- [x] ActionBar progress notifications sent to online requesters when the AI claims a request.

## v1.3 — Ecosystem (Completed)
- [x] Zero-dependency stdio MCP server bridge (`scripts/tweakgen-mcp.py`) exposing TweakGen's HTTP API as MCP tools.
- [x] Automatic `plugins/*.jar` classpath scanning (`compiler.auto-scan-plugins: true`).
