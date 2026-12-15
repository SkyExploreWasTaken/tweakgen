# TweakGen Agent Instructions

When running as an AI coding agent (Claude Code, Antigravity CLI, etc.) connected to a live Paper/Purpur server running TweakGen:

1. Read `AI_GUIDE.md` for the full HTTP API, `BaseTweak` / `TweakContext` lifecycle rules, and the Zero-Token-Burn Watcher Pattern.
2. Use `./scripts/watch-requests.sh` (or the inline `curl` loop in `AI_GUIDE.md`) as a background task to wait for `/tweak request` events without burning tokens.
3. Always register listeners, commands, tasks, and recipes through `BaseTweak` / `TweakContext` so tweaks unload and roll back cleanly without restarting the server.
