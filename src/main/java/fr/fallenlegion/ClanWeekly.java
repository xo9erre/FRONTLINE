package fr.fallenlegion;

import fr.fallenlegion.net.S2CClan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Objectifs de clan hebdomadaires : 3 objectifs communs tires chaque lundi (les memes pour tous les clans),
 * compteur partage entre les membres, cible proportionnelle a la taille du clan (2 membres minimum).
 * Chaque objectif atteint : XP pour chaque membre present a ce moment. Les 3 : une caisse en plus.
 * Un membre hors ligne recoit sa recompense a sa prochaine connexion.
 */
public final class ClanWeekly {
    private ClanWeekly() {
    }

    public static final int XP = 400;
    public static final String CASE = "arsenal";
    private static final int COUNT = 3;
    private static final String ALL = "*";

    record Obj(String id, Challenges.Type type, int perMember, String label) {
    }

    private static final List<Obj> POOL = List.of(
            new Obj("kills", Challenges.Type.KILLS, 50, "kills"),
            new Obj("wins", Challenges.Type.WINS, 3, "victoires"),
            new Obj("matches", Challenges.Type.MATCHES, 8, "parties terminées"),
            new Obj("waves", Challenges.Type.COOP_WAVES, 12, "vagues en Survie"),
            new Obj("ranked", Challenges.Type.RANKED_KILLS, 20, "kills en ranked"),
            new Obj("infected", Challenges.Type.INFECTED_SURVIVE, 3, "survies en Infecté"),
            new Obj("knife", Challenges.Type.KNIFE_KILLS, 5, "kills au couteau"));

    private static String cachedWeek;
    private static List<Obj> cached;

    static synchronized List<Obj> active() {
        String w = Challenges.weekKey();
        if (!w.equals(cachedWeek)) {
            List<Obj> copy = new ArrayList<>(POOL);
            Collections.shuffle(copy, new Random(w.hashCode() * 31L + 7));
            cached = List.copyOf(copy.subList(0, COUNT));
            cachedWeek = w;
        }
        return cached;
    }

    static int target(Obj o, Clans.Clan c) {
        return o.perMember() * Math.max(2, c.members.size());
    }

    /** Remet a zero si la semaine a change. Appele sous le verrou de Clans. */
    static void ensureWeek(Clans.Clan c) {
        String w = Challenges.weekKey();
        if (c.weekly == null) {
            c.weekly = new HashMap<>();
        }
        if (c.contrib == null) {
            c.contrib = new HashMap<>();
        }
        if (c.done == null) {
            c.done = new ArrayList<>();
        }
        if (!w.equals(c.week)) {
            c.week = w;
            c.weekly.clear();
            c.contrib.clear();
            c.done.clear();
            Clans.markDirty();
        }
    }

    static void onProgress(ServerPlayer p, Challenges.Type type, int amount) {
        List<String> reached = new ArrayList<>();
        boolean all = false;
        Clans.Clan c;
        synchronized (Clans.class) {
            c = Clans.of(p.getUUID());
            if (c == null) {
                return;
            }
            ensureWeek(c);
            String me = p.getUUID().toString();
            for (Obj o : active()) {
                if (o.type() != type || c.done.contains(o.id())) {
                    continue;
                }
                int t = target(o, c);
                int before = c.weekly.getOrDefault(o.id(), 0);
                int after = Math.min(t, before + amount);
                c.weekly.put(o.id(), after);
                c.contrib.merge(me, after - before, Integer::sum);
                Clans.markDirty();
                if (after >= t) {
                    c.done.add(o.id());
                    reached.add(t + " " + o.label());
                }
            }
            if (!reached.isEmpty()) {
                all = active().stream().allMatch(o -> c.done.contains(o.id())) && !c.done.contains(ALL);
                if (all) {
                    c.done.add(ALL);
                }
            }
        }
        if (reached.isEmpty()) {
            return;
        }
        MinecraftServer server = p.getServer();
        List<String> members;
        synchronized (Clans.class) {
            members = new ArrayList<>(c.members);
        }
        for (String label : reached) {
            for (String m : members) {
                reward(server, m, "xp");
            }
            announce(server, members, "Objectif de la semaine atteint : " + label + ". +" + XP + " XP pour chaque membre.");
        }
        if (all) {
            for (String m : members) {
                reward(server, m, "case");
            }
            announce(server, members, "Les " + COUNT + " objectifs de la semaine sont faits : " + CaseBridge.caseName(CASE) + " pour chaque membre !");
        }
    }

    private static void announce(MinecraftServer server, List<String> members, String msg) {
        Component line = Component.literal("[CLAN] ").withStyle(s -> s.withColor(0x8FD14F).withBold(true))
                .append(Component.literal(msg).withStyle(ChatFormatting.GOLD));
        for (String m : members) {
            ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(m));
            if (o != null) {
                o.sendSystemMessage(line);
                Clans.send(o, "", true, false);
            }
        }
    }

    /** Donne la recompense tout de suite si le membre est en ligne, sinon la met de cote. */
    private static void reward(MinecraftServer server, String uuid, String kind) {
        ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(uuid));
        if (o != null) {
            give(o, kind);
            return;
        }
        synchronized (Clans.class) {
            Clans.data().owed.computeIfAbsent(uuid, k -> new ArrayList<>()).add(kind);
            Clans.markDirty();
        }
    }

    private static void give(ServerPlayer p, String kind) {
        if (kind.equals("case")) {
            Crates.give(p, CASE, "objectifs de clan de la semaine");
        } else {
            Grants.xp(p, XP);
            Chat.send(p, Chat.Tag.XP, Chat.text("+" + XP + " XP · objectif de clan"));
        }
    }

    static void payOwed(ServerPlayer p) {
        List<String> owed;
        synchronized (Clans.class) {
            owed = Clans.data().owed.remove(p.getUUID().toString());
            if (owed != null) {
                Clans.markDirty();
            }
        }
        if (owed != null) {
            for (String k : owed) {
                give(p, k);
            }
        }
    }

    /** Remplit le paquet du menu. Appele sous le verrou de Clans. */
    static void fill(S2CClan s, Clans.Clan c) {
        for (Obj o : active()) {
            int t = target(o, c);
            int prog = c.done.contains(o.id()) ? Math.max(t, c.weekly.getOrDefault(o.id(), 0)) : c.weekly.getOrDefault(o.id(), 0);
            s.objectives.add(new S2CClan.Objective(o.label(), prog, Math.max(t, prog)));
        }
        s.reset = Challenges.timeLeft(true);
        s.objectiveXp = XP;
        s.objectiveCase = CaseBridge.caseName(CASE);
    }
}
