package dev.tweakgen.tweaks;

import dev.tweakgen.api.BaseTweak;
import org.bukkit.entity.Player;

public class HealCommandTweak extends BaseTweak {

    @Override
    protected void onEnable() {
        registerCommand("quickheal", "Heal yourself", (sender, cmd, label, args) -> {
            if (sender instanceof Player player) {
                player.setHealth(player.getMaxHealth());
                player.setFoodLevel(20);
                player.sendMessage("§aHealed!");
            }
            return true;
        });
        log("HealCommandTweak enabled!");
    }
}
