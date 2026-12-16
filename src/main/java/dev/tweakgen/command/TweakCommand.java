/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.command;

import dev.tweakgen.TweakGenPlugin;
import dev.tweakgen.request.RequestManager;
import dev.tweakgen.request.RequestStatus;
import dev.tweakgen.request.TweakMode;
import dev.tweakgen.request.TweakRequest;
import dev.tweakgen.runtime.TweakManager;
import dev.tweakgen.runtime.TweakMeta;
import dev.tweakgen.runtime.TweakOperationResult;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Handles the {@code /tweak} (alias {@code /tg}) command and tab completion.
 */
public class TweakCommand implements CommandExecutor, TabCompleter {

    private static final List<String> PLAYER_SUBS = List.of("request", "book", "status", "list", "info");
    private static final List<String> ADMIN_SUBS = List.of(
            "request", "book", "status", "list", "info", "gui", "config", "enable", "disable", "unload",
            "delete", "rollback", "approve", "approve-load", "deny", "mode", "reload"
    );

    private final TweakGenPlugin plugin;
    private final TweakManager tweakManager;
    private final RequestManager requestManager;
    private final TweakGui gui;
    private final BookRequestListener bookListener;

    public TweakCommand(TweakGenPlugin plugin, TweakManager tweakManager, RequestManager requestManager, TweakGui gui, BookRequestListener bookListener) {
        this.plugin = plugin;
        this.tweakManager = tweakManager;
        this.requestManager = requestManager;
        this.gui = gui;
        this.bookListener = bookListener;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "request" -> handleRequest(sender, args);
            case "book" -> handleBook(sender, args);
            case "status" -> handleStatus(sender, args);
            case "list" -> handleList(sender);
            case "info" -> handleInfo(sender, args);
            case "gui" -> handleGui(sender);
            case "config" -> handleConfig(sender, args);
            case "enable", "approve-load" -> handleEnable(sender, args);
            case "disable", "unload" -> handleDisable(sender, args);
            case "delete" -> handleDelete(sender, args);
            case "rollback" -> handleRollback(sender, args);
            case "approve" -> handleApprove(sender, args);
            case "deny" -> handleDeny(sender, args);
            case "mode" -> handleMode(sender, args);
            case "reload" -> handleReload(sender);
            default -> sendUsage(sender);
        }
        return true;
    }

    private void handleBook(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§c[TweakGen] Only players can use the request book.");
            return;
        }
        boolean isOp = player.isOp();
        boolean hasPerm = player.hasPermission("tweakgen.request");
        TweakMode mode = requestManager.getMode();
        if (!mode.canSubmit(isOp, hasPerm)) {
            sender.sendMessage("§c[TweakGen] You do not have permission to request tweaks in mode " + mode.name() + ".");
            return;
        }
        if (args.length >= 2 && "submit".equalsIgnoreCase(args[1])) {
            bookListener.submitHeldBook(player);
        } else {
            bookListener.giveRequestBook(player);
        }
    }

    private void handleRequest(CommandSender sender, String[] args) {
        boolean isOp = sender.isOp();
        boolean hasPerm = sender.hasPermission("tweakgen.request");
        TweakMode mode = requestManager.getMode();

        if (!mode.canSubmit(isOp, hasPerm)) {
            sender.sendMessage("§c[TweakGen] You do not have permission to request tweaks in mode " + mode.name() + ".");
            return;
        }
        if (args.length < 2) {
            sender.sendMessage("§cUsage: /tweak request <describe the tweak you want>");
            return;
        }

        String requesterKey = sender instanceof Player p ? p.getUniqueId().toString() : "CONSOLE";
        boolean privileged = isOp || sender.hasPermission("tweakgen.admin") || sender.hasPermission("tweakgen.bypass");
        long cooldown = requestManager.getRemainingCooldownSeconds(requesterKey, privileged);
        if (cooldown > 0) {
            sender.sendMessage("§c[TweakGen] Please wait " + cooldown + "s before submitting another request.");
            return;
        }
        long hourlyWait = requestManager.getRemainingHourlyLimitSeconds(requesterKey, privileged);
        if (hourlyWait > 0) {
            long mins = Math.max(1, (hourlyWait + 59) / 60);
            sender.sendMessage("§c[TweakGen] Hourly limit (" + requestManager.getMaxRequestsPerHour()
                    + "/hour) reached. Try again in ~" + mins + "m.");
            return;
        }

        String prompt = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        TweakRequest req = requestManager.createRequest(sender.getName(), requesterKey, isOp, prompt);

        if (req.getStatus() == RequestStatus.PENDING_APPROVAL) {
            sender.sendMessage("§e[TweakGen] Request §f" + req.getId() + " §esubmitted and awaiting admin approval.");
            notifyAdmins("§e[TweakGen] New request §f" + req.getId() + " §efrom §f" + sender.getName()
                    + "§e: §7" + prompt + " §e(Use §f/tweak approve " + req.getId() + "§e)");
        } else {
            sender.sendMessage("§a[TweakGen] Request §f" + req.getId() + " §aqueued for the AI!");
        }
    }

    private void handleStatus(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            Optional<TweakRequest> req = requestManager.getRequest(args[1]);
            if (req.isEmpty()) {
                sender.sendMessage("§c[TweakGen] Unknown request: " + args[1]);
                return;
            }
            TweakRequest r = req.get();
            sender.sendMessage("§6[TweakGen] §f" + r.getId() + " §7[" + r.getStatus() + "] §fby " + r.getRequesterName());
            sender.sendMessage("§7Prompt: §f" + r.getPrompt());
            if (r.getTweakId() != null) {
                sender.sendMessage("§7Tweak: §a" + r.getTweakId());
            }
            if (r.getReason() != null) {
                sender.sendMessage("§7Reason: §c" + r.getReason());
            }
            return;
        }

        List<TweakRequest> all = requestManager.listRequests(null);
        if (all.isEmpty()) {
            sender.sendMessage("§7[TweakGen] No tweak requests yet.");
            return;
        }
        int start = Math.max(0, all.size() - 10);
        sender.sendMessage("§6[TweakGen] Recent requests (mode: " + requestManager.getMode().name() + "):");
        for (int i = start; i < all.size(); i++) {
            TweakRequest r = all.get(i);
            sender.sendMessage("§f- " + r.getId() + " §7[" + r.getStatus() + "] §f" + r.getRequesterName() + ": §7" + truncate(r.getPrompt(), 50));
        }
    }

    private void handleList(CommandSender sender) {
        List<TweakMeta> metas = tweakManager.listMetas();
        if (metas.isEmpty()) {
            sender.sendMessage("§7[TweakGen] No tweaks installed.");
            return;
        }
        sender.sendMessage("§6[TweakGen] Tweaks (" + metas.size() + "):");
        for (TweakMeta m : metas) {
            String state = m.isEnabled() ? "§aENABLED" : (m.isPendingLoadApproval() ? "§ePENDING_LOAD" : "§cDISABLED");
            sender.sendMessage("§f- " + m.getId() + " §7v" + m.getActiveVersion() + " [" + state + "§7] §f" + m.getName());
        }
    }

    private void handleInfo(CommandSender sender, String[] args) {
        if (!requireArg(sender, args, 2, "/tweak info <id>")) return;
        TweakMeta m = tweakManager.getMeta(args[1]);
        if (m == null) {
            sender.sendMessage("§c[TweakGen] Unknown tweak: " + args[1]);
            return;
        }
        String state = m.isEnabled() ? "§aENABLED" : (m.isPendingLoadApproval() ? "§ePENDING_LOAD" : "§cDISABLED");
        sender.sendMessage("§6[TweakGen] §f" + m.getId() + " §7[" + state + "§7]");
        sender.sendMessage("§7Name: §f" + m.getName() + " §7(v" + m.getActiveVersion() + "/" + m.getLatestVersion() + ")");
        if (m.getDescription() != null && !m.getDescription().isBlank()) {
            sender.sendMessage("§7Description: §f" + m.getDescription());
        }
        sender.sendMessage("§7Main: §f" + m.getMainClass() + " §7Author: §f" + m.getAuthor());
        if (m.getRequestId() != null) {
            sender.sendMessage("§7Request: §f" + m.getRequestId());
        }
    }

    private void handleGui(CommandSender sender) {
        if (!requireAdmin(sender)) return;
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§c[TweakGen] Only players can open the GUI.");
            return;
        }
        gui.open(player);
    }

    private void handleConfig(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak config <id> [key] [value]")) return;
        String id = args[1];
        if (tweakManager.getMeta(id) == null) {
            sender.sendMessage("§c[TweakGen] Unknown tweak: " + id);
            return;
        }
        java.nio.file.Path cfgPath = plugin.getDataFolder().toPath().resolve("tweaks").resolve(id).resolve("data").resolve("config.yml");
        org.bukkit.configuration.file.YamlConfiguration cfg = java.nio.file.Files.isRegularFile(cfgPath)
                ? org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(cfgPath.toFile())
                : new org.bukkit.configuration.file.YamlConfiguration();
        if (args.length == 2) {
            if (cfg.getKeys(true).isEmpty()) {
                sender.sendMessage("§7[TweakGen] No config keys set for " + id);
                return;
            }
            sender.sendMessage("§6[TweakGen] Config for " + id + ":");
            for (String k : cfg.getKeys(true)) {
                if (!cfg.isConfigurationSection(k)) {
                    sender.sendMessage("§f- " + k + ": §7" + cfg.get(k));
                }
            }
            return;
        }
        if (args.length == 3) {
            sender.sendMessage("§6[TweakGen] " + id + "." + args[2] + " = §f" + cfg.get(args[2]));
            return;
        }
        String rawVal = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
        Object parsed = parseScalar(rawVal);
        cfg.set(args[2], parsed);
        try {
            java.nio.file.Files.createDirectories(cfgPath.getParent());
            cfg.save(cfgPath.toFile());
            sender.sendMessage("§a[TweakGen] Set " + id + "." + args[2] + " = " + parsed);
            if (tweakManager.isLoaded(id)) {
                tweakManager.enable(id);
                sender.sendMessage("§a[TweakGen] Reloaded tweak " + id + " to apply config.");
            }
        } catch (java.io.IOException e) {
            sender.sendMessage("§c[TweakGen] Failed to save config: " + e.getMessage());
        }
    }

    private Object parseScalar(String raw) {
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        try { return Integer.parseInt(raw); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(raw); } catch (NumberFormatException ignored) {}
        return raw;
    }

    private void handleEnable(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak enable <id>")) return;
        TweakOperationResult res = tweakManager.enable(args[1]);
        sendResult(sender, res);
    }

    private void handleDisable(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak disable <id>")) return;
        TweakOperationResult res = tweakManager.disable(args[1]);
        sendResult(sender, res);
    }

    private void handleDelete(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak delete <id>")) return;
        TweakOperationResult res = tweakManager.delete(args[1]);
        sendResult(sender, res);
    }

    private void handleRollback(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak rollback <id>")) return;
        TweakOperationResult res = tweakManager.rollback(args[1]);
        sendResult(sender, res);
    }

    private void handleApprove(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak approve <requestId>")) return;
        String id = args[1];
        if (requestManager.approve(id)) {
            sender.sendMessage("§a[TweakGen] Approved request " + id + ". Queued for AI.");
            requestManager.getRequest(id).ifPresent(r -> notifyPlayer(r.getRequesterUuid(),
                    "§a[TweakGen] Your request " + id + " was approved and queued for the AI!"));
        } else {
            sender.sendMessage("§c[TweakGen] Cannot approve " + id + " (not found or not PENDING_APPROVAL).");
        }
    }

    private void handleDeny(CommandSender sender, String[] args) {
        if (!requireAdmin(sender) || !requireArg(sender, args, 2, "/tweak deny <requestId> [reason]")) return;
        String id = args[1];
        String reason = args.length >= 3
                ? String.join(" ", Arrays.copyOfRange(args, 2, args.length))
                : "Denied by admin";
        if (requestManager.deny(id, reason)) {
            sender.sendMessage("§e[TweakGen] Denied request " + id + ".");
            requestManager.getRequest(id).ifPresent(r -> notifyPlayer(r.getRequesterUuid(),
                    "§c[TweakGen] Your request " + id + " was denied: " + reason));
        } else {
            sender.sendMessage("§c[TweakGen] Cannot deny " + id + ".");
        }
    }

    private void handleMode(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) return;
        if (args.length < 2) {
            sender.sendMessage("§6[TweakGen] Current mode: §f" + requestManager.getMode().name());
            sender.sendMessage("§7Available: EVERYONE, OPS_ONLY, ADMIN_APPROVED, AI_DECIDES, PERMISSION_AND_OPS");
            return;
        }
        TweakMode mode = TweakMode.parse(args[1]);
        if (mode == null) {
            sender.sendMessage("§c[TweakGen] Invalid mode: " + args[1]);
            return;
        }
        requestManager.setMode(mode);
        plugin.getConfig().set("mode", mode.name());
        plugin.saveConfig();
        sender.sendMessage("§a[TweakGen] Mode set to " + mode.name());
    }

    private void handleReload(CommandSender sender) {
        if (!requireAdmin(sender)) return;
        plugin.reloadPluginConfig();
        sender.sendMessage("§a[TweakGen] Configuration reloaded.");
    }

    private boolean requireAdmin(CommandSender sender) {
        if (!sender.hasPermission("tweakgen.admin") && !sender.isOp()) {
            sender.sendMessage("§c[TweakGen] Admin permission (tweakgen.admin) required.");
            return false;
        }
        return true;
    }

    private boolean requireArg(CommandSender sender, String[] args, int minLen, String usage) {
        if (args.length < minLen) {
            sender.sendMessage("§cUsage: " + usage);
            return false;
        }
        return true;
    }

    private void sendResult(CommandSender sender, TweakOperationResult res) {
        if (res.errors().isEmpty()) {
            String id = res.meta() != null ? res.meta().getId() : "";
            sender.sendMessage("§a[TweakGen] " + res.status() + " " + id);
        } else {
            sender.sendMessage("§c[TweakGen] " + res.status() + ": " + String.join("; ", res.errors()));
        }
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage("§6[TweakGen] Commands:");
        sender.sendMessage("§f/tweak request <prompt> §7- Request a new tweak");
        sender.sendMessage("§f/tweak book [submit] §7- Write a long request in a Book & Quill");
        sender.sendMessage("§f/tweak status [id] §7- View request status");
        sender.sendMessage("§f/tweak list §7- List installed tweaks");
        sender.sendMessage("§f/tweak info <id> §7- Show tweak details");
        if (sender.hasPermission("tweakgen.admin") || sender.isOp()) {
            sender.sendMessage("§f/tweak gui §7- Open management chest GUI");
            sender.sendMessage("§f/tweak config <id> [key] [val] §7- Edit tweak config");
            sender.sendMessage("§f/tweak approve|deny <reqId> §7- Approve/deny pending request");
            sender.sendMessage("§f/tweak enable|disable|rollback|delete <id> §7- Manage tweaks");
            sender.sendMessage("§f/tweak mode [mode] §7- View or change request mode");
            sender.sendMessage("§f/tweak reload §7- Reload config.yml");
        }
    }

    private void notifyAdmins(String message) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isOp() || p.hasPermission("tweakgen.admin")) {
                p.sendMessage(message);
            }
        }
    }

    private void notifyPlayer(String uuidStr, String message) {
        plugin.notifyPlayer(uuidStr, message);
    }

    private String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max - 3) + "...";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean isAdmin = sender.isOp() || sender.hasPermission("tweakgen.admin");
        if (args.length == 1) {
            List<String> base = isAdmin ? ADMIN_SUBS : PLAYER_SUBS;
            return base.stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if ("book".equals(sub)) {
                return List.of("submit").stream().filter(s -> s.startsWith(args[1].toLowerCase())).toList();
            }
            if ("info".equals(sub) || (List.of("config", "enable", "disable", "unload", "delete", "rollback", "approve-load").contains(sub) && isAdmin)) {
                return tweakManager.listMetas().stream().map(TweakMeta::getId)
                        .filter(id -> id.startsWith(args[1])).toList();
            }
            if (List.of("approve", "deny", "status").contains(sub)) {
                return requestManager.listRequests(null).stream().map(TweakRequest::getId)
                        .filter(id -> id.startsWith(args[1])).toList();
            }
            if ("mode".equals(sub) && isAdmin) {
                List<String> modes = new ArrayList<>();
                for (TweakMode m : TweakMode.values()) {
                    if (m.name().startsWith(args[1].toUpperCase())) {
                        modes.add(m.name());
                    }
                }
                return modes;
            }
        }
        return List.of();
    }
}
