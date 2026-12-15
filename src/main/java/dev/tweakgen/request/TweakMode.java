/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.request;

/**
 * Controls who may request tweaks and whether requests require admin approval.
 */
public enum TweakMode {
    EVERYONE,
    OPS_ONLY,
    ADMIN_APPROVED,
    AI_DECIDES,
    PERMISSION_AND_OPS;

    public boolean canSubmit(boolean isOp, boolean hasRequestPermission) {
        return switch (this) {
            case EVERYONE, ADMIN_APPROVED, AI_DECIDES -> true;
            case OPS_ONLY -> isOp;
            case PERMISSION_AND_OPS -> isOp || hasRequestPermission;
        };
    }

    public boolean requiresAdminApproval(boolean isOp) {
        return this == ADMIN_APPROVED && !isOp;
    }

    public static TweakMode parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return TweakMode.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
