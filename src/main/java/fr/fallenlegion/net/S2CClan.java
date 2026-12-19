package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du menu CLAN. open = ouvrir l'ecran (commande /clan). tag vide = sans clan. */
public class S2CClan {
    public record Member(String name, boolean online, boolean leader, int points) {
    }

    public record Invite(String tag, String name, String from) {
    }

    public record Objective(String label, int progress, int target) {
    }

    public record Top(String tag, String name, int members, int wins, int kills) {
    }

    public boolean open;
    public String tag = "";
    public String name = "";
    public boolean leader;
    public int rank;
    public int wins;
    public int kills;
    public int max;
    public List<Member> members = new ArrayList<>();
    public List<Invite> invites = new ArrayList<>();
    public List<Top> top = new ArrayList<>();
    public List<String> free = new ArrayList<>();
    public List<Objective> objectives = new ArrayList<>();
    /** Temps avant la remise a zero des objectifs, XP par objectif, caisse quand tout est fait. */
    public String reset = "";
    public int objectiveXp;
    public String objectiveCase = "";
    public String message = "";
    public boolean ok;

    public boolean inClan() {
        return !tag.isEmpty();
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(open);
        b.writeUtf(tag, 8);
        b.writeUtf(name, 64);
        b.writeBoolean(leader);
        b.writeVarInt(rank);
        b.writeVarInt(wins);
        b.writeVarInt(kills);
        b.writeVarInt(max);
        b.writeVarInt(members.size());
        for (Member m : members) {
            b.writeUtf(m.name(), 32);
            b.writeBoolean(m.online());
            b.writeBoolean(m.leader());
            b.writeVarInt(m.points());
        }
        b.writeVarInt(invites.size());
        for (Invite i : invites) {
            b.writeUtf(i.tag(), 8);
            b.writeUtf(i.name(), 64);
            b.writeUtf(i.from(), 32);
        }
        b.writeVarInt(top.size());
        for (Top t : top) {
            b.writeUtf(t.tag(), 8);
            b.writeUtf(t.name(), 64);
            b.writeVarInt(t.members());
            b.writeVarInt(t.wins());
            b.writeVarInt(t.kills());
        }
        b.writeVarInt(free.size());
        for (String f : free) {
            b.writeUtf(f, 32);
        }
        b.writeVarInt(objectives.size());
        for (Objective o : objectives) {
            b.writeUtf(o.label(), 64);
            b.writeVarInt(o.progress());
            b.writeVarInt(o.target());
        }
        b.writeUtf(reset, 32);
        b.writeVarInt(objectiveXp);
        b.writeUtf(objectiveCase, 64);
        b.writeUtf(message, 256);
        b.writeBoolean(ok);
    }

    public static S2CClan decode(FriendlyByteBuf b) {
        S2CClan s = new S2CClan();
        s.open = b.readBoolean();
        s.tag = b.readUtf(8);
        s.name = b.readUtf(64);
        s.leader = b.readBoolean();
        s.rank = b.readVarInt();
        s.wins = b.readVarInt();
        s.kills = b.readVarInt();
        s.max = b.readVarInt();
        int n = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < n; i++) {
            s.members.add(new Member(b.readUtf(32), b.readBoolean(), b.readBoolean(), b.readVarInt()));
        }
        n = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < n; i++) {
            s.invites.add(new Invite(b.readUtf(8), b.readUtf(64), b.readUtf(32)));
        }
        n = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < n; i++) {
            s.top.add(new Top(b.readUtf(8), b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readVarInt()));
        }
        n = Math.min(b.readVarInt(), 200);
        for (int i = 0; i < n; i++) {
            s.free.add(b.readUtf(32));
        }
        n = Math.min(b.readVarInt(), 16);
        for (int i = 0; i < n; i++) {
            s.objectives.add(new Objective(b.readUtf(64), b.readVarInt(), b.readVarInt()));
        }
        s.reset = b.readUtf(32);
        s.objectiveXp = b.readVarInt();
        s.objectiveCase = b.readUtf(64);
        s.message = b.readUtf(256);
        s.ok = b.readBoolean();
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.ClanScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
