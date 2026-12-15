/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import java.util.Map;

/**
 * Payload submitted by the AI to compile and load a tweak.
 */
public record TweakSubmission(
        String id,
        String requestId,
        String name,
        String description,
        String mainClass,
        String author,
        Map<String, String> files
) {
}
