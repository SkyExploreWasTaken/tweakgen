# TweakGen AI Agent Guide

This document teaches an AI coding agent (such as **Claude Code** or **Antigravity CLI**) how to receive in-game tweak requests from a running Paper/Purpur Minecraft server, write hot-loadable Java tweaks, submit them to the server without restarting, and debug errors.

---

## 1. Connection & Authentication

- Default base URL: `http://127.0.0.1:29483`
- If `http.auth-token` is set in `plugins/TweakGen/config.yml`, include:
  ```
  Authorization: Bearer <token>
  ```
- Verify connectivity first:
  ```bash
  curl -s http://127.0.0.1:29483/api/health
  ```
  Response:
  ```json
  {
    "status": "ok",
    "mode": "ADMIN_APPROVED",
    "requireLoadApproval": false,
    "queuedRequests": 1,
    "activeTweaks": 0
  }
  ```

---

## 2. Receiving & Processing Tweak Requests

### Workflow Loop
1. **Wait for a queued request** (long-polling up to 60s so you don't spin):
   ```bash
   curl -s "http://127.0.0.1:29483/api/requests/next?wait=30"
   ```
   - Returns HTTP `200` with `{"request": { ... }}` when a request is available.
   - Returns HTTP `204` (empty body) when the timeout expires with no queued requests.
2. **Claim the request** so other agents/runs don't duplicate work:
   ```bash
   curl -s -X POST http://127.0.0.1:29483/api/requests/req-0001/claim
   ```
3. **Inspect server context** if needed (MC version, worlds, online players, installed plugins):
   ```bash
   curl -s http://127.0.0.1:29483/api/server/info
   ```
4. **If `mode` is `AI_DECIDES`**, evaluate whether the request is acceptable:
   - Reject requests that attempt griefing, OP/permission escalation, crashing the server (infinite loops, OOM, `System.exit`), deleting worlds/files, or running arbitrary shell commands.
   - To reject:
     ```bash
     curl -s -X POST http://127.0.0.1:29483/api/requests/req-0001/reject \
       -H "Content-Type: application/json" \
       -d '{"reason": "Cannot grant OP or bypass server permissions."}'
     ```
5. **Write the tweak** in Java 21 against Paper API 1.21.x + `dev.tweakgen.api.BaseTweak`.
6. **Submit the tweak** via `POST /api/tweaks`.
7. **Handle errors**:
   - If `status` is `COMPILE_ERROR`, read the `errors` array, fix the Java code, and resubmit.
   - If `status` is `SECURITY_VIOLATION`, remove blocked APIs (`Runtime.exec`, `ProcessBuilder`, `System.exit`, reflection, or raw networking) reported in `errors`.
   - If `status` is `RUNTIME_ERROR`, check `GET /api/server/logs?lines=50` for the stack trace, fix, and resubmit.

### Zero-Token-Burn Watcher Pattern (CLI Coding Agents)
For CLI coding agents (Antigravity CLI, Claude Code, etc.), wait for requests with zero token burn and automatic wakeup:

1. **Launch a background shell watcher** (async/non-blocking, no agent polling):
   ```bash
   while true; do
     resp=$(curl -s -w "\n%{http_code}" "http://127.0.0.1:29483/api/requests/next?wait=50")
     code=$(printf "%s" "$resp" | tail -n1)
     body=$(printf "%s" "$resp" | sed '$d')
     if [ "$code" = "200" ]; then
       printf "%s\n" "$body"
       exit 0
     fi
     if [ "$code" != "204" ]; then
       sleep 2
     fi
   done
   ```
   - `204`: long-poll timed out with no request; loop immediately.
   - `200`: print request JSON and `exit 0`.
   - Any other status (e.g., `000` during server restart): `sleep 2` to avoid CPU spin.
2. **End the turn** without calling more tools. The agent stays idle at zero cost.
3. **Auto-wakeup**: When a player runs `/tweak request`, `/api/requests/next` returns `200`, the background task exits `0`, and the CLI harness automatically resumes the agent with the request JSON in stdout.
4. **Handle & re-arm**: Claim the request, submit the tweak, check `/api/server/logs`, then launch the same background watcher again and end the turn.

---

## 3. Writing a Hot-Loadable Tweak

Every tweak runs inside its own isolated `URLClassLoader` and receives a `TweakContext` (`ctx`).

### Golden Rules for Clean Hot-Reloading & Unloading
**ALWAYS** register resources through `ctx` (or `BaseTweak` helper methods) instead of calling `Bukkit.getPluginManager().registerEvents(...)` or `Bukkit.getScheduler()...` directly:
- `registerListener(listener)` — automatically unregistered on disable/reload/rollback
- `registerCommand(name, description, executor)` — dynamically registered & removed from `CommandMap`
- `runTask(runnable)` / `runTaskLater(runnable, delayTicks)` / `runTaskTimer(runnable, delayTicks, periodTicks)` / `runTaskAsync(runnable)` — automatically cancelled on unload
- `registerRecipe(recipe)` — automatically removed on unload (use `key("my_recipe")` for the `NamespacedKey`)
- `ctx.getDataFolder()` — per-tweak persistent storage directory
- `getConfig()` / `saveConfig()` / `reloadConfig()` — per-tweak `config.yml` editable in-game via `/tweak config <id> <key> <value>`
- `log("...")` — logs to server console & `/api/server/logs`

If your tweak allocates custom resources (threads, sockets, open files), override `onDisable()` to close them.

### Example 1: Event Listener (`BaseTweak`)
```java
package dev.tweakgen.tweaks;

import dev.tweakgen.api.BaseTweak;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;

public class IceBoostTweak extends BaseTweak implements Listener {

    @Override
    protected void onEnable() {
        registerListener(this);
        log("IceBoostTweak enabled!");
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player.getLocation().subtract(0, 1, 0).getBlock().getType() == Material.ICE) {
            Vector vel = player.getLocation().getDirection().multiply(0.6);
            vel.setY(player.getVelocity().getY());
            player.setVelocity(vel);
        }
    }
}
```

### Example 2: Custom Command + Repeating Task
```java
package dev.tweakgen.tweaks;

import dev.tweakgen.api.BaseTweak;
import org.bukkit.entity.Player;

public class HealCommandTweak extends BaseTweak {

    @Override
    protected void onEnable() {
        registerCommand("quickheal", "Heal yourself", (sender, cmd, label, args) -> {
            if (sender instanceof Player player) {
                player.setHealth(player.getMaxHealth());
                player.setFoodLevel(20);
                player.sendMessage("§aHealed!");
            }
            return true;
        });
    }
}
```

---

## 4. Submitting & Managing Tweaks via HTTP

### Submit / Update a Tweak
`POST /api/tweaks`
- `id`: `^[a-zA-Z0-9_-]{1,64}$` (reusing an existing `id` compiles a new version `vN+1`, unloads the old version, and hot-loads the new one).
- `files`: map of relative `.java` paths to Java source strings.
- `mainClass`: fully qualified class name implementing `dev.tweakgen.api.Tweak` (or extending `BaseTweak`).

```bash
curl -s -X POST http://127.0.0.1:29483/api/tweaks \
  -H "Content-Type: application/json" \
  -d '{
    "id": "ice-boost",
    "requestId": "req-0001",
    "name": "Ice Boost",
    "description": "Boosts player speed when walking on ice",
    "mainClass": "dev.tweakgen.tweaks.IceBoostTweak",
    "author": "AI",
    "files": {
      "dev/tweakgen/tweaks/IceBoostTweak.java": "package dev.tweakgen.tweaks; ..."
    }
  }'
```

### All HTTP Endpoints

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/health` | Server health, active mode, queue/tweak counts |
| `GET` | `/api/requests` | List all requests (optional `?status=QUEUED`) |
| `GET` | `/api/requests/next?wait=30` | Long-poll for next `QUEUED` request (`200` or `204`) |
| `GET` | `/api/requests/{id}` | Get a single request |
| `POST` | `/api/requests/{id}/claim` | Mark request `IN_PROGRESS` |
| `POST` | `/api/requests/{id}/reject` | Reject request (`{"reason": "..."}`) |
| `GET` | `/api/tweaks` | List all tweaks and metadata |
| `GET` | `/api/tweaks/{id}` | Get tweak metadata and active Java source files |
| `POST` | `/api/tweaks` | Compile and hot-load a tweak |
| `POST` | `/api/tweaks/{id}/enable` | Enable a disabled tweak |
| `POST` | `/api/tweaks/{id}/disable` | Unload/disable a tweak |
| `POST` | `/api/tweaks/{id}/rollback` | Roll back to previous compiled version |
| `DELETE` | `/api/tweaks/{id}` | Unload and delete a tweak from disk |
| `GET` | `/api/server/logs?lines=50` | Recent plugin & tweak log lines |
| `GET` | `/api/server/info` | MC version, online players, worlds, plugins |
