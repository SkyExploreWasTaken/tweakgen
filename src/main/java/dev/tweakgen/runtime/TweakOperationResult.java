/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import java.util.List;

/**
 * Outcome of submitting, enabling, disabling, or rolling back a tweak.
 */
public record TweakOperationResult(
        String status,
        TweakMeta meta,
        List<String> errors,
        List<String> warnings
) {
    public static TweakOperationResult ok(String status, TweakMeta meta, List<String> warnings) {
        return new TweakOperationResult(status, meta, List.of(), warnings == null ? List.of() : warnings);
    }

    public static TweakOperationResult error(String status, TweakMeta meta, List<String> errors, List<String> warnings) {
        return new TweakOperationResult(status, meta, errors == null ? List.of() : errors, warnings == null ? List.of() : warnings);
    }
}
