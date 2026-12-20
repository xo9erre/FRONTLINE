package fr.fallenlegion.net;

import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.fallenlegion.BrConfig;
import fr.fallenlegion.StatsStore;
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
    public record WeaponRow(ItemStack icon, Component name, int kills, int deaths, String camo, int camoRgb) {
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

    /** Defis du jour / de la semaine. */
    public record ChallengeRow(String text, int progress, int target, boolean weekly, int xp) {
    }

    public List<ChallengeRow> challenges = new ArrayList<>();
    /** Quetes speciales decouvertes (les autres restent cachees : seul leur nombre est envoye). */
    public record QuestObjective(String text, int progress, int target) {
    }

    public record QuestRow(String name, String reward, String icon, boolean done, boolean hard, boolean locked, boolean secret, List<QuestObjective> objectives) {
    }

    public List<QuestRow> quests = new ArrayList<>();
    public int questsTotal;
    public int questsHidden;
    public String dailyLeft = "";
    public String weeklyLeft = "";
    public String season = "";
    public int seasonBest = -1;
    public List<String> badges = new ArrayList<>();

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
            for (Map.Entry<String, StatsStore.WeaponStat> we : me.weapons.entrySet()) {
                StatsStore.WeaponStat w = we.getValue();
                ItemStack icon = ItemStack.EMPTY;
                if (w.icon != null) {
                    try {
                        icon = ItemStack.of(TagParser.parseTag(w.icon));
                    } catch (Exception ignored) {
                    }
                }
                Component name;
                // Arme TaCZ : nom du gun pack (les anciens noms enregistres sont souvent "Modern Kinetic Gun").
                String tk = icon.isEmpty() ? null : fr.fallenlegion.WeaponNames.translationKey(icon);
                try {
                    name = tk != null ? Component.translatable(tk) : w.name != null ? Component.Serializer.fromJson(w.name) : null;
                } catch (Exception e) {
                    name = null;
                }
                if (name == null) {
                    name = icon.isEmpty() ? Component.literal("?") : icon.getHoverName();
                }
                rows.add(new WeaponRow(icon, name, w.kills, w.deaths, fr.fallenlegion.Camos.tierName(we.getKey(), w.kills),
                        fr.fallenlegion.Camos.tierRgb(we.getKey(), w.kills)));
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
                int ri = fr.fallenlegion.Ranks.held(p);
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
        int ri = fr.fallenlegion.Ranks.held(me);
        S2CStats out = new S2CStats(rows, points, cfg.rankName(ri), rank,
                me == null ? 0 : me.rankedKills, me == null ? 0 : me.rankedDeaths, me == null ? 0 : me.rankedMatches, top,
                cfg.rankTier(ri), cfg.rankDivision(ri), cfg.rankThresholds()[ri], ri + 1 < cfg.rankThresholds().length ? cfg.rankThresholds()[ri + 1] : -1, podium);
        for (fr.fallenlegion.Challenges.Row r : fr.fallenlegion.Challenges.rows(player.getUUID())) {
            out.challenges.add(new ChallengeRow(r.text(), r.progress(), r.target(), r.weekly(), r.xp()));
        }
        for (fr.fallenlegion.Quests.Row r : fr.fallenlegion.Quests.rows(player.getUUID())) {
            List<QuestObjective> objs = new ArrayList<>();
            for (fr.fallenlegion.Quests.Objective o : r.objectives()) {
                objs.add(new QuestObjective(o.text(), o.progress(), o.target()));
            }
            out.quests.add(new QuestRow(r.name(), r.reward(), r.icon(), r.done(), r.hard(), r.locked(), r.secret(), objs));
        }
        out.questsTotal = fr.fallenlegion.Quests.total();
        out.questsHidden = fr.fallenlegion.Quests.hidden(player.getUUID());
        out.dailyLeft = fr.fallenlegion.Challenges.timeLeft(false);
        out.weeklyLeft = fr.fallenlegion.Challenges.timeLeft(true);
        out.season = fr.fallenlegion.Seasons.enabled() ? fr.fallenlegion.Seasons.label() : "";
        if (me != null) {
            out.seasonBest = me.seasonBest == null ? -1 : me.seasonBest;
            out.badges.addAll(me.badges);
            if (!out.season.isEmpty() && out.seasonBest >= 0 && out.seasonBest < cfg.rankThresholds().length) {
                out.season += "  |  Meilleur : " + cfg.rankName(out.seasonBest);
            }
        }
        return out;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(weapons.size());
        for (WeaponRow r : weapons) {
            buf.writeItem(r.icon());
            buf.writeComponent(r.name());
            buf.writeVarInt(r.kills());
            buf.writeVarInt(r.deaths());
            buf.writeUtf(r.camo());
            buf.writeInt(r.camoRgb());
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
        buf.writeVarInt(challenges.size());
        for (ChallengeRow c : challenges) {
            buf.writeUtf(c.text());
            buf.writeVarInt(c.progress());
            buf.writeVarInt(c.target());
            buf.writeBoolean(c.weekly());
            buf.writeVarInt(c.xp());
        }
        buf.writeVarInt(quests.size());
        for (QuestRow q : quests) {
            buf.writeUtf(q.name());
            buf.writeUtf(q.reward());
            buf.writeUtf(q.icon());
            buf.writeBoolean(q.done());
            buf.writeBoolean(q.hard());
            buf.writeBoolean(q.locked());
            buf.writeBoolean(q.secret());
            buf.writeVarInt(q.objectives().size());
            for (QuestObjective o : q.objectives()) {
                buf.writeUtf(o.text());
                buf.writeVarInt(o.progress());
                buf.writeVarInt(o.target());
            }
        }
        buf.writeVarInt(questsTotal);
        buf.writeVarInt(questsHidden);
        buf.writeUtf(dailyLeft);
        buf.writeUtf(weeklyLeft);
        buf.writeUtf(season);
        buf.writeVarInt(seasonBest + 1);
        buf.writeVarInt(badges.size());
        for (String b : badges) {
            buf.writeUtf(b);
        }
    }

    public static S2CStats decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<WeaponRow> weapons = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            weapons.add(new WeaponRow(buf.readItem(), buf.readComponent(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readInt()));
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
        S2CStats out = new S2CStats(weapons, points, tier, rank, rk, rd, rm, top, tierIndex, division, curAt, nextAt, podium);
        int cn = buf.readVarInt();
        for (int i = 0; i < cn; i++) {
            out.challenges.add(new ChallengeRow(buf.readUtf(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readVarInt()));
        }
        int qn = buf.readVarInt();
        for (int i = 0; i < qn; i++) {
            String name = buf.readUtf();
            String reward = buf.readUtf();
            String icon = buf.readUtf();
            boolean done = buf.readBoolean();
            boolean hard = buf.readBoolean();
            boolean locked = buf.readBoolean();
            boolean secret = buf.readBoolean();
            int on = buf.readVarInt();
            List<QuestObjective> objs = new ArrayList<>();
            for (int j = 0; j < on; j++) {
                objs.add(new QuestObjective(buf.readUtf(), buf.readVarInt(), buf.readVarInt()));
            }
            out.quests.add(new QuestRow(name, reward, icon, done, hard, locked, secret, objs));
        }
        out.questsTotal = buf.readVarInt();
        out.questsHidden = buf.readVarInt();
        out.dailyLeft = buf.readUtf();
        out.weeklyLeft = buf.readUtf();
        out.season = buf.readUtf();
        out.seasonBest = buf.readVarInt() - 1;
        int bn = buf.readVarInt();
        for (int i = 0; i < bn; i++) {
            out.badges.add(buf.readUtf());
        }
        return out;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.ClientStats.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
