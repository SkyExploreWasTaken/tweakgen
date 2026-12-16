/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.tweakgen.api.Tweak;
import dev.tweakgen.api.TweakContext;
import dev.tweakgen.security.TweakSecurityScanner;
import dev.tweakgen.security.TweakWatchdog;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compiles, versions, hot-loads, unloads, and rolls back {@link Tweak} modules.
 */
public class TweakManager {

    private static final Pattern VALID_ID = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @FunctionalInterface
    public interface SyncExecutor {
        <T> T runSync(Callable<T> task) throws Exception;
    }

    private final Plugin plugin;
    private final Logger logger;
    private final Path tweaksRoot;
    private final TweakCompiler compiler;
    private final SyncExecutor syncExecutor;
    private final int maxActiveTweaks;
    private final TweakSecurityScanner securityScanner;
    private final TweakWatchdog watchdog;

    private final Map<String, TweakMeta> metas = new ConcurrentHashMap<>();
    private final Map<String, LoadedTweak> loaded = new ConcurrentHashMap<>();

    public TweakManager(Plugin plugin, Logger logger, Path tweaksRoot, TweakCompiler compiler, SyncExecutor syncExecutor, int maxActiveTweaks) {
        this(plugin, logger, tweaksRoot, compiler, syncExecutor, maxActiveTweaks, null, null);
    }

    public TweakManager(
            Plugin plugin,
            Logger logger,
            Path tweaksRoot,
            TweakCompiler compiler,
            SyncExecutor syncExecutor,
            int maxActiveTweaks,
            TweakSecurityScanner securityScanner,
            TweakWatchdog watchdog
    ) {
        this.plugin = plugin;
        this.logger = Objects.requireNonNull(logger, "logger");
        this.tweaksRoot = Objects.requireNonNull(tweaksRoot, "tweaksRoot");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.syncExecutor = Objects.requireNonNull(syncExecutor, "syncExecutor");
        this.maxActiveTweaks = maxActiveTweaks;
        this.securityScanner = securityScanner;
        this.watchdog = watchdog;
    }

    public void initAndLoadAll() throws IOException {
        Files.createDirectories(tweaksRoot);
        try (Stream<Path> dirs = Files.list(tweaksRoot)) {
            dirs.filter(Files::isDirectory).forEach(dir -> {
                Path metaFile = dir.resolve("meta.json");
                if (Files.isRegularFile(metaFile)) {
                    try {
                        TweakMeta meta = GSON.fromJson(Files.readString(metaFile, StandardCharsets.UTF_8), TweakMeta.class);
                        if (meta != null && meta.getId() != null) {
                            metas.put(meta.getId(), meta);
                            if (meta.isEnabled() && !meta.isPendingLoadApproval() && meta.getActiveVersion() > 0) {
                                enable(meta.getId());
                            }
                        }
                    } catch (Exception e) {
                        logger.log(Level.WARNING, "Failed to load tweak metadata from " + metaFile, e);
                    }
                }
            });
        }
    }

    public TweakOperationResult submitAndCompile(TweakSubmission sub, boolean autoEnable) {
        if (sub == null || sub.id() == null || !VALID_ID.matcher(sub.id()).matches()) {
            return TweakOperationResult.error("INVALID_ID", null, List.of("Tweak id must match ^[a-zA-Z0-9_-]{1,64}$"), List.of());
        }
        if (sub.mainClass() == null || sub.mainClass().isBlank()) {
            return TweakOperationResult.error("INVALID_MAIN_CLASS", null, List.of("mainClass is required"), List.of());
        }
        if (maxActiveTweaks > 0 && autoEnable && !loaded.containsKey(sub.id()) && loaded.size() >= maxActiveTweaks) {
            return TweakOperationResult.error("LIMIT_REACHED", null, List.of("Max active tweaks limit reached: " + maxActiveTweaks), List.of());
        }

        TweakMeta existing = metas.get(sub.id());
        int nextVersion = (existing == null ? 0 : existing.getLatestVersion()) + 1;
        Path tweakDir = tweaksRoot.resolve(sub.id());
        Path versionDir = tweakDir.resolve("v" + nextVersion);
        Path sourceDir = versionDir.resolve("source");
        Path classesDir = versionDir.resolve("classes");

        CompileResult compileResult;
        try {
            compileResult = compiler.compile(sub.files(), sourceDir, classesDir);
        } catch (IOException e) {
            return TweakOperationResult.error("IO_ERROR", existing, List.of(e.getMessage()), List.of());
        }

        if (!compileResult.success()) {
            deleteQuietly(versionDir);
            return TweakOperationResult.error("COMPILE_ERROR", existing, compileResult.errors(), compileResult.warnings());
        }

        if (securityScanner != null) {
            try {
                List<String> violations = securityScanner.scanDirectory(classesDir);
                if (!violations.isEmpty()) {
                    deleteQuietly(versionDir);
                    return TweakOperationResult.error("SECURITY_VIOLATION", existing, violations, compileResult.warnings());
                }
            } catch (IOException e) {
                deleteQuietly(versionDir);
                return TweakOperationResult.error("SECURITY_SCAN_ERROR", existing, List.of(e.getMessage()), compileResult.warnings());
            }
        }

        TweakMeta meta = existing != null ? existing : new TweakMeta(
                sub.id(),
                sub.name() != null ? sub.name() : sub.id(),
                sub.description() != null ? sub.description() : "",
                sub.mainClass(),
                sub.requestId(),
                sub.author()
        );
        if (sub.name() != null) meta.setName(sub.name());
        if (sub.description() != null) meta.setDescription(sub.description());
        meta.setMainClass(sub.mainClass());
        if (sub.requestId() != null) meta.setRequestId(sub.requestId());
        if (sub.author() != null) meta.setAuthor(sub.author());
        meta.setLatestVersion(nextVersion);
        meta.setUpdatedAt(Instant.now().toString());

        if (!autoEnable) {
            meta.setActiveVersion(nextVersion);
            meta.setPendingLoadApproval(true);
            meta.setEnabled(false);
            metas.put(meta.getId(), meta);
            saveMetaQuietly(meta);
            return TweakOperationResult.ok("PENDING_APPROVAL", meta, compileResult.warnings());
        }

        int previousActive = meta.getActiveVersion();
        meta.setActiveVersion(nextVersion);
        meta.setPendingLoadApproval(false);
        metas.put(meta.getId(), meta);

        try {
            syncExecutor.runSync(() -> {
                unloadInternal(meta.getId());
                loadInternal(meta);
                return null;
            });
            meta.setEnabled(true);
            saveMetaQuietly(meta);
            return TweakOperationResult.ok("LOADED", meta, compileResult.warnings());
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to load tweak " + meta.getId() + " v" + nextVersion, e);
            // Attempt to restore previous version if one existed
            meta.setActiveVersion(previousActive);
            meta.setEnabled(false);
            saveMetaQuietly(meta);
            return TweakOperationResult.error("RUNTIME_ERROR", meta, List.of(formatThrowable(e)), compileResult.warnings());
        }
    }

    public TweakOperationResult enable(String id) {
        TweakMeta meta = metas.get(id);
        if (meta == null) {
            return TweakOperationResult.error("NOT_FOUND", null, List.of("Unknown tweak: " + id), List.of());
        }
        if (meta.getActiveVersion() <= 0) {
            return TweakOperationResult.error("NO_VERSION", meta, List.of("No compiled version for tweak: " + id), List.of());
        }
        if (maxActiveTweaks > 0 && !loaded.containsKey(id) && loaded.size() >= maxActiveTweaks) {
            return TweakOperationResult.error("LIMIT_REACHED", meta, List.of("Max active tweaks limit reached: " + maxActiveTweaks), List.of());
        }
        try {
            syncExecutor.runSync(() -> {
                unloadInternal(id);
                loadInternal(meta);
                return null;
            });
            meta.setEnabled(true);
            meta.setPendingLoadApproval(false);
            meta.setUpdatedAt(Instant.now().toString());
            saveMetaQuietly(meta);
            return TweakOperationResult.ok("ENABLED", meta, List.of());
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to enable tweak " + id, e);
            return TweakOperationResult.error("RUNTIME_ERROR", meta, List.of(formatThrowable(e)), List.of());
        }
    }

    public TweakOperationResult disable(String id) {
        TweakMeta meta = metas.get(id);
        if (meta == null) {
            return TweakOperationResult.error("NOT_FOUND", null, List.of("Unknown tweak: " + id), List.of());
        }
        try {
            syncExecutor.runSync(() -> {
                unloadInternal(id);
                return null;
            });
            meta.setEnabled(false);
            meta.setUpdatedAt(Instant.now().toString());
            saveMetaQuietly(meta);
            return TweakOperationResult.ok("DISABLED", meta, List.of());
        } catch (Exception e) {
            return TweakOperationResult.error("RUNTIME_ERROR", meta, List.of(formatThrowable(e)), List.of());
        }
    }

    public TweakOperationResult rollback(String id) {
        TweakMeta meta = metas.get(id);
        if (meta == null) {
            return TweakOperationResult.error("NOT_FOUND", null, List.of("Unknown tweak: " + id), List.of());
        }
        int targetVersion = meta.getActiveVersion() - 1;
        while (targetVersion > 0 && !Files.isDirectory(versionClassesDir(id, targetVersion))) {
            targetVersion--;
        }
        if (targetVersion <= 0) {
            return TweakOperationResult.error("NO_PREVIOUS_VERSION", meta, List.of("No previous version available for " + id), List.of());
        }
        meta.setActiveVersion(targetVersion);
        meta.setUpdatedAt(Instant.now().toString());
        try {
            syncExecutor.runSync(() -> {
                unloadInternal(id);
                loadInternal(meta);
                return null;
            });
            meta.setEnabled(true);
            meta.setPendingLoadApproval(false);
            saveMetaQuietly(meta);
            return TweakOperationResult.ok("ROLLED_BACK", meta, List.of());
        } catch (Exception e) {
            meta.setEnabled(false);
            saveMetaQuietly(meta);
            return TweakOperationResult.error("RUNTIME_ERROR", meta, List.of(formatThrowable(e)), List.of());
        }
    }

    public TweakOperationResult delete(String id) {
        TweakMeta meta = metas.remove(id);
        if (meta == null) {
            return TweakOperationResult.error("NOT_FOUND", null, List.of("Unknown tweak: " + id), List.of());
        }
        try {
            syncExecutor.runSync(() -> {
                unloadInternal(id);
                return null;
            });
        } catch (Exception e) {
            logger.log(Level.WARNING, "Error unloading tweak during delete: " + id, e);
        }
        deleteQuietly(tweaksRoot.resolve(id));
        return TweakOperationResult.ok("DELETED", meta, List.of());
    }

    public void unloadAll() {
        for (String id : new ArrayList<>(loaded.keySet())) {
            unloadInternal(id);
        }
    }

    public List<TweakMeta> listMetas() {
        return metas.values().stream()
                .sorted(Comparator.comparing(TweakMeta::getId))
                .toList();
    }

    public TweakMeta getMeta(String id) {
        return metas.get(id);
    }

    public boolean isLoaded(String id) {
        return loaded.containsKey(id);
    }

    public Map<String, String> getSourceFiles(String id) throws IOException {
        TweakMeta meta = metas.get(id);
        if (meta == null || meta.getActiveVersion() <= 0) {
            return Map.of();
        }
        Path sourceDir = tweaksRoot.resolve(id).resolve("v" + meta.getActiveVersion()).resolve("source");
        if (!Files.isDirectory(sourceDir)) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(sourceDir)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                String rel = sourceDir.relativize(p).toString().replace('\\', '/');
                result.put(rel, Files.readString(p, StandardCharsets.UTF_8));
            }
        }
        return result;
    }

    private void loadInternal(TweakMeta meta) throws Exception {
        Path classesDir = versionClassesDir(meta.getId(), meta.getActiveVersion());
        if (!Files.isDirectory(classesDir)) {
            throw new IllegalStateException("Missing compiled classes directory: " + classesDir);
        }
        TweakClassLoader cl = new TweakClassLoader(classesDir, TweakManager.class.getClassLoader());
        TweakContext ctx = new TweakContext(
                plugin,
                meta.getId(),
                logger,
                tweaksRoot.resolve(meta.getId()).resolve("data"),
                watchdog
        );
        if (watchdog != null) {
            watchdog.reset(meta.getId());
        }
        try {
            Class<?> clazz = Class.forName(meta.getMainClass(), true, cl);
            if (!Tweak.class.isAssignableFrom(clazz)) {
                throw new IllegalArgumentException(meta.getMainClass() + " does not implement dev.tweakgen.api.Tweak");
            }
            Tweak instance = (Tweak) clazz.getDeclaredConstructor().newInstance();
            instance.onEnable(ctx);
            loaded.put(meta.getId(), new LoadedTweak(meta, cl, instance, ctx));
            logger.info("Loaded tweak '" + meta.getId() + "' v" + meta.getActiveVersion());
        } catch (Throwable t) {
            try {
                ctx.cleanup();
            } catch (Exception ignored) {
            }
            try {
                cl.close();
            } catch (IOException ignored) {
            }
            if (t instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException(t);
        }
    }

    private void unloadInternal(String id) {
        LoadedTweak lt = loaded.remove(id);
        if (lt == null) {
            return;
        }
        try {
            lt.instance().onDisable();
        } catch (Exception e) {
            logger.log(Level.WARNING, "Exception in onDisable() for tweak " + id, e);
        }
        try {
            lt.context().cleanup();
        } catch (Exception e) {
            logger.log(Level.WARNING, "Exception in context.cleanup() for tweak " + id, e);
        }
        try {
            lt.classLoader().close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Exception closing classloader for tweak " + id, e);
        }
        logger.info("Unloaded tweak '" + id + "'");
    }

    private Path versionClassesDir(String id, int version) {
        return tweaksRoot.resolve(id).resolve("v" + version).resolve("classes");
    }

    private void saveMetaQuietly(TweakMeta meta) {
        try {
            Path dir = tweaksRoot.resolve(meta.getId());
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("meta.json"), GSON.toJson(meta), StandardCharsets.UTF_8);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to save meta.json for tweak " + meta.getId(), e);
        }
    }

    private void deleteQuietly(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
        }
    }

    private String formatThrowable(Throwable t) {
        Throwable root = t.getCause() != null ? t.getCause() : t;
        return root.getClass().getName() + ": " + (root.getMessage() != null ? root.getMessage() : "");
    }
}
