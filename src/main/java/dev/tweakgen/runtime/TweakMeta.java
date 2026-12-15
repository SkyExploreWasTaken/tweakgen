/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import java.time.Instant;

/**
 * Persistent metadata for a tweak stored on disk.
 */
public class TweakMeta {

    private String id;
    private String name;
    private String description;
    private String mainClass;
    private int activeVersion;
    private int latestVersion;
    private boolean enabled;
    private boolean pendingLoadApproval;
    private String requestId;
    private String author;
    private String createdAt;
    private String updatedAt;

    public TweakMeta() {
    }

    public TweakMeta(String id, String name, String description, String mainClass, String requestId, String author) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.mainClass = mainClass;
        this.requestId = requestId;
        this.author = author;
        String now = Instant.now().toString();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getMainClass() { return mainClass; }
    public void setMainClass(String mainClass) { this.mainClass = mainClass; }

    public int getActiveVersion() { return activeVersion; }
    public void setActiveVersion(int activeVersion) { this.activeVersion = activeVersion; }

    public int getLatestVersion() { return latestVersion; }
    public void setLatestVersion(int latestVersion) { this.latestVersion = latestVersion; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isPendingLoadApproval() { return pendingLoadApproval; }
    public void setPendingLoadApproval(boolean pendingLoadApproval) { this.pendingLoadApproval = pendingLoadApproval; }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
