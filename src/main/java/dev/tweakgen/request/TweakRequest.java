/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.request;

import java.time.Instant;

/**
 * Represents an in-game tweak request submitted by a player or console.
 */
public class TweakRequest {

    private String id;
    private String requesterName;
    private String requesterUuid;
    private boolean requesterIsOp;
    private String prompt;
    private TweakMode mode;
    private RequestStatus status;
    private String tweakId;
    private String reason;
    private String createdAt;
    private String updatedAt;

    public TweakRequest() {
    }

    public TweakRequest(String id, String requesterName, String requesterUuid, boolean requesterIsOp, String prompt, TweakMode mode, RequestStatus status) {
        this.id = id;
        this.requesterName = requesterName;
        this.requesterUuid = requesterUuid;
        this.requesterIsOp = requesterIsOp;
        this.prompt = prompt;
        this.mode = mode;
        this.status = status;
        String now = Instant.now().toString();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getRequesterName() { return requesterName; }
    public void setRequesterName(String requesterName) { this.requesterName = requesterName; }

    public String getRequesterUuid() { return requesterUuid; }
    public void setRequesterUuid(String requesterUuid) { this.requesterUuid = requesterUuid; }

    public boolean isRequesterIsOp() { return requesterIsOp; }
    public void setRequesterIsOp(boolean requesterIsOp) { this.requesterIsOp = requesterIsOp; }

    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }

    public TweakMode getMode() { return mode; }
    public void setMode(TweakMode mode) { this.mode = mode; }

    public RequestStatus getStatus() { return status; }
    public void setStatus(RequestStatus status) { this.status = status; }

    public String getTweakId() { return tweakId; }
    public void setTweakId(String tweakId) { this.tweakId = tweakId; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
