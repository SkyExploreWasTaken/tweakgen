/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.api;

/**
 * Entry point implemented by every hot-loadable server tweak.
 */
public interface Tweak {

    /**
     * Called when the tweak is enabled or hot-reloaded.
     * Register all listeners, commands, tasks, and recipes through {@code ctx}
     * so they are automatically cleaned up on unload or rollback.
     */
    void onEnable(TweakContext ctx);

    /**
     * Optional hook called before {@link TweakContext} cleans up registered resources.
     */
    default void onDisable() {
    }
}
