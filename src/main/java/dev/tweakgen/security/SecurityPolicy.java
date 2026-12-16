/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.security;

/**
 * Policy flags controlling what APIs compiled tweaks are allowed to reference.
 */
public record SecurityPolicy(
        boolean enabled,
        boolean blockProcessExec,
        boolean blockReflection,
        boolean blockNetwork,
        boolean blockRawIo
) {
    public static SecurityPolicy defaultStrict() {
        return new SecurityPolicy(true, true, true, true, false);
    }

    public static SecurityPolicy permissive() {
        return new SecurityPolicy(false, false, false, false, false);
    }
}
