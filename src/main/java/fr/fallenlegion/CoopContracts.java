package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.map.SpawnPoint;
import com.mojang.brigadier.CommandDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Contrats de la Survie : une mission toutes les 2 vagues, a remplir pendant la vague.
 *  - ELITE : un monstre renforce, visible a travers les murs, a tuer dans les 60 s ;
 *  - ZONE : tenir une zone (au moins un joueur dedans) 30 s au total pendant la vague ;
 *  - INTACT : finir la vague sans que l'equipe perde de vie.
 * Le contrat est propose pendant la pause qui precede la vague : chaque joueur l'accepte pour lui
 * (/contrat accepter, jusqu'a 10 s apres le debut de la vague). Seuls ceux qui ont accepte touchent
 * la prime (argent Survie et XP, multipliees par la difficulte) ; un contrat rate coute une vie
 * d'equipe. Personne n'accepte : pas de contrat.
 */
final class CoopContracts {
    private CoopContracts() {
    }

    enum Type {
        ELITE("Élite marquée", "tuer l'élite en surbrillance dans les 60 s"),
        ZONE("Défendre un point", "tenir la zone rouge 30 s au total"),
        INTACT("Sans dégâts", "finir la vague sans perdre de vie");

        final String label;
        final String goal;

        Type(String label, String goal) {
            this.label = label;
            this.goal = goal;
        }
    }

    static final int EVERY = 2;
    private static final int ELITE_TICKS = 20 * 60;
    private static final int ZONE_GOAL = 20 * 30;
    private static final double ZONE_RADIUS = 4.0;
    private static final int COINS = 25;
    private static final int XP = 150;
    /** Fenetre d'acceptation apres le debut de la vague. */
    private static final int LATE_TICKS = 20 * 10;

    /** Fin de vague : propose le contrat de la vague suivante si elle en porte un. */
    static void offer(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        reset(m);
        int next = m.wave + 1;
        if (next < 2 || next % EVERY != 0 || players.isEmpty()) {
            return;
        }
        Type[] all = Type.values();
        Type t = all[players.get(0).getRandom().nextInt(all.length)];
        if (t == Type.ZONE) {
            List<SpawnPoint> sp = s.getMapDefinition().getSoloSpawns();
            if (sp.isEmpty()) {
                t = Type.INTACT;
            } else {
                SpawnPoint p = sp.get(players.get(0).getRandom().nextInt(sp.size()));
                m.zone = new Vec3(p.getX(), p.getY(), p.getZ());
            }
        }
        m.contract = t;
        Component msg = Component.literal("CONTRAT (vague " + next + ") : " + t.label).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                .append(Component.literal(" · " + t.goal + ". Prime : " + coins(m) + " $ et " + xp(m)
                        + " XP pour ceux qui acceptent. Échec : -1 vie d'équipe. ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("[ACCEPTER]").withStyle(st -> st.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/contrat accepter"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Accepter le contrat")))));
        for (ServerPlayer p : players) {
            p.sendSystemMessage(msg);
        }
    }

    private static void reset(CoopManager.Match m) {
        m.contract = null;
        m.contractState = 0;
        m.contractAccepted.clear();
        m.elite = null;
        m.livesLost = 0;
        m.zoneTicks = 0;
        m.zone = null;
    }

    /** Debut de vague : le contrat propose demarre (les retardataires ont encore 10 s). */
    static void onWaveStart(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        m.livesLost = 0;
        m.zoneTicks = 0;
        if (m.contract == null) {
            return;
        }
        if (m.contractAccepted.isEmpty()) {
            CoopManager.say(s, Component.literal("Contrat en attente : " + m.contract.label + ", encore 10 s pour accepter.")
                    .withStyle(ChatFormatting.DARK_AQUA));
        } else {
            CoopManager.say(s, Component.literal("CONTRAT EN COURS : " + m.contract.label + " · " + names(m)).withStyle(ChatFormatting.AQUA));
        }
    }

    private static boolean engaged(CoopManager.Match m) {
        return m.contract != null && m.contractState == 0 && !m.contractAccepted.isEmpty();
    }

    private static String names(CoopManager.Match m) {
        List<String> out = new ArrayList<>();
        for (UUID id : m.contractAccepted) {
            ServerPlayer p = CoopManager.onlinePlayer(id);
            if (p != null) {
                out.add(p.getName().getString());
            }
        }
        return String.join(", ", out);
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("contrat").then(Commands.literal("accepter").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
            CoopManager.Match m = CoopManager.match(s);
            if (m == null || m.over || m.contract == null || m.contractState != 0) {
                p.sendSystemMessage(Component.literal("Aucun contrat à accepter.").withStyle(ChatFormatting.RED));
                return 0;
            }
            boolean running = m.toSpawn > 0 || !m.mobs.isEmpty() || m.waveTicks > 0;
            boolean contractWave = m.wave % EVERY == 0 && running;
            if (contractWave && m.waveTicks > LATE_TICKS) {
                p.sendSystemMessage(Component.literal("Trop tard, la vague a commencé.").withStyle(ChatFormatting.RED));
                return 0;
            }
            if (!m.contractAccepted.add(p.getUUID())) {
                p.sendSystemMessage(Component.literal("Contrat déjà accepté.").withStyle(ChatFormatting.GRAY));
                return 0;
            }
            CoopManager.say(s, Component.literal(p.getName().getString()).withStyle(ChatFormatting.AQUA)
                    .append(Component.literal(" accepte le contrat " + m.contract.label + ".").withStyle(ChatFormatting.GRAY)));
            return 1;
        })));
    }

    private static int coins(CoopManager.Match m) {
        return (int) Math.round(COINS * m.diff.reward);
    }

    private static int xp(CoopManager.Match m) {
        return (int) Math.round(XP * m.diff.reward);
    }

    /** Premier monstre d'une vague a contrat ELITE : il devient l'elite. */
    static void onMobSpawned(CoopManager.Match m, Mob mob) {
        if (m.contract != Type.ELITE || m.elite != null || !engaged(m)
                || mob.getType() == net.minecraft.world.entity.EntityType.RAVAGER) {
            return;
        }
        AttributeInstance hp = mob.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            hp.setBaseValue(hp.getBaseValue() * 3);
            mob.setHealth(mob.getMaxHealth());
        }
        AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) {
            dmg.setBaseValue(dmg.getBaseValue() * 1.3);
        }
        mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 20 * 60 * 30, 0, false, false));
        mob.setCustomName(Component.literal("ÉLITE").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        mob.setCustomNameVisible(true);
        m.elite = mob.getUUID();
        m.eliteDeadline = m.waveTicks + ELITE_TICKS;
    }

    static void onMobDeath(GameSession s, CoopManager.Match m, Mob mob, List<ServerPlayer> players) {
        if (m.contract == Type.ELITE && engaged(m) && mob.getUUID().equals(m.elite)) {
            succeed(s, m, players);
        }
    }

    static void onLifeLost(GameSession s, CoopManager.Match m) {
        m.livesLost++;
        if (m.contract == Type.INTACT && engaged(m)) {
            fail(s, m, "une vie perdue");
        }
    }

    /** Chaque tick de vague. */
    static void tick(GameSession s, CoopManager.Match m, ServerLevel level, List<ServerPlayer> players) {
        if (m.contract == null || m.contractState != 0) {
            return;
        }
        if (m.contractAccepted.isEmpty()) {
            if (m.waveTicks > LATE_TICKS) {
                CoopManager.say(s, Component.literal("Personne n'a accepté le contrat, il est annulé.").withStyle(ChatFormatting.DARK_GRAY));
                m.contract = null;
            }
            return;
        }
        if (m.contract == Type.ELITE && m.elite != null && m.waveTicks > m.eliteDeadline) {
            fail(s, m, "temps écoulé");
            return;
        }
        if (m.contract == Type.ZONE && m.zone != null) {
            boolean held = false;
            for (ServerPlayer p : players) {
                if (p.isAlive() && !p.isSpectator() && p.position().distanceToSqr(m.zone) < ZONE_RADIUS * ZONE_RADIUS) {
                    held = true;
                    break;
                }
            }
            if (held && ++m.zoneTicks >= ZONE_GOAL) {
                succeed(s, m, players);
                return;
            }
            if (m.ticks % 5 == 0) {
                DustParticleOptions dust = new DustParticleOptions(new Vector3f(1f, held ? 0.8f : 0.15f, 0.15f), 1.6f);
                for (int i = 0; i < 24; i++) {
                    double a = Math.PI * 2 * i / 24;
                    level.sendParticles(dust, m.zone.x + Math.cos(a) * ZONE_RADIUS, m.zone.y + 0.2, m.zone.z + Math.sin(a) * ZONE_RADIUS,
                            1, 0, 0, 0, 0);
                }
            }
        }
    }

    /** Fin de vague : INTACT reussi s'il n'y a pas eu de mort, les autres contrats en cours echouent. */
    static void onWaveCleared(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        if (!engaged(m)) {
            return;
        }
        if (m.contract == Type.INTACT && m.livesLost == 0) {
            succeed(s, m, players);
        } else {
            fail(s, m, "vague terminée");
        }
    }

    /** Texte ajoute a la barre de la Survie. */
    static String bar(CoopManager.Match m) {
        if (m.contract == null) {
            return "";
        }
        if (m.contractAccepted.isEmpty() && m.contractState == 0) {
            return " · contrat à accepter";
        }
        if (m.contractState == 1) {
            return " · contrat réussi";
        }
        if (m.contractState == 2) {
            return " · contrat raté";
        }
        return switch (m.contract) {
            case ELITE -> m.elite == null ? " · élite en approche" : " · élite : " + Math.max(0, (m.eliteDeadline - m.waveTicks) / 20) + " s";
            case ZONE -> " · zone " + m.zoneTicks / 20 + "/" + ZONE_GOAL / 20 + " s";
            case INTACT -> " · contrat sans dégâts";
        };
    }

    private static void succeed(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        m.contractState = 1;
        int c = coins(m);
        int x = xp(m);
        for (ServerPlayer p : players) {
            if (m.contractAccepted.contains(p.getUUID())) {
                SurvieLobby.addCoins(p.getUUID(), c);
                Grants.xp(p, x);
            }
        }
        CoopManager.say(s, Component.literal("CONTRAT RÉUSSI : " + m.contract.label + " · +" + c + " $, +" + x + " XP pour " + names(m))
                .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
    }

    private static void fail(GameSession s, CoopManager.Match m, String why) {
        m.contractState = 2;
        CoopManager.say(s, Component.literal("Contrat raté : " + m.contract.label + " (" + why + ") · -1 vie d'équipe").withStyle(ChatFormatting.RED));
        CoopManager.contractPenalty(s, m);
    }
}
