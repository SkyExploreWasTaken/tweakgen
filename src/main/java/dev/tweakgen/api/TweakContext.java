/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.api;

import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.Recipe;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lifecycle-tracked context passed to a {@link Tweak}.
 * All listeners, commands, tasks, and recipes registered through this context
 * are automatically unregistered/cancelled when the tweak is disabled or unloaded.
 */
public class TweakContext {

    private final Plugin plugin;
    private final String tweakId;
    private final Logger logger;
    private final Path dataFolder;

    private final List<Listener> listeners = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private final List<Command> commands = new ArrayList<>();
    private final List<NamespacedKey> recipes = new ArrayList<>();

    public TweakContext(Plugin plugin, String tweakId, Logger logger, Path dataFolder) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.tweakId = Objects.requireNonNull(tweakId, "tweakId");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.dataFolder = Objects.requireNonNull(dataFolder, "dataFolder");
    }

    public Plugin getPlugin() {
        return plugin;
    }

    public String getTweakId() {
        return tweakId;
    }

    public Logger getLogger() {
        return logger;
    }

    public Path getDataFolder() {
        try {
            Files.createDirectories(dataFolder);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to create tweak data folder: " + dataFolder, e);
        }
        return dataFolder;
    }

    public NamespacedKey namespacedKey(String key) {
        String sanitized = (tweakId + "_" + key).toLowerCase().replaceAll("[^a-z0-9._/-]", "_");
        return new NamespacedKey(plugin, sanitized);
    }

    public void log(String message) {
        logger.info("[Tweak:" + tweakId + "] " + message);
    }

    public void warn(String message) {
        logger.warning("[Tweak:" + tweakId + "] " + message);
    }

    public void error(String message, Throwable t) {
        logger.log(Level.SEVERE, "[Tweak:" + tweakId + "] " + message, t);
    }

    public void registerListener(Listener listener) {
        Objects.requireNonNull(listener, "listener");
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    public void registerCommand(String name, String description, CommandExecutor executor) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(executor, "executor");
        CommandMap commandMap = Bukkit.getCommandMap();
        String cleanName = name.toLowerCase().trim();
        Command dynamicCmd = new Command(cleanName) {
            @Override
            public boolean execute(CommandSender sender, String commandLabel, String[] args) {
                return executor.onCommand(sender, this, commandLabel, args);
            }
        };
        if (description != null) {
            dynamicCmd.setDescription(description);
        }
        commandMap.register("tweakgen_" + tweakId, dynamicCmd);
        commands.add(dynamicCmd);
        syncPlayerCommands();
    }

    public BukkitTask runTask(Runnable task) {
        BukkitTask bt = Bukkit.getScheduler().runTask(plugin, task);
        tasks.add(bt);
        return bt;
    }

    public BukkitTask runTaskLater(Runnable task, long delayTicks) {
        BukkitTask bt = Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks);
        tasks.add(bt);
        return bt;
    }

    public BukkitTask runTaskTimer(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask bt = Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
        tasks.add(bt);
        return bt;
    }

    public BukkitTask runTaskAsync(Runnable task) {
        BukkitTask bt = Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        tasks.add(bt);
        return bt;
    }

    public boolean registerRecipe(Recipe recipe) {
        Objects.requireNonNull(recipe, "recipe");
        boolean added = Bukkit.addRecipe(recipe);
        if (added && recipe instanceof Keyed keyed) {
            recipes.add(keyed.getKey());
        }
        return added;
    }

    /**
     * Unregisters every resource registered through this context.
     */
    public void cleanup() {
        for (Listener listener : listeners) {
            try {
                HandlerList.unregisterAll(listener);
            } catch (Exception e) {
                logger.log(Level.WARNING, "Error unregistering listener for tweak " + tweakId, e);
            }
        }
        listeners.clear();

        for (BukkitTask task : tasks) {
            try {
                task.cancel();
            } catch (Exception e) {
                logger.log(Level.WARNING, "Error cancelling task for tweak " + tweakId, e);
            }
        }
        tasks.clear();

        if (!commands.isEmpty()) {
            unregisterCommands();
        }

        for (NamespacedKey key : recipes) {
            try {
                Bukkit.removeRecipe(key);
            } catch (Exception e) {
                logger.log(Level.WARNING, "Error removing recipe " + key + " for tweak " + tweakId, e);
            }
        }
        recipes.clear();
    }

    private void unregisterCommands() {
        try {
            CommandMap commandMap = Bukkit.getCommandMap();
            Map<String, Command> knownCommands = extractKnownCommands(commandMap);
            for (Command cmd : commands) {
                cmd.unregister(commandMap);
                if (knownCommands != null) {
                    try {
                        knownCommands.entrySet().removeIf(entry -> entry.getValue() == cmd);
                    } catch (UnsupportedOperationException ignored) {
                        // Paper wraps knownCommands as unmodifiable; cmd.unregister(commandMap) handles removal.
                    }
                }
            }
            syncPlayerCommands();
        } catch (Exception e) {
            logger.log(Level.WARNING, "Error unregistering commands for tweak " + tweakId, e);
        } finally {
            commands.clear();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Command> extractKnownCommands(CommandMap commandMap) {
        Class<?> clazz = commandMap.getClass();
        while (clazz != null) {
            try {
                Field field = clazz.getDeclaredField("knownCommands");
                field.setAccessible(true);
                Object value = field.get(commandMap);
                if (value instanceof Map<?, ?> map) {
                    return (Map<String, Command>) map;
                }
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private void syncPlayerCommands() {
        if (Bukkit.getServer() == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.updateCommands();
        }
    }
}
