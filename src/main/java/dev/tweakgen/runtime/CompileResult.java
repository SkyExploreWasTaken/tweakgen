/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import java.nio.file.Path;
import java.util.List;

/**
 * Result of compiling a tweak's Java source files.
 */
public record CompileResult(
        boolean success,
        List<String> errors,
        List<String> warnings,
        Path classesDir
) {
}
