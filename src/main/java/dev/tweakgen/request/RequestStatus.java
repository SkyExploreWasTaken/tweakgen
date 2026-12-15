/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.request;

/**
 * Lifecycle states of a player's tweak request.
 */
public enum RequestStatus {
    PENDING_APPROVAL,
    QUEUED,
    IN_PROGRESS,
    COMPLETED,
    REJECTED,
    FAILED
}
