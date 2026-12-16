/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen;

import dev.tweakgen.command.BookRequestListener;
import dev.tweakgen.command.TweakCommand;
import dev.tweakgen.command.TweakGui;
import dev.tweakgen.http.LogBufferHandler;
import dev.tweakgen.http.TweakHttpServer;
import dev.tweakgen.request.RequestManager;
import dev.tweakgen.request.TweakMode;
import dev.tweakgen.runtime.TweakCompiler;
import dev.tweakgen.runtime.TweakManager;
import dev.tweakgen.security.SecurityPolicy;
import dev.tweakgen.security.TweakSecurityScanner;
import dev.tweakgen.security.TweakWatchdog;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * Main Paper/Purpur plugin entry point for TweakGen.
 */
public class TweakGenPlugin extends JavaPlugin implements TweakHttpServer.ServerBridge {

    private LogBufferHandler logBuffer;
    private TweakManager tweakManager;
    private RequestManager requestManager;
    private TweakHttpServer httpServer;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        int ringSize = getConfig().getInt("logging.ring-buffer-size", 200);
        logBuffer = new LogBufferHandler(ringSize);
        getLogger().addHandler(logBuffer);

        Path dataDir = getDataFolder().toPath();
        List<String> extraCp = new ArrayList<>(getConfig().getStringList("compiler.extra-classpath"));
        if (getConfig().getBoolean("compiler.auto-scan-plugins", true)) {
            scanPluginJars(dataDir.getParent(), extraCp);
        }
        String javacPath = getConfig().getString("compiler.javac-path", "");
        TweakCompiler compiler = new TweakCompiler(extraCp, javacPath);

        SecurityPolicy policy = new SecurityPolicy(
                getConfig().getBoolean("sandbox.enabled", true),
                getConfig().getBoolean("sandbox.block-process-exec", true),
                getConfig().getBoolean("sandbox.block-reflection", true),
                getConfig().getBoolean("sandbox.block-network", true),
                getConfig().getBoolean("sandbox.block-raw-io", false)
        );
        TweakSecurityScanner scanner = new TweakSecurityScanner(policy);

        TweakWatchdog watchdog = new TweakWatchdog(
                getConfig().getBoolean("watchdog.enabled", true),
                getConfig().getInt("watchdog.max-errors-per-minute", 10),
                getConfig().getLong("watchdog.max-tick-ms", 50L),
                getConfig().getInt("watchdog.max-slow-ticks", 5),
                getLogger(),
                tweakId -> Bukkit.getScheduler().runTask(this, () -> {
                    if (tweakManager != null) {
                        tweakManager.disable(tweakId);
                    }
                })
        );

        int maxTweaks = getConfig().getInt("max-active-tweaks", 50);
        tweakManager = new TweakManager(
                this,
                getLogger(),
                dataDir.resolve("tweaks"),
                compiler,
                this::runOnMainThread,
                maxTweaks,
                scanner,
                watchdog
        );

        TweakMode mode = TweakMode.parse(getConfig().getString("mode", "ADMIN_APPROVED"));
        if (mode == null) {
            mode = TweakMode.ADMIN_APPROVED;
        }
        int cooldown = getConfig().getInt("request-cooldown-seconds", 30);
        int maxPerHour = getConfig().getInt("max-requests-per-hour", 5);
        requestManager = new RequestManager(dataDir.resolve("requests.json"), getLogger(), mode, cooldown, maxPerHour);

        try {
            requestManager.load();
            tweakManager.initAndLoadAll();
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Failed to initialize TweakGen state", e);
        }

        TweakGui gui = new TweakGui(this, tweakManager, requestManager);
        Bukkit.getPluginManager().registerEvents(gui, this);

        BookRequestListener bookListener = new BookRequestListener(this, requestManager);
        Bukkit.getPluginManager().registerEvents(bookListener, this);

        PluginCommand cmd = getCommand("tweak");
        if (cmd != null) {
            TweakCommand handler = new TweakCommand(this, tweakManager, requestManager, gui, bookListener);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        if (getConfig().getBoolean("http.enabled", true)) {
            String host = getConfig().getString("http.host", "127.0.0.1");
            int port = getConfig().getInt("http.port", 29483);
            String token = getConfig().getString("http.auth-token", "");
            boolean requireLoadApproval = getConfig().getBoolean("require-load-approval", false);
            httpServer = new TweakHttpServer(
                    host, port, token, requireLoadApproval,
                    tweakManager, requestManager, logBuffer, this, getLogger()
            );
            try {
                httpServer.start();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "Failed to start TweakGen HTTP server on " + host + ":" + port, e);
            }
            exportAiGuideIfMissing(host, port);
        }

        getLogger().info("TweakGen enabled in mode " + requestManager.getMode().name());
    }

    @Override
    public void onDisable() {
        if (httpServer != null) {
            httpServer.stop();
            httpServer = null;
        }
        if (tweakManager != null) {
            tweakManager.unloadAll();
        }
        if (logBuffer != null) {
            getLogger().removeHandler(logBuffer);
        }
    }

    public void reloadPluginConfig() {
        reloadConfig();
        TweakMode mode = TweakMode.parse(getConfig().getString("mode", "ADMIN_APPROVED"));
        if (mode != null) {
            requestManager.setMode(mode);
        }
        requestManager.setCooldownSeconds(getConfig().getInt("request-cooldown-seconds", 30));
        requestManager.setMaxRequestsPerHour(getConfig().getInt("max-requests-per-hour", 5));
        if (httpServer != null) {
            httpServer.setRequireLoadApproval(getConfig().getBoolean("require-load-approval", false));
        }
    }

    private void exportAiGuideIfMissing(String host, int port) {
        Path target = Bukkit.getWorldContainer().toPath().resolve("AI_GUIDE.md");
        if (Files.exists(target)) {
            return;
        }
        try (InputStream in = getResource("AI_GUIDE.md")) {
            if (in == null) {
                return;
            }
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String connectHost = "0.0.0.0".equals(host) ? "127.0.0.1" : host;
            content = content.replace("127.0.0.1:29483", connectHost + ":" + port);
            Files.writeString(target, content, StandardCharsets.UTF_8);
            getLogger().info("Generated AI_GUIDE.md at " + target.toAbsolutePath());
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Failed to generate AI_GUIDE.md", e);
        }
    }

    private void scanPluginJars(Path pluginsDir, List<String> out) {
        if (pluginsDir == null || !Files.isDirectory(pluginsDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(pluginsDir)) {
            files.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".jar"))
                    .forEach(p -> out.add(p.toAbsolutePath().toString()));
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Failed to scan plugins directory for classpath", e);
        }
    }

    private <T> T runOnMainThread(java.util.concurrent.Callable<T> task) throws Exception {
        if (Bukkit.isPrimaryThread()) {
            return task.call();
        }
        try {
            return Bukkit.getScheduler().callSyncMethod(this, task).get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException(e.getCause());
        }
    }

    @Override
    public Map<String, Object> getServerInfo() {
        try {
            return runOnMainThread(() -> {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("serverName", Bukkit.getName());
                info.put("version", Bukkit.getVersion());
                info.put("minecraftVersion", Bukkit.getMinecraftVersion());
                info.put("onlinePlayers", Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
                info.put("worlds", Bukkit.getWorlds().stream().map(World::getName).toList());
                info.put("plugins", Arrays.stream(Bukkit.getPluginManager().getPlugins()).map(Plugin::getName).toList());
                return info;
            });
        } catch (Exception e) {
            return Map.of("error", e.getMessage());
        }
    }

    @Override
    public void notifyPlayer(String playerUuid, String message) {
        if (playerUuid == null || "CONSOLE".equals(playerUuid)) {
            getLogger().info(message);
            return;
        }
        try {
            UUID uuid = UUID.fromString(playerUuid);
            Bukkit.getScheduler().runTask(this, () -> {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    p.sendMessage(message);
                }
            });
        } catch (IllegalArgumentException ignored) {
        }
    }

    @Override
    public void notifyActionBar(String playerUuid, String message) {
        if (playerUuid == null || "CONSOLE".equals(playerUuid)) {
            return;
        }
        try {
            UUID uuid = UUID.fromString(playerUuid);
            Bukkit.getScheduler().runTask(this, () -> {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    p.sendActionBar(Component.text(message));
                }
            });
        } catch (IllegalArgumentException ignored) {
        }
    }
}
