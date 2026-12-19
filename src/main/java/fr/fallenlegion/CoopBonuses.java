package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCoopBonus;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Bonus de la Survie : toutes les {@link #EVERY} vagues nettoyees, chaque joueur choisit 1 bonus parmi 3
 * (menu a 3 cartes). Sans choix avant la vague suivante, un des 3 est pris au hasard.
 * Les bonus durent jusqu'a la fin de la partie, mort comprise ; certains se cumulent.
 */
public final class CoopBonuses {
    private CoopBonuses() {
    }

    public static final int EVERY = 3;
    /** Pause entre les vagues quand un bonus est propose (le temps de lire les cartes). */
    public static final int CHOICE_TICKS = 20 * 20;

    private static final UUID HEALTH_ID = UUID.fromString("6c1f6a52-3d1e-4c0b-9f0e-7b2f1a5c9d01");
    private static final UUID SPEED_ID = UUID.fromString("6c1f6a52-3d1e-4c0b-9f0e-7b2f1a5c9d02");

    public enum Bonus {
        DRONE("Drone kamikaze", "Un drone explosif à piloter tout de suite. Fonce dans la horde.", "superbwarfare:monitor", 99),
        VIE("Cœurs en plus", "+4 cœurs de vie maximum.", "minecraft:golden_apple", 3),
        DEGATS("Munitions perforantes", "+25 % de dégâts sur les monstres.", "minecraft:spectral_arrow", 3),
        VITESSE("Jambes légères", "+15 % de vitesse de déplacement.", "minecraft:sugar", 2),
        BLINDAGE("Blindage", "-15 % de dégâts subis.", "minecraft:iron_chestplate", 3),
        REGEN("Régénération", "Ta vie remonte lentement, en permanence.", "minecraft:ghast_tear", 1),
        VAMPIRE("Vol de vie", "+1 cœur rendu à chaque monstre tué.", "minecraft:redstone", 2),
        RENFORT("Renfort", "+1 vie pour toute l'équipe.", "minecraft:totem_of_undying", 99),
        LARGAGE("Largage perso", "Une caisse de ravitaillement tombe à tes pieds.", "minecraft:chest", 99);

        public final String label;
        public final String desc;
        public final String icon;
        public final int max;

        Bonus(String label, String desc, String icon, int max) {
            this.label = label;
            this.desc = desc;
            this.icon = icon;
            this.max = max;
        }
    }

    /** Etat des bonus d'une partie de Survie. */
    static final class State {
        final Map<UUID, Map<Bonus, Integer>> owned = new HashMap<>();
        final Map<UUID, List<Bonus>> offers = new HashMap<>();
    }

    static int stacks(State st, UUID id, Bonus b) {
        Map<Bonus, Integer> m = st.owned.get(id);
        return m == null ? 0 : m.getOrDefault(b, 0);
    }

    /** Vague nettoyee multiple de 3 : 3 bonus tires pour chaque joueur. */
    static void offer(GameSession s, State st, List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            List<Bonus> pool = new ArrayList<>();
            for (Bonus b : Bonus.values()) {
                if (stacks(st, p.getUUID(), b) < b.max) {
                    pool.add(b);
                }
            }
            Collections.shuffle(pool, new java.util.Random(p.getRandom().nextLong()));
            List<Bonus> three = new ArrayList<>(pool.subList(0, Math.min(3, pool.size())));
            if (three.isEmpty()) {
                continue;
            }
            st.offers.put(p.getUUID(), three);
            send(p, three, CHOICE_TICKS / 20);
            Chat.send(p, Chat.Tag.SURVIE, "Choisis ton bonus (menu ouvert). Sans choix avant la vague, un des trois est pris au hasard.");
        }
    }

    private static void send(ServerPlayer p, List<Bonus> list, int seconds) {
        S2CCoopBonus msg = new S2CCoopBonus();
        msg.seconds = seconds;
        for (Bonus b : list) {
            msg.cards.add(new S2CCoopBonus.Card(b.name(), b.label, b.desc, b.icon));
        }
        FlNetwork.sendTo(p, msg);
    }

    /** Choix recu du menu. */
    public static void choose(ServerPlayer p, String id) {
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        CoopManager.Match m = s == null ? null : CoopManager.match(s);
        if (m == null) {
            return;
        }
        List<Bonus> offer = m.bonuses.offers.get(p.getUUID());
        Bonus pick = null;
        if (offer != null) {
            for (Bonus b : offer) {
                if (b.name().equals(id)) {
                    pick = b;
                }
            }
        }
        if (pick == null) {
            return;
        }
        m.bonuses.offers.remove(p.getUUID());
        grant(s, m, p, pick);
    }

    /** Debut de vague : ceux qui n'ont pas choisi recoivent un des 3 au hasard. */
    static void autoPick(GameSession s, CoopManager.Match m) {
        for (Map.Entry<UUID, List<Bonus>> e : new HashMap<>(m.bonuses.offers).entrySet()) {
            ServerPlayer p = CoopManager.onlinePlayer(e.getKey());
            if (p != null && !e.getValue().isEmpty()) {
                Bonus b = e.getValue().get(p.getRandom().nextInt(e.getValue().size()));
                send(p, List.of(), 0);
                grant(s, m, p, b);
            }
        }
        m.bonuses.offers.clear();
    }

    private static void grant(GameSession s, CoopManager.Match m, ServerPlayer p, Bonus b) {
        m.bonuses.owned.computeIfAbsent(p.getUUID(), k -> new HashMap<>()).merge(b, 1, Integer::sum);
        switch (b) {
            case DRONE -> Killstreaks.coopDrone(p, s);
            case RENFORT -> m.lives++;
            case LARGAGE -> CoopManager.personalCrate(s, m, p);
            default -> {
            }
        }
        apply(m, p);
        int n = stacks(m.bonuses, p.getUUID(), b);
        CoopManager.say(s, Component.literal(p.getName().getString()).withStyle(ChatFormatting.AQUA)
                .append(Component.literal(" prend " + b.label + (b.max > 1 && b.max < 99 && n > 1 ? " (x" + n + ")" : "")
                        + (b == Bonus.RENFORT ? " : " + m.lives + " vies" : "")).withStyle(ChatFormatting.GRAY)));
    }

    /** Reapplique les bonus permanents (apres une reapparition, les attributs repartent a zero). */
    static void apply(CoopManager.Match m, ServerPlayer p) {
        modifier(p, Attributes.MAX_HEALTH, HEALTH_ID, "Survie : coeurs", 8.0 * stacks(m.bonuses, p.getUUID(), Bonus.VIE),
                AttributeModifier.Operation.ADDITION);
        modifier(p, Attributes.MOVEMENT_SPEED, SPEED_ID, "Survie : vitesse", 0.15 * stacks(m.bonuses, p.getUUID(), Bonus.VITESSE),
                AttributeModifier.Operation.MULTIPLY_BASE);
        if (p.getHealth() > p.getMaxHealth()) {
            p.setHealth(p.getMaxHealth());
        }
    }

    private static void modifier(ServerPlayer p, Attribute attr, UUID id, String name, double amount, AttributeModifier.Operation op) {
        AttributeInstance inst = p.getAttribute(attr);
        if (inst == null) {
            return;
        }
        inst.removeModifier(id);
        if (amount != 0) {
            inst.addTransientModifier(new AttributeModifier(id, name, amount, op));
        }
    }

    /** Fin de partie ou depart : retire les modificateurs. */
    static void clear(ServerPlayer p) {
        modifier(p, Attributes.MAX_HEALTH, HEALTH_ID, "", 0, AttributeModifier.Operation.ADDITION);
        modifier(p, Attributes.MOVEMENT_SPEED, SPEED_ID, "", 0, AttributeModifier.Operation.MULTIPLY_BASE);
        if (p.getHealth() > p.getMaxHealth()) {
            p.setHealth(p.getMaxHealth());
        }
        send(p, List.of(), 0);
    }

    /** Chaque seconde : regeneration entretenue. */
    static void tick(CoopManager.Match m, List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (stacks(m.bonuses, p.getUUID(), Bonus.REGEN) > 0 && p.isAlive()) {
                p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, false, false, true));
            }
        }
    }

    /** Monstre tue : vol de vie. */
    static void onKill(CoopManager.Match m, ServerPlayer killer) {
        int v = stacks(m.bonuses, killer.getUUID(), Bonus.VAMPIRE);
        if (v > 0) {
            killer.heal(2f * v);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHurt(LivingHurtEvent e) {
        if (e.getEntity() instanceof ServerPlayer victim) {
            CoopManager.Match m = CoopManager.matchOfPlayer(victim);
            int b = m == null ? 0 : stacks(m.bonuses, victim.getUUID(), Bonus.BLINDAGE);
            if (b > 0) {
                e.setAmount(e.getAmount() * (float) Math.max(0.3, 1 - 0.15 * b));
            }
            return;
        }
        if (e.getEntity().getTags().contains(CoopManager.MOB_TAG) && e.getSource().getEntity() instanceof ServerPlayer att) {
            CoopManager.Match m = CoopManager.matchOfPlayer(att);
            int d = m == null ? 0 : stacks(m.bonuses, att.getUUID(), Bonus.DEGATS);
            if (d > 0) {
                e.setAmount(e.getAmount() * (1f + 0.25f * d));
            }
        }
    }
}
