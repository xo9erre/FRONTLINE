package fr.frontlinemain;

import com.codmatchmaking.progression.ProgressionManager;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Gains communs : XP codmatchmaking et commandes serveur configurables. */
public final class Grants {
    private Grants() {
    }

    /** Ajoute de l'XP de progression codmatchmaking (niveaux, deblocages). */
    public static void xp(ServerPlayer player, int amount) {
        if (player == null || amount <= 0) {
            return;
        }
        ProgressionManager pm = ProgressionManager.getInstance();
        boolean up = pm.getOrCreate(player.getUUID()).addXp(amount);
        pm.save(player.getUUID());
        pm.syncToPlayer(player);
        if (up) {
            player.sendSystemMessage(Component.literal("NIVEAU SUPERIEUR ! Niveau "
                    + pm.getOrCreate(player.getUUID()).getLevel()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
    }

    /**
     * Lance des commandes en tant que serveur. Remplace {player} et les cles de {@code vars}
     * ({weapon}, {tier}...). Les commandes vides sont ignorees.
     */
    public static void commands(MinecraftServer server, List<String> commands, String player, Map<String, String> vars) {
        if (server == null || commands == null) {
            return;
        }
        for (String raw : commands) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String cmd = raw.replace("{player}", player == null ? "" : player);
            if (vars != null) {
                for (Map.Entry<String, String> e : vars.entrySet()) {
                    cmd = cmd.replace("{" + e.getKey() + "}", e.getValue());
                }
            }
            if (cmd.startsWith("/")) {
                cmd = cmd.substring(1);
            }
            try {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
            } catch (Exception e) {
                FrontlineMain.LOGGER.warn("[frontlinemain] commande en echec : {}", cmd, e);
            }
        }
    }
}
