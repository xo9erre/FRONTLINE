package fr.frontlinemain.net;

import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.frontlinemain.BrConfig;
import fr.frontlinemain.StatsStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Stats du joueur (par arme) + son classement + le top du classement. */
public class S2CStats {
    public record WeaponRow(ItemStack icon, Component name, int kills, int deaths) {
    }

    /** skinValue/skinSignature : propriete "textures" du profil (peuvent etre vides). */
    public record TopRow(UUID uuid, String name, int points, String tier, int tierIndex, int division, String skinValue, String skinSignature) {
    }

    public static final int TOP_SIZE = 10;

    public final List<WeaponRow> weapons;
    public final int points;
    public final String tier;
    /** 0 = pas encore classe. */
    public final int rank;
    public final int rankedKills;
    public final int rankedDeaths;
    public final int rankedMatches;
    public final List<TopRow> top;
    /** Rang (0 = Bronze...) et division (0 = I) du joueur. */
    public final int tierIndex;
    public final int division;
    /** Points du palier suivant, -1 si palier maximal. */
    public final int nextAt;
    /** Points du palier actuel. */
    public final int curAt;
    /** Armes du podium : top 1, 2, 3. */
    public final List<ItemStack> podium;

    public S2CStats(List<WeaponRow> weapons, int points, String tier, int rank, int rankedKills, int rankedDeaths,
                    int rankedMatches, List<TopRow> top, int tierIndex, int division, int curAt, int nextAt, List<ItemStack> podium) {
        this.curAt = curAt;
        this.tierIndex = tierIndex;
        this.division = division;
        this.nextAt = nextAt;
        this.podium = podium;
        this.weapons = weapons;
        this.points = points;
        this.tier = tier;
        this.rank = rank;
        this.rankedKills = rankedKills;
        this.rankedDeaths = rankedDeaths;
        this.rankedMatches = rankedMatches;
        this.top = top;
    }

    public static S2CStats build(ServerPlayer player) {
        BrConfig cfg = BrConfig.get();
        StatsStore.PlayerStats me = StatsStore.peek(player.getUUID());
        List<WeaponRow> rows = new ArrayList<>();
        if (me != null) {
            for (StatsStore.WeaponStat w : me.weapons.values()) {
                ItemStack icon = ItemStack.EMPTY;
                if (w.icon != null) {
                    try {
                        icon = ItemStack.of(TagParser.parseTag(w.icon));
                    } catch (Exception ignored) {
                    }
                }
                Component name;
                try {
                    name = w.name != null ? Component.Serializer.fromJson(w.name) : null;
                } catch (Exception e) {
                    name = null;
                }
                if (name == null) {
                    name = icon.isEmpty() ? Component.literal("?") : icon.getHoverName();
                }
                rows.add(new WeaponRow(icon, name, w.kills, w.deaths));
            }
        }
        rows.sort(Comparator.comparingInt(WeaponRow::kills).reversed().thenComparing(Comparator.comparingInt(WeaponRow::deaths)));

        List<Map.Entry<String, StatsStore.PlayerStats>> board = StatsStore.leaderboard();
        int rank = 0;
        List<TopRow> top = new ArrayList<>();
        for (int i = 0; i < board.size(); i++) {
            StatsStore.PlayerStats p = board.get(i).getValue();
            if (board.get(i).getKey().equals(player.getUUID().toString())) {
                rank = i + 1;
            }
            if (i < TOP_SIZE) {
                int ri = fr.frontlinemain.Ranks.held(p);
                top.add(new TopRow(UUID.fromString(board.get(i).getKey()), p.name, p.points, cfg.rankName(ri),
                        cfg.rankTier(ri), cfg.rankDivision(ri), p.skinValue == null ? "" : p.skinValue,
                        p.skinSignature == null ? "" : p.skinSignature));
            }
        }
        int points = me == null ? 0 : me.points;
        List<ItemStack> podium = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String id = i < cfg.podiumWeapons.size() ? cfg.podiumWeapons.get(i) : null;
            podium.add(id == null || id.isEmpty() ? ItemStack.EMPTY : TaczLoadoutBuilder.buildGunStack(id, null));
        }
        int ri = fr.frontlinemain.Ranks.held(me);
        return new S2CStats(rows, points, cfg.rankName(ri), rank,
                me == null ? 0 : me.rankedKills, me == null ? 0 : me.rankedDeaths, me == null ? 0 : me.rankedMatches, top,
                cfg.rankTier(ri), cfg.rankDivision(ri), cfg.rankThresholds()[ri], ri + 1 < cfg.rankThresholds().length ? cfg.rankThresholds()[ri + 1] : -1, podium);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(weapons.size());
        for (WeaponRow r : weapons) {
            buf.writeItem(r.icon());
            buf.writeComponent(r.name());
            buf.writeVarInt(r.kills());
            buf.writeVarInt(r.deaths());
        }
        buf.writeVarInt(points);
        buf.writeUtf(tier);
        buf.writeVarInt(rank);
        buf.writeVarInt(rankedKills);
        buf.writeVarInt(rankedDeaths);
        buf.writeVarInt(rankedMatches);
        buf.writeVarInt(top.size());
        for (TopRow t : top) {
            buf.writeUUID(t.uuid());
            buf.writeUtf(t.name());
            buf.writeVarInt(t.points());
            buf.writeUtf(t.tier());
            buf.writeVarInt(t.tierIndex());
            buf.writeVarInt(t.division());
            buf.writeUtf(t.skinValue(), 32767);
            buf.writeUtf(t.skinSignature(), 32767);
        }
        buf.writeVarInt(tierIndex);
        buf.writeVarInt(division);
        buf.writeVarInt(curAt);
        buf.writeVarInt(nextAt + 1);
        buf.writeVarInt(podium.size());
        for (ItemStack it : podium) {
            buf.writeItem(it);
        }
    }

    public static S2CStats decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<WeaponRow> weapons = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            weapons.add(new WeaponRow(buf.readItem(), buf.readComponent(), buf.readVarInt(), buf.readVarInt()));
        }
        int points = buf.readVarInt();
        String tier = buf.readUtf();
        int rank = buf.readVarInt();
        int rk = buf.readVarInt();
        int rd = buf.readVarInt();
        int rm = buf.readVarInt();
        int t = buf.readVarInt();
        List<TopRow> top = new ArrayList<>();
        for (int i = 0; i < t; i++) {
            top.add(new TopRow(buf.readUUID(), buf.readUtf(), buf.readVarInt(), buf.readUtf(), buf.readVarInt(),
                    buf.readVarInt(), buf.readUtf(32767), buf.readUtf(32767)));
        }
        int tierIndex = buf.readVarInt();
        int division = buf.readVarInt();
        int curAt = buf.readVarInt();
        int nextAt = buf.readVarInt() - 1;
        int pn = buf.readVarInt();
        List<ItemStack> podium = new ArrayList<>();
        for (int i = 0; i < pn; i++) {
            podium.add(buf.readItem());
        }
        return new S2CStats(weapons, points, tier, rank, rk, rd, rm, top, tierIndex, division, curAt, nextAt, podium);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.frontlinemain.client.ClientStats.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
