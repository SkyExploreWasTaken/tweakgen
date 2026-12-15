package dev.tweakgen.tweaks;

import dev.tweakgen.api.BaseTweak;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;

public class IceBoostTweak extends BaseTweak implements Listener {

    @Override
    protected void onEnable() {
        registerListener(this);
        log("IceBoostTweak enabled!");
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player.getLocation().subtract(0, 1, 0).getBlock().getType() == Material.ICE) {
            Vector vel = player.getLocation().getDirection().multiply(0.6);
            vel.setY(player.getVelocity().getY());
            player.setVelocity(vel);
        }
    }
}
