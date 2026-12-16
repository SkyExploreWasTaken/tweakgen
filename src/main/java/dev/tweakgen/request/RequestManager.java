/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.request;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Stores and manages tweak requests, approval states, cooldowns, and long-polling notifications.
 */
public class RequestManager {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<TweakRequest>>() {}.getType();

    private final Path storageFile;
    private final Logger logger;
    private final Map<String, TweakRequest> requests = new LinkedHashMap<>();
    private final Map<String, Long> lastRequestEpochMs = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> hourlyRequestTimestampsMs = new ConcurrentHashMap<>();
    private final AtomicInteger counter = new AtomicInteger(0);
    private final Object queueLock = new Object();

    private volatile TweakMode mode;
    private volatile int cooldownSeconds;
    private volatile int maxRequestsPerHour;

    public RequestManager(Path storageFile, Logger logger, TweakMode initialMode, int cooldownSeconds) {
        this(storageFile, logger, initialMode, cooldownSeconds, 5);
    }

    public RequestManager(Path storageFile, Logger logger, TweakMode initialMode, int cooldownSeconds, int maxRequestsPerHour) {
        this.storageFile = storageFile;
        this.logger = logger;
        this.mode = initialMode;
        this.cooldownSeconds = cooldownSeconds;
        this.maxRequestsPerHour = maxRequestsPerHour;
    }

    public void load() throws IOException {
        if (!Files.isRegularFile(storageFile)) {
            return;
        }
        String raw = Files.readString(storageFile, StandardCharsets.UTF_8);
        List<TweakRequest> loaded = GSON.fromJson(raw, LIST_TYPE);
        if (loaded == null) {
            return;
        }
        synchronized (queueLock) {
            requests.clear();
            int maxSeq = 0;
            for (TweakRequest r : loaded) {
                if (r != null && r.getId() != null) {
                    requests.put(r.getId(), r);
                    if (r.getId().startsWith("req-")) {
                        try {
                            maxSeq = Math.max(maxSeq, Integer.parseInt(r.getId().substring(4)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            counter.set(maxSeq);
        }
    }

    public TweakMode getMode() {
        return mode;
    }

    public void setMode(TweakMode mode) {
        this.mode = mode;
    }

    public void setCooldownSeconds(int cooldownSeconds) {
        this.cooldownSeconds = cooldownSeconds;
    }

    public void setMaxRequestsPerHour(int maxRequestsPerHour) {
        this.maxRequestsPerHour = maxRequestsPerHour;
    }

    public int getMaxRequestsPerHour() {
        return maxRequestsPerHour;
    }

    public long getRemainingCooldownSeconds(String requesterKey, boolean privileged) {
        if (privileged || cooldownSeconds <= 0) {
            return 0;
        }
        Long last = lastRequestEpochMs.get(requesterKey);
        if (last == null) {
            return 0;
        }
        long elapsedSec = (System.currentTimeMillis() - last) / 1000L;
        return Math.max(0, cooldownSeconds - elapsedSec);
    }

    /**
     * Returns 0 if allowed, or seconds remaining until the oldest request exits the 1-hour sliding window.
     */
    public long getRemainingHourlyLimitSeconds(String requesterKey, boolean privileged) {
        if (privileged || maxRequestsPerHour <= 0 || requesterKey == null) {
            return 0;
        }
        Deque<Long> timestamps = hourlyRequestTimestampsMs.computeIfAbsent(requesterKey, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        long cutoff = now - 3_600_000L;
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.removeFirst();
            }
            if (timestamps.size() < maxRequestsPerHour) {
                return 0;
            }
            long oldest = timestamps.peekFirst();
            return Math.max(1L, (oldest + 3_600_000L - now + 999L) / 1000L);
        }
    }

    public TweakRequest createRequest(String requesterName, String requesterUuid, boolean isOp, String prompt) {
        synchronized (queueLock) {
            String id = String.format("req-%04d", counter.incrementAndGet());
            TweakMode currentMode = this.mode;
            RequestStatus initialStatus = currentMode.requiresAdminApproval(isOp)
                    ? RequestStatus.PENDING_APPROVAL
                    : RequestStatus.QUEUED;
            TweakRequest req = new TweakRequest(id, requesterName, requesterUuid, isOp, prompt, currentMode, initialStatus);
            requests.put(id, req);
            if (requesterUuid != null) {
                long now = System.currentTimeMillis();
                lastRequestEpochMs.put(requesterUuid, now);
                Deque<Long> timestamps = hourlyRequestTimestampsMs.computeIfAbsent(requesterUuid, k -> new ArrayDeque<>());
                synchronized (timestamps) {
                    timestamps.addLast(now);
                }
            }
            saveQuietly();
            if (initialStatus == RequestStatus.QUEUED) {
                queueLock.notifyAll();
            }
            return req;
        }
    }

    public Optional<TweakRequest> getRequest(String id) {
        synchronized (queueLock) {
            return Optional.ofNullable(requests.get(id));
        }
    }

    public List<TweakRequest> listRequests(RequestStatus filter) {
        synchronized (queueLock) {
            List<TweakRequest> out = new ArrayList<>();
            for (TweakRequest r : requests.values()) {
                if (filter == null || r.getStatus() == filter) {
                    out.add(r);
                }
            }
            return out;
        }
    }

    public Optional<TweakRequest> nextQueued(long waitSeconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + Math.max(0, waitSeconds) * 1000L;
        synchronized (queueLock) {
            while (true) {
                for (TweakRequest r : requests.values()) {
                    if (r.getStatus() == RequestStatus.QUEUED) {
                        return Optional.of(r);
                    }
                }
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    return Optional.empty();
                }
                queueLock.wait(remaining);
            }
        }
    }

    public boolean approve(String id) {
        synchronized (queueLock) {
            TweakRequest r = requests.get(id);
            if (r == null || r.getStatus() != RequestStatus.PENDING_APPROVAL) {
                return false;
            }
            r.setStatus(RequestStatus.QUEUED);
            r.setUpdatedAt(Instant.now().toString());
            saveQuietly();
            queueLock.notifyAll();
            return true;
        }
    }

    public boolean deny(String id, String reason) {
        synchronized (queueLock) {
            TweakRequest r = requests.get(id);
            if (r == null) {
                return false;
            }
            if (r.getStatus() == RequestStatus.COMPLETED || r.getStatus() == RequestStatus.REJECTED) {
                return false;
            }
            r.setStatus(RequestStatus.REJECTED);
            r.setReason(reason);
            r.setUpdatedAt(Instant.now().toString());
            saveQuietly();
            return true;
        }
    }

    public boolean claim(String id) {
        synchronized (queueLock) {
            TweakRequest r = requests.get(id);
            if (r == null || (r.getStatus() != RequestStatus.QUEUED && r.getStatus() != RequestStatus.IN_PROGRESS)) {
                return false;
            }
            r.setStatus(RequestStatus.IN_PROGRESS);
            r.setUpdatedAt(Instant.now().toString());
            saveQuietly();
            return true;
        }
    }

    public void markCompleted(String id, String tweakId) {
        if (id == null) {
            return;
        }
        synchronized (queueLock) {
            TweakRequest r = requests.get(id);
            if (r != null) {
                r.setStatus(RequestStatus.COMPLETED);
                r.setTweakId(tweakId);
                r.setUpdatedAt(Instant.now().toString());
                saveQuietly();
            }
        }
    }

    public void markFailed(String id, String reason) {
        if (id == null) {
            return;
        }
        synchronized (queueLock) {
            TweakRequest r = requests.get(id);
            if (r != null) {
                r.setStatus(RequestStatus.FAILED);
                r.setReason(reason);
                r.setUpdatedAt(Instant.now().toString());
                saveQuietly();
            }
        }
    }

    private void saveQuietly() {
        try {
            if (storageFile.getParent() != null) {
                Files.createDirectories(storageFile.getParent());
            }
            Files.writeString(storageFile, GSON.toJson(new ArrayList<>(requests.values())), StandardCharsets.UTF_8);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to persist requests.json", e);
        }
    }
}
