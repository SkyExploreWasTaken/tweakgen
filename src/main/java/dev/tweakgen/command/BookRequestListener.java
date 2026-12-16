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
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Lets players write long, multi-page tweak requests inside a Minecraft Book &amp; Quill.
 * Signing the tagged TweakGen Request Book (or running {@code /tweak book submit}) submits the prompt.
 */
public class BookRequestListener implements Listener {

    private final TweakGenPlugin plugin;
    private final RequestManager requestManager;
    private final NamespacedKey bookTagKey;

    public BookRequestListener(TweakGenPlugin plugin, RequestManager requestManager) {
        this.plugin = plugin;
        this.requestManager = requestManager;
        this.bookTagKey = new NamespacedKey(plugin, "request_book");
    }

    public void giveRequestBook(Player player) {
        ItemStack book = new ItemStack(Material.WRITABLE_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.displayName(Component.text("§6TweakGen Request Book"));
        meta.lore(List.of(
                Component.text("§7Write your tweak request across pages."),
                Component.text("§eSign the book (any title) to submit!"),
                Component.text("§8Or run /tweak book submit while holding it.")
        ));
        meta.getPersistentDataContainer().set(bookTagKey, PersistentDataType.BYTE, (byte) 1);
        book.setItemMeta(meta);

        ItemStack inHand = player.getInventory().getItemInMainHand();
        if (inHand.getType() == Material.AIR) {
            player.getInventory().setItemInMainHand(book);
        } else {
            player.getInventory().addItem(book);
        }
        player.sendMessage("§a[TweakGen] Given you a §6TweakGen Request Book§a. Write your prompt and §eSign§a it to submit!");
    }

    public void submitHeldBook(Player player) {
        ItemStack inHand = player.getInventory().getItemInMainHand();
        if (inHand.getType() != Material.WRITABLE_BOOK && inHand.getType() != Material.WRITTEN_BOOK) {
            player.sendMessage("§c[TweakGen] Hold a Book & Quill (or Written Book) in your main hand, or run /tweak book.");
            return;
        }
        if (!(inHand.getItemMeta() instanceof BookMeta meta)) {
            return;
        }
        String prompt = extractPrompt(meta);
        if (submitPrompt(player, prompt) && isTaggedRequestBook(meta)) {
            player.getInventory().setItemInMainHand(null);
        }
    }

    @EventHandler
    public void onBookEdit(PlayerEditBookEvent event) {
        if (!event.isSigning()) {
            return;
        }
        BookMeta prev = event.getPreviousBookMeta();
        if (!isTaggedRequestBook(prev)) {
            return;
        }
        Player player = event.getPlayer();
        String prompt = extractPrompt(event.getNewBookMeta());
        if (submitPrompt(player, prompt)) {
            event.setCancelled(true);
            int slot = event.getSlot();
            Bukkit.getScheduler().runTask(plugin, () -> {
                ItemStack current = player.getInventory().getItem(slot);
                if (current != null && (current.getType() == Material.WRITABLE_BOOK || current.getType() == Material.WRITTEN_BOOK)) {
                    player.getInventory().setItem(slot, null);
                }
            });
        }
    }

    private boolean isTaggedRequestBook(BookMeta meta) {
        return meta != null && meta.getPersistentDataContainer().has(bookTagKey, PersistentDataType.BYTE);
    }

    private String extractPrompt(BookMeta meta) {
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        return meta.pages().stream()
                .map(plain::serialize)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining("\n"));
    }

    private boolean submitPrompt(Player player, String prompt) {
        if (prompt.isBlank()) {
            player.sendMessage("§c[TweakGen] Your request book is empty.");
            return false;
        }
        boolean isOp = player.isOp();
        boolean hasPerm = player.hasPermission("tweakgen.request");
        TweakMode mode = requestManager.getMode();
        if (!mode.canSubmit(isOp, hasPerm)) {
            player.sendMessage("§c[TweakGen] You do not have permission to request tweaks in mode " + mode.name() + ".");
            return false;
        }
        String key = player.getUniqueId().toString();
        boolean privileged = isOp || player.hasPermission("tweakgen.admin") || player.hasPermission("tweakgen.bypass");
        long cooldown = requestManager.getRemainingCooldownSeconds(key, privileged);
        if (cooldown > 0) {
            player.sendMessage("§c[TweakGen] Please wait " + cooldown + "s before submitting another request.");
            return false;
        }
        long hourlyWait = requestManager.getRemainingHourlyLimitSeconds(key, privileged);
        if (hourlyWait > 0) {
            long mins = Math.max(1, (hourlyWait + 59) / 60);
            player.sendMessage("§c[TweakGen] Hourly limit (" + requestManager.getMaxRequestsPerHour()
                    + "/hour) reached. Try again in ~" + mins + "m.");
            return false;
        }

        TweakRequest req = requestManager.createRequest(player.getName(), key, isOp, prompt);
        if (req.getStatus() == RequestStatus.PENDING_APPROVAL) {
            player.sendMessage("§e[TweakGen] Request §f" + req.getId() + " §esubmitted via book and awaiting admin approval.");
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.isOp() || p.hasPermission("tweakgen.admin")) {
                    p.sendMessage("§e[TweakGen] New book request §f" + req.getId() + " §efrom §f" + player.getName()
                            + " §e(Use §f/tweak approve " + req.getId() + "§e)");
                }
            }
        } else {
            player.sendMessage("§a[TweakGen] Book request §f" + req.getId() + " §aqueued for the AI! (" + prompt.length() + " chars)");
        }
        return true;
    }
}
