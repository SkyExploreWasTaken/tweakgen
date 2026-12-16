/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.command;

import dev.tweakgen.TweakGenPlugin;
import dev.tweakgen.request.RequestManager;
import dev.tweakgen.request.RequestStatus;
import dev.tweakgen.request.TweakRequest;
import dev.tweakgen.runtime.TweakManager;
import dev.tweakgen.runtime.TweakMeta;
import dev.tweakgen.runtime.TweakOperationResult;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive 54-slot chest GUI for managing tweaks and approving pending requests.
 */
public class TweakGui implements Listener {

    private static final int SIZE = 54;

    private final TweakGenPlugin plugin;
    private final TweakManager tweakManager;
    private final RequestManager requestManager;
    private final NamespacedKey keyType;
    private final NamespacedKey keyId;

    public TweakGui(TweakGenPlugin plugin, TweakManager tweakManager, RequestManager requestManager) {
        this.plugin = plugin;
        this.tweakManager = tweakManager;
        this.requestManager = requestManager;
        this.keyType = new NamespacedKey(plugin, "gui_type");
        this.keyId = new NamespacedKey(plugin, "gui_id");
    }

    public void open(Player player) {
        GuiHolder holder = new GuiHolder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, Component.text("TweakGen | Tweaks & Requests"));
        holder.inventory = inv;
        populate(inv);
        player.openInventory(inv);
    }

    private void populate(Inventory inv) {
        inv.clear();
        List<TweakMeta> tweaks = tweakManager.listMetas();
        for (int i = 0; i < Math.min(36, tweaks.size()); i++) {
            TweakMeta m = tweaks.get(i);
            Material mat = m.isEnabled() ? Material.LIME_WOOL
                    : (m.isPendingLoadApproval() ? Material.YELLOW_WOOL : Material.RED_WOOL);
            ItemStack item = new ItemStack(mat);
            ItemMeta im = item.getItemMeta();
            im.displayName(Component.text((m.isEnabled() ? "§a" : "§c") + m.getId()));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("§7Name: §f" + m.getName() + " §7(v" + m.getActiveVersion() + ")"));
            if (m.getDescription() != null && !m.getDescription().isBlank()) {
                lore.add(Component.text("§7" + m.getDescription()));
            }
            lore.add(Component.text("§eLeft-Click: §f" + (m.isEnabled() ? "Disable" : "Enable / Approve")));
            lore.add(Component.text("§6Right-Click: §fRollback"));
            im.lore(lore);
            im.getPersistentDataContainer().set(keyType, PersistentDataType.STRING, "tweak");
            im.getPersistentDataContainer().set(keyId, PersistentDataType.STRING, m.getId());
            item.setItemMeta(im);
            inv.setItem(i, item);
        }

        ItemStack divider = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta divMeta = divider.getItemMeta();
        divMeta.displayName(Component.text("§8Pending Requests ↓"));
        divider.setItemMeta(divMeta);
        for (int slot = 36; slot < 45; slot++) {
            inv.setItem(slot, divider);
        }

        List<TweakRequest> pending = requestManager.listRequests(RequestStatus.PENDING_APPROVAL);
        for (int i = 0; i < Math.min(8, pending.size()); i++) {
            TweakRequest r = pending.get(i);
            ItemStack item = new ItemStack(Material.PAPER);
            ItemMeta im = item.getItemMeta();
            im.displayName(Component.text("§e" + r.getId() + " §7by " + r.getRequesterName()));
            im.lore(List.of(
                    Component.text("§f" + r.getPrompt()),
                    Component.text("§aLeft-Click: §fApprove"),
                    Component.text("§cRight-Click: §fDeny")
            ));
            im.getPersistentDataContainer().set(keyType, PersistentDataType.STRING, "request");
            im.getPersistentDataContainer().set(keyId, PersistentDataType.STRING, r.getId());
            item.setItemMeta(im);
            inv.setItem(45 + i, item);
        }

        ItemStack info = new ItemStack(Material.NETHER_STAR);
        ItemMeta infoMeta = info.getItemMeta();
        infoMeta.displayName(Component.text("§bMode: §f" + requestManager.getMode().name()));
        infoMeta.lore(List.of(Component.text("§7Click to refresh")));
        infoMeta.getPersistentDataContainer().set(keyType, PersistentDataType.STRING, "refresh");
        info.setItemMeta(infoMeta);
        inv.setItem(53, info);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof GuiHolder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) {
            return;
        }
        var pdc = clicked.getItemMeta().getPersistentDataContainer();
        String type = pdc.get(keyType, PersistentDataType.STRING);
        String id = pdc.get(keyId, PersistentDataType.STRING);
        if (type == null) {
            return;
        }

        if ("refresh".equals(type)) {
            populate(event.getInventory());
            return;
        }

        if ("tweak".equals(type) && id != null) {
            TweakMeta meta = tweakManager.getMeta(id);
            if (meta == null) {
                populate(event.getInventory());
                return;
            }
            TweakOperationResult res;
            if (event.getClick() == ClickType.RIGHT) {
                res = tweakManager.rollback(id);
            } else {
                res = meta.isEnabled() ? tweakManager.disable(id) : tweakManager.enable(id);
            }
            player.sendMessage("§6[TweakGen] §f" + res.status() + " " + id);
            populate(event.getInventory());
            return;
        }

        if ("request".equals(type) && id != null) {
            if (event.getClick() == ClickType.RIGHT) {
                if (requestManager.deny(id, "Denied via GUI by " + player.getName())) {
                    player.sendMessage("§e[TweakGen] Denied " + id);
                }
            } else {
                if (requestManager.approve(id)) {
                    player.sendMessage("§a[TweakGen] Approved " + id);
                }
            }
            populate(event.getInventory());
        }
    }

    private static final class GuiHolder implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
