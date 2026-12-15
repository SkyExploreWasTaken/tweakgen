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

## Future Milestones
- **v1.1 — Safety & Sandboxing**
  - Bytecode/AST static checks before loading tweaks (block `System.exit`, `Runtime.exec`, reflection abuse, file writes outside `ctx.getDataFolder()`).
  - Watchdog / TPS guard that auto-disables a tweak if it throws repeated exceptions or stalls the main thread.
- **v1.2 — In-Game UX & Persistence**
  - Chest GUI (`/tweak gui`) for browsing installed tweaks, toggling enable/disable, and approving pending requests.
  - Per-tweak config files (`config.yml` inside `plugins/TweakGen/tweaks/<id>/data/`) editable in-game.
  - Broadcast/actionbar progress notifications while the AI is working (`IN_PROGRESS`).
- **v1.3 — Ecosystem**
  - Optional MCP (Model Context Protocol) server wrapper alongside the HTTP API.
  - Multi-file dependency resolution from `plugins/` (e.g. Vault, PlaceholderAPI) with auto-detected classpath.
