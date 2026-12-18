package fr.fallenlegion;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Rang classe affiche devant le pseudo dans la liste des joueurs (Tab), en partie comme au lobby :
 * le nametag peut etre masque en match, le Tab garde le rang. Rafraichi quand le rang change.
 */
public final class TabRanks {
    private TabRanks() {
    }

    /** Couleur par rang (index de rankNames) : Bronze, Argent, Or, Platine, Diamant, Elite. */
    private static final int[] COLORS = {0xCD7F32, 0xC0C0C0, 0xFFD700, 0x5FE3D6, 0x6EC6FF, 0xFF4D6D};
    private static final Map<UUID, String> SHOWN = new HashMap<>();

    static String label(UUID id) {
        StatsStore.PlayerStats st = StatsStore.peek(id);
        if (st == null) {
            return null;
        }
        return BrConfig.get().rankName(Ranks.held(st));
    }

    @SubscribeEvent
    public static void onTabName(PlayerEvent.TabListNameFormat e) {
        UUID id = e.getEntity().getUUID();
        String label = label(id);
        SHOWN.put(id, label == null ? "" : label);
        if (label == null || label.isBlank()) {
            return;
        }
        BrConfig cfg = BrConfig.get();
        int tier = cfg.rankTier(Ranks.held(StatsStore.peek(id)));
        int color = COLORS[Math.max(0, Math.min(COLORS.length - 1, tier))];
        Component base = e.getDisplayName() != null ? e.getDisplayName() : e.getEntity().getDisplayName();
        MutableComponent out = Component.literal("[" + label + "] ").withStyle(s -> s.withColor(color).withBold(false));
        e.setDisplayName(out.append(base));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        SHOWN.remove(e.getEntity().getUUID());
    }

    /** Toutes les 5 s : le Tab des joueurs dont le rang a change est renvoye. */
    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % 100 != 0) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String now = label(p.getUUID());
            if (!(now == null ? "" : now).equals(SHOWN.get(p.getUUID()))) {
                p.refreshTabListName();
            }
        }
    }
}
