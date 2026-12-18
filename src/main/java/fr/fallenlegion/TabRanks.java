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
 * Logo du rang classe affiche devant le pseudo dans la liste des joueurs (Tab), en partie comme au lobby :
 * le nametag peut etre masque en match, le Tab garde le rang. Rafraichi quand le rang change.
 */
public final class TabRanks {
    private TabRanks() {
    }

    /** Couleur par rang (index de rankNames) : Bronze, Argent, Or, Platine, Diamant, Elite. */
    private static final int[] COLORS = {0xCD7F32, 0xC0C0C0, 0xFFD700, 0x5FE3D6, 0x6EC6FF, 0xFF4D6D};
    private static final Map<UUID, String> SHOWN = new HashMap<>();
    private static final net.minecraft.resources.ResourceLocation FONT = new net.minecraft.resources.ResourceLocation("fallenlegion", "ranks");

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
        String clan = Clans.tag(id);
        if (label == null || label.isBlank()) {
            if (clan != null) {
                Component base = e.getDisplayName() != null ? e.getDisplayName() : e.getEntity().getDisplayName();
                e.setDisplayName(Component.empty().append(clanTag(clan)).append(base));
            }
            return;
        }
        BrConfig cfg = BrConfig.get();
        int held = Ranks.held(StatsStore.peek(id));
        int tier = cfg.rankTier(held);
        int div = cfg.rankDivision(held);
        Component base = e.getDisplayName() != null ? e.getDisplayName() : e.getEntity().getDisplayName();
        MutableComponent out;
        if (tier >= 0 && tier < 6 && div >= 0 && div < 3) {
            // Logo du rang (police fallenlegion:ranks, memes images que le menu STATS).
            // Racine vide : le logo, l'espace et le pseudo sont freres. Sinon le pseudo herite de la
            // police des logos (qui n'a pas de lettres) et s'affiche en rectangles blancs.
            out = Component.empty()
                    .append(Component.literal(String.valueOf((char) (0xE100 + tier * 3 + div)))
                            .withStyle(s -> s.withFont(FONT).withColor(0xFFFFFF)))
                    .append(Component.literal(" "));
        } else {
            int color = COLORS[Math.max(0, Math.min(COLORS.length - 1, tier))];
            out = Component.literal("[" + label + "] ").withStyle(s -> s.withColor(color));
        }
        if (clan != null) {
            out.append(clanTag(clan));
        }
        e.setDisplayName(out.append(base));
    }

    /** "[TAG] " en vert, police normale. */
    private static Component clanTag(String tag) {
        return Component.literal("[" + tag + "] ").withStyle(s -> s.withColor(0x8FD14F));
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
