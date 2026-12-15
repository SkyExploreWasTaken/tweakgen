/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import dev.tweakgen.api.Tweak;
import dev.tweakgen.api.TweakContext;

/**
 * Represents a currently active, loaded tweak instance in memory.
 */
public record LoadedTweak(
        TweakMeta meta,
        TweakClassLoader classLoader,
        Tweak instance,
        TweakContext context
) {
}
