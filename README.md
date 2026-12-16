# TweakGen

**TweakGen** is a Paper/Purpur (Minecraft 1.21+) server plugin that lets players request gameplay tweaks in-game and allows an AI coding agent (such as **Claude Code** or **Antigravity CLI**) to write, compile, and hot-load Java tweaks directly onto the live server **without restarting**.

Licensed under **GNU GPLv3** (`GPL-3.0-or-later`).

---

## Features

- **Zero-Restart Hot-Loading**: Java 21 source code submitted over HTTP is compiled in-process via `javax.tools.JavaCompiler` and loaded into an isolated `URLClassLoader`.
- **Automatic Resource Cleanup**: Every listener, command, scheduled task, and recipe registered via `TweakContext` / `BaseTweak` is tracked and cleanly unregistered on reload, disable, or rollback.
- **Versioned Rollbacks**: Every submission creates a new version (`v1`, `v2`, ...). Revert any tweak instantly with `/tweak rollback <id>` or `POST /api/tweaks/{id}/rollback`.
- **5 Configurable Permission & Approval Modes**:
  - `EVERYONE`: Any player can request tweaks; queued immediately and auto-loaded.
  - `OPS_ONLY`: Only server operators can request tweaks.
  - `ADMIN_APPROVED`: Anyone can request; OPs' requests are auto-approved, non-OPs wait for `/tweak approve <reqId>`.
  - `AI_DECIDES`: Anyone can request; the AI evaluates safety/acceptability and may fulfill or reject via the API.
  - `PERMISSION_AND_OPS`: Players with `tweakgen.request` or OPs can request tweaks.
- **Built-in HTTP REST API**: Local `HttpServer` with long-polling (`GET /api/requests/next?wait=30`), log diagnostics (`GET /api/server/logs`), and optional Bearer token auth.

---

## Requirements

- **Java 21 JDK** (must be a **JDK**, not a JRE-only runtime, so `ToolProvider.getSystemJavaCompiler()` is available on the server).
- **Paper** or **Purpur** 1.21+ (tested against Paper API `1.21.4-R0.1-SNAPSHOT`).

---

## Building

```bash
./gradlew jar
```

The plugin JAR will be at `build/libs/tweakgen-1.0.0.jar`.

Run unit tests:
```bash
./gradlew test
```

---

## Installation

1. Copy `build/libs/tweakgen-1.0.0.jar` into your Paper server's `plugins/` directory.
2. Start the server once to generate `plugins/TweakGen/config.yml`.
3. Configure `mode`, `http.host`, `http.port`, and `http.auth-token` as needed.

---

## In-Game Commands (`/tweak` or `/tg`)

| Command | Permission | Description |
|---|---|---|
| `/tweak request <prompt>` | Depends on `mode` | Submit a tweak request to the AI |
| `/tweak book [submit]` | Depends on `mode` | Get a Book & Quill to write multi-page requests (sign to submit) |
| `/tweak status [id]` | Any | Check status of recent requests or a specific request |
| `/tweak list` | Any | List installed tweaks and their state |
| `/tweak info <id>` | Any | Show tweak metadata, version, and author |
| `/tweak gui` | `tweakgen.admin` | Open interactive chest GUI for tweaks & requests |
| `/tweak config <id> [key] [val]` | `tweakgen.admin` | View or edit per-tweak `config.yml` and reload |
| `/tweak approve <reqId>` | `tweakgen.admin` | Approve a `PENDING_APPROVAL` request |
| `/tweak deny <reqId> [reason]` | `tweakgen.admin` | Deny a request |
| `/tweak approve-load <id>` | `tweakgen.admin` | Enable a compiled tweak awaiting load approval |
| `/tweak enable <id>` | `tweakgen.admin` | Enable a disabled tweak |
| `/tweak disable <id>` / `unload <id>` | `tweakgen.admin` | Unload and disable a tweak |
| `/tweak rollback <id>` | `tweakgen.admin` | Roll back a tweak to its previous version |
| `/tweak delete <id>` | `tweakgen.admin` | Unload and permanently delete a tweak |
| `/tweak mode [mode]` | `tweakgen.admin` | View or switch the active request mode |
| `/tweak reload` | `tweakgen.admin` | Reload `config.yml` |

---

## Using with Claude Code / Antigravity CLI

Point your AI CLI at [`AI_GUIDE.md`](AI_GUIDE.md) (already referenced in [`CLAUDE.md`](CLAUDE.md)), run [`scripts/watch-requests.sh`](scripts/watch-requests.sh) as a zero-token-burn background watcher, or connect via the stdio MCP bridge [`scripts/tweakgen-mcp.py`](scripts/tweakgen-mcp.py). See [`examples/`](examples) for sample tweaks and [`ROADMAP.md`](ROADMAP.md) for milestone details.
