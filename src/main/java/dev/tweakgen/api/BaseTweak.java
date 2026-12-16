/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.api;

import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.inventory.Recipe;
import org.bukkit.scheduler.BukkitTask;

/**
 * Convenience base class for tweaks. Stores {@link #ctx} and forwards common helpers.
 */
public abstract class BaseTweak implements Tweak {

    protected TweakContext ctx;

    @Override
    public final void onEnable(TweakContext ctx) {
        this.ctx = ctx;
        onEnable();
    }

    /**
     * Override this method to initialize your tweak using {@link #ctx}.
     */
    protected abstract void onEnable();

    protected void registerListener(Listener listener) {
        ctx.registerListener(listener);
    }

    protected void registerCommand(String name, String description, CommandExecutor executor) {
        ctx.registerCommand(name, description, executor);
    }

    protected BukkitTask runTask(Runnable task) {
        return ctx.runTask(task);
    }

    protected BukkitTask runTaskLater(Runnable task, long delayTicks) {
        return ctx.runTaskLater(task, delayTicks);
    }

    protected BukkitTask runTaskTimer(Runnable task, long delayTicks, long periodTicks) {
        return ctx.runTaskTimer(task, delayTicks, periodTicks);
    }

    protected BukkitTask runTaskAsync(Runnable task) {
        return ctx.runTaskAsync(task);
    }

    protected boolean registerRecipe(Recipe recipe) {
        return ctx.registerRecipe(recipe);
    }

    protected NamespacedKey key(String name) {
        return ctx.namespacedKey(name);
    }

    protected void log(String message) {
        ctx.log(message);
    }

    protected YamlConfiguration getConfig() {
        return ctx.getConfig();
    }

    protected void saveConfig() {
        ctx.saveConfig();
    }

    protected void reloadConfig() {
        ctx.reloadConfig();
    }
}
