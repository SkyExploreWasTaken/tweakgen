/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.security;

import org.bukkit.command.CommandExecutor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Monitors per-tweak runtime exceptions and main-thread execution time,
 * automatically disabling misbehaving tweaks to protect server stability and TPS.
 */
public class TweakWatchdog {

    private final boolean enabled;
    private final int maxErrorsPerMinute;
    private final long maxTickMs;
    private final int maxSlowTicks;
    private final Logger logger;
    private final Consumer<String> autoDisableCallback;

    private final Map<String, TweakHealth> healthMap = new ConcurrentHashMap<>();

    public TweakWatchdog(
            boolean enabled,
            int maxErrorsPerMinute,
            long maxTickMs,
            int maxSlowTicks,
            Logger logger,
            Consumer<String> autoDisableCallback
    ) {
        this.enabled = enabled;
        this.maxErrorsPerMinute = Math.max(1, maxErrorsPerMinute);
        this.maxTickMs = Math.max(1, maxTickMs);
        this.maxSlowTicks = Math.max(1, maxSlowTicks);
        this.logger = logger;
        this.autoDisableCallback = autoDisableCallback;
    }

    public Runnable wrapTask(String tweakId, Runnable task, boolean measureTickTime) {
        if (!enabled) {
            return task;
        }
        return () -> {
            long startNs = measureTickTime ? System.nanoTime() : 0L;
            try {
                task.run();
                if (measureTickTime) {
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    recordTickDuration(tweakId, elapsedMs);
                }
            } catch (Throwable t) {
                recordError(tweakId, t);
            }
        };
    }

    public CommandExecutor wrapCommand(String tweakId, CommandExecutor executor) {
        if (!enabled) {
            return executor;
        }
        return (sender, command, label, args) -> {
            long startNs = System.nanoTime();
            try {
                boolean result = executor.onCommand(sender, command, label, args);
                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                recordTickDuration(tweakId, elapsedMs);
                return result;
            } catch (Throwable t) {
                recordError(tweakId, t);
                sender.sendMessage("§c[TweakGen] Tweak '" + tweakId + "' threw an error while executing command.");
                return true;
            }
        };
    }

    public void recordError(String tweakId, Throwable t) {
        logger.log(Level.SEVERE, "[Watchdog] Exception in tweak '" + tweakId + "'", t);
        if (!enabled) {
            return;
        }
        TweakHealth health = healthMap.computeIfAbsent(tweakId, k -> new TweakHealth());
        long now = System.currentTimeMillis();
        boolean trip = false;
        synchronized (health) {
            while (!health.errorTimesMs.isEmpty() && (now - health.errorTimesMs.peekFirst()) > 60_000L) {
                health.errorTimesMs.removeFirst();
            }
            health.errorTimesMs.addLast(now);
            if (health.errorTimesMs.size() >= maxErrorsPerMinute) {
                trip = true;
                health.errorTimesMs.clear();
            }
        }
        if (trip) {
            triggerAutoDisable(tweakId, "exceeded " + maxErrorsPerMinute + " errors/min");
        }
    }

    public void recordTickDuration(String tweakId, long elapsedMs) {
        if (!enabled) {
            return;
        }
        TweakHealth health = healthMap.computeIfAbsent(tweakId, k -> new TweakHealth());
        boolean trip = false;
        synchronized (health) {
            if (elapsedMs > maxTickMs) {
                health.consecutiveSlowTicks++;
                logger.warning("[Watchdog] Tweak '" + tweakId + "' took " + elapsedMs + "ms (limit " + maxTickMs + "ms, strike "
                        + health.consecutiveSlowTicks + "/" + maxSlowTicks + ")");
                if (health.consecutiveSlowTicks >= maxSlowTicks) {
                    trip = true;
                    health.consecutiveSlowTicks = 0;
                }
            } else {
                health.consecutiveSlowTicks = 0;
            }
        }
        if (trip) {
            triggerAutoDisable(tweakId, "stalled main thread > " + maxTickMs + "ms for " + maxSlowTicks + " consecutive ticks");
        }
    }

    public void reset(String tweakId) {
        healthMap.remove(tweakId);
    }

    private void triggerAutoDisable(String tweakId, String reason) {
        logger.severe("[Watchdog] Auto-disabling tweak '" + tweakId + "': " + reason);
        if (autoDisableCallback != null) {
            autoDisableCallback.accept(tweakId);
        }
    }

    private static final class TweakHealth {
        final Deque<Long> errorTimesMs = new ArrayDeque<>();
        int consecutiveSlowTicks = 0;
    }
}
