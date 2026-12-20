package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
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

    public static final int EVERY = 2;
    /** Menu cartes + boutique entre les vagues : duree max (fini plus tot si tout le monde est pret). */
    public static final int CHOICE_TICKS = 20 * 45;

    private static final UUID HEALTH_ID = UUID.fromString("6c1f6a52-3d1e-4c0b-9f0e-7b2f1a5c9d01");
    private static final UUID SPEED_ID = UUID.fromString("6c1f6a52-3d1e-4c0b-9f0e-7b2f1a5c9d02");

    public enum Bonus {
        DRONE("Drone kamikaze", "Un drone explosif à piloter tout de suite. Fonce dans la horde.", "superbwarfare:monitor", 99),
        VIE("Cœurs en plus", "+4 cœurs de vie maximum.", "minecraft:golden_apple", 3),
        DEGATS("Munitions perforantes", "+25 % de dégâts sur les monstres.", "minecraft:spectral_arrow", 3),
        VITESSE("Jambes légères", "+15 % de vitesse de déplacement.", "minecraft:sugar", 2),
        BLINDAGE("Blindage", "-15 % de dégâts subis.", "minecraft:iron_chestplate", 3),
        REGEN("Régénération", "Hors combat (5 s sans être touché), tu récupères un demi-cœur toutes les 3 s.", "minecraft:ghast_tear", 1),
        VAMPIRE("Vol de vie", "Un demi-cœur rendu par monstre tué (au plus une fois par seconde).", "minecraft:redstone", 1),
        RENFORT("Renfort", "+1 vie pour toute l'équipe.", "minecraft:totem_of_undying", 99),
        LARGAGE("Largage perso", "Une caisse de ravitaillement tombe à tes pieds.", "minecraft:chest", 99),
        PIEGE("Cadavres piégés", "25 % de chances qu'un monstre tué explose et blesse les monstres autour.", "minecraft:tnt", 2),
        SECONDE("Seconde chance", "Une fois par vague, un coup mortel te laisse à 3 cœurs.", "minecraft:enchanted_golden_apple", 1),
        PRIME("Chasseur de primes", "+50 % d'argent de Survie par vague nettoyée.", "minecraft:gold_ingot", 3),
        ADRENALINE("Adrénaline", "Chaque monstre tué : vitesse pendant 3 s.", "minecraft:rabbit_foot", 1);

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
        /** Carte prise a la derniere proposition (affichee dans le menu). */
        final Map<UUID, Bonus> picked = new HashMap<>();
        /** Seconde chance deja utilisee pendant la vague en cours. */
        final java.util.Set<UUID> secondUsed = new java.util.HashSet<>();
        /** Dernier soin du vol de vie (tick du joueur). */
        final Map<UUID, Integer> lastLeech = new HashMap<>();
    }

    static int stacks(State st, UUID id, Bonus b) {
        Map<Bonus, Integer> m = st.owned.get(id);
        return m == null ? 0 : m.getOrDefault(b, 0);
    }

    /** Vague nettoyee multiple de 3 : 3 bonus tires pour chaque joueur. */
    static void offer(GameSession s, State st, List<ServerPlayer> players) {
        st.picked.clear();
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
        }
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
        m.bonuses.picked.put(p.getUUID(), pick);
        grant(s, m, p, pick);
        SurvieShop.refresh(s, m);
    }

    /** Debut de vague : ceux qui n'ont pas choisi recoivent un des 3 au hasard. */
    static void autoPick(GameSession s, CoopManager.Match m) {
        for (Map.Entry<UUID, List<Bonus>> e : new HashMap<>(m.bonuses.offers).entrySet()) {
            ServerPlayer p = CoopManager.onlinePlayer(e.getKey());
            if (p != null && !e.getValue().isEmpty()) {
                Bonus b = e.getValue().get(p.getRandom().nextInt(e.getValue().size()));
                m.bonuses.picked.put(p.getUUID(), b);
                grant(s, m, p, b);
            }
        }
        m.bonuses.offers.clear();
    }

    static void grant(GameSession s, CoopManager.Match m, ServerPlayer p, Bonus b) {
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
        SurvieShop.close(p);
    }

    /** Chaque seconde : regeneration hors combat (demi-coeur toutes les 3 s, 5 s apres le dernier coup recu). */
    static void tick(CoopManager.Match m, List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (stacks(m.bonuses, p.getUUID(), Bonus.REGEN) > 0 && p.isAlive() && p.getHealth() < p.getMaxHealth()
                    && p.tickCount - p.getLastHurtByMobTimestamp() > 100 && (p.tickCount / 20) % 3 == 0) {
                p.heal(1f);
            }
        }
    }

    /** Nouvelle vague : la seconde chance se recharge. */
    static void onWaveStart(CoopManager.Match m) {
        m.bonuses.secondUsed.clear();
    }

    /** Bonus d'argent de fin de vague (Chasseur de primes). */
    static int coins(CoopManager.Match m, ServerPlayer p, int base) {
        return (int) Math.round(base * (1 + 0.5 * stacks(m.bonuses, p.getUUID(), Bonus.PRIME)));
    }

    /** Monstre tue : vol de vie, cadavre piege, adrenaline. */
    static void onKill(CoopManager.Match m, ServerPlayer killer, net.minecraft.world.entity.LivingEntity dead) {
        if (stacks(m.bonuses, killer.getUUID(), Bonus.VAMPIRE) > 0) {
            Integer last = m.bonuses.lastLeech.get(killer.getUUID());
            if (last == null || killer.tickCount - last >= 20 || killer.tickCount < last) {
                m.bonuses.lastLeech.put(killer.getUUID(), killer.tickCount);
                killer.heal(1f);
            }
        }
        if (stacks(m.bonuses, killer.getUUID(), Bonus.ADRENALINE) > 0) {
            killer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 0, false, false, true));
        }
        int trap = stacks(m.bonuses, killer.getUUID(), Bonus.PIEGE);
        if (trap > 0 && dead != null && killer.getRandom().nextFloat() < 0.25f
                && dead.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var pos = dead.position();
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, pos.x, pos.y + 0.6, pos.z, 1, 0, 0, 0, 0);
            level.playSound(null, pos.x, pos.y, pos.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.2f);
            var box = dead.getBoundingBox().inflate(3.5);
            for (net.minecraft.world.entity.LivingEntity e : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box,
                    x -> x != dead && x.isAlive() && x.getTags().contains(CoopManager.MOB_TAG))) {
                e.hurt(level.damageSources().explosion(null, killer), 6f + 4f * (trap - 1));
            }
        }
    }

    /**
     * Seconde chance : sur la mort elle-meme (apres armure, absorption et tout le reste), comme un totem.
     * Avant codmatchmaking et la Survie (vie d'equipe perdue, inventaire sauve) : la mort est annulee.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        CoopManager.Match m = CoopManager.matchOfPlayer(victim);
        if (m == null || stacks(m.bonuses, victim.getUUID(), Bonus.SECONDE) <= 0 || !m.bonuses.secondUsed.add(victim.getUUID())) {
            return;
        }
        e.setCanceled(true);
        victim.setHealth(Math.min(6f, victim.getMaxHealth()));
        victim.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 4, false, false, true));
        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 1, false, false, true));
        if (victim.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING, victim.getX(), victim.getY() + 1, victim.getZ(),
                    30, 0.4, 0.6, 0.4, 0.3);
            level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), net.minecraft.sounds.SoundEvents.TOTEM_USE,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.7f, 1.2f);
        }
        Chat.bar(victim, Chat.Tag.SURVIE, Chat.text("Seconde chance utilisée : rechargée à la prochaine vague"));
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
