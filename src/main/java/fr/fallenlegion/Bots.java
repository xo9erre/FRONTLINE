package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.game.Team;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import com.codmatchmaking.map.SpawnPoint;
import com.mojang.brigadier.CommandDispatcher;
import fr.fallenlegion.mixin.GameSessionAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Bots soldats pour les parties TDM / FFA / Infecte (survivants armes, infectes a l'epee). Au debut de la partie (joueurs deja sur la carte), vote
 * OUI / NON de quelques secondes (/bots oui|non, boutons dans le chat). Si oui, des bots completent
 * les equipes (TDM) ou la partie (FFA), reapparaissent apres leur mort et disparaissent en fin de partie.
 *
 * Kill d'un bot par un joueur : compte par codmatchmaking (score d'equipe, series, XP reduite a
 * botKillXpPercent) et pour les defis kills ; jamais en ranked (pas de vote en ranked), ni pour les
 * stats d'armes et camos. Kill d'un joueur ou d'un bot par un bot (TDM) : +1 au score de l'equipe du bot.
 */
public final class Bots {
    private Bots() {
    }

    private static final String[] NAMES = {"Viper", "Ghost", "Raven", "Wolf", "Falcon", "Cobra", "Hunter", "Shadow",
            "Titan", "Blaze", "Frost", "Reaper", "Nomad", "Saber", "Onyx", "Rook", "Echo", "Jackal", "Mamba", "Havoc"};

    static final class State {
        int voteTicks;
        final Map<UUID, Boolean> votes = new HashMap<>();
        boolean active;
        boolean decided;
        final Set<UUID> bots = new HashSet<>();
        int ticks;
        int nameIdx;
        /** Premiere vague posee : en Infecte, les bots suivants arrivent infectes. */
        boolean initialDone;
    }

    private static final Map<GameSession, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());
    /** Bots en jeu (toutes parties) : un bot hors de cet ensemble est supprime a son chargement. */
    private static final Set<UUID> LIVE = Collections.synchronizedSet(new HashSet<>());
    /** Bots tues par un joueur, en attente de l'XP de kill codmatchmaking (a reduire). */
    private static final Map<UUID, Integer> PENDING_XP = new HashMap<>();
    private static boolean scaling;

    // ------------------------------------------------------------------ eligibilite et vote

    private static boolean eligible(GameSession s) {
        return BrConfig.get().botsEnabled && !BrManager.isBrSession(s)
                && !CoopManager.isCoopMap(s) && !RankedManager.isRanked(s) && !s.isGunGame();
    }

    /** startMatch (RETURN) : les joueurs viennent d'etre places sur la carte. */
    public static void onStartMatch(GameSession s) {
        State old = STATES.remove(s);
        if (old != null) {
            discardAll(old);
        }
        if (!eligible(s)) {
            return;
        }
        State st = new State();
        st.voteTicks = Math.max(3, BrConfig.get().botVoteSeconds) * 20;
        STATES.put(s, st);
        MutableComponent msg = Component.literal("[BOTS] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                .append(Component.literal("Activer les bots pour cette partie ? ").withStyle(ChatFormatting.WHITE))
                .append(button("[OUI]", "/bots oui", ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(button("[NON]", "/bots non", ChatFormatting.RED))
                .append(Component.literal("  " + BrConfig.get().botVoteSeconds + " s").withStyle(ChatFormatting.GRAY));
        for (ServerPlayer p : players(s)) {
            p.sendSystemMessage(msg);
        }
    }

    private static Component button(String label, String cmd, ChatFormatting color) {
        return Component.literal(label).withStyle(st -> st.withColor(color).withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Voter " + label))));
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("bots")
                .then(Commands.literal("oui").executes(c -> vote(c.getSource().getPlayerOrException(), true)))
                .then(Commands.literal("non").executes(c -> vote(c.getSource().getPlayerOrException(), false))));
    }

    private static int vote(ServerPlayer p, boolean yes) {
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        State st = s == null ? null : STATES.get(s);
        if (st == null || st.decided) {
            p.sendSystemMessage(Component.literal("Aucun vote des bots en cours.").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        st.votes.put(p.getUUID(), yes);
        p.sendSystemMessage(Component.literal("[BOTS] Vote enregistré : " + (yes ? "oui" : "non")).withStyle(ChatFormatting.AQUA));
        // Tout le monde a vote : pas besoin d'attendre la fin du compte a rebours.
        if (st.votes.size() >= players(s).size()) {
            st.voteTicks = 1;
        }
        return 1;
    }

    private static void decide(GameSession s, State st) {
        st.decided = true;
        long yes = st.votes.values().stream().filter(v -> v).count();
        long no = st.votes.size() - yes;
        boolean on = st.votes.isEmpty() ? lacksOpponents(s) : yes >= no;
        st.active = on;
        Component msg = Component.literal("[BOTS] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                .append(Component.literal(on ? "Bots activés" : "Pas de bots").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY))
                .append(Component.literal(st.votes.isEmpty() ? " (pas de vote)" : " (" + yes + " oui, " + no + " non)").withStyle(ChatFormatting.GRAY));
        for (ServerPlayer p : players(s)) {
            p.sendSystemMessage(msg);
        }
        if (on) {
            rebalance(s, st);
        }
    }

    /** Sans vote : bots seulement s'il manque des adversaires. */
    private static boolean lacksOpponents(GameSession s) {
        if (s.isFFA()) {
            return players(s).size() < 2;
        }
        int red = 0;
        int blue = 0;
        for (UUID id : s.getPlayerUUIDs()) {
            if (s.getPlayerTeam(id) == Team.RED) {
                red++;
            } else if (s.getPlayerTeam(id) == Team.BLUE) {
                blue++;
            }
        }
        return red == 0 || blue == 0;
    }

    // ------------------------------------------------------------------ cycle

    public static void onTick(GameSession s) {
        State st = STATES.get(s);
        if (st == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        st.ticks++;
        if (!st.decided) {
            st.voteTicks--;
            if (st.voteTicks % 20 == 0 && st.voteTicks > 0) {
                long yes = st.votes.values().stream().filter(v -> v).count();
                Component bar = Component.literal("Vote des bots : " + (st.voteTicks / 20) + " s · oui " + yes
                        + " · non " + (st.votes.size() - yes) + "  (/bots oui | non)").withStyle(ChatFormatting.AQUA);
                for (ServerPlayer p : players(s)) {
                    p.displayClientMessage(bar, true);
                }
            }
            if (st.voteTicks <= 0) {
                decide(s, st);
            }
            return;
        }
        if (st.active && st.ticks % 60 == 0) {
            rebalance(s, st);
        }
    }

    public static void onEndMatch(GameSession s) {
        State st = STATES.remove(s);
        if (st != null) {
            discardAll(st);
        }
    }

    private static void discardAll(State st) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (UUID id : new ArrayList<>(st.bots)) {
            for (ServerLevel l : server.getAllLevels()) {
                Entity e = l.getEntity(id);
                if (e != null) {
                    e.discard();
                }
            }
            LIVE.remove(id);
        }
        st.bots.clear();
    }

    /** Ajoute ou retire des bots pour atteindre la taille voulue (joueurs qui arrivent ou partent). */
    private static void rebalance(GameSession s, State st) {
        List<ServerPlayer> players = players(s);
        if (players.isEmpty()) {
            return;
        }
        ServerLevel level = players.get(0).serverLevel();
        Map<Team, List<BotEntity>> alive = new HashMap<>();
        List<BotEntity> all = new ArrayList<>();
        st.bots.removeIf(id -> {
            Entity e = level.getEntity(id);
            if (e instanceof BotEntity b && b.isAlive()) {
                all.add(b);
                alive.computeIfAbsent(b.team, k -> new ArrayList<>()).add(b);
                return false;
            }
            LIVE.remove(id);
            return true;
        });
        BrConfig cfg = BrConfig.get();
        if (s.isFFA()) {
            int total = InfectedManager.isActive(s) ? cfg.infectedBotTotal : cfg.botFfaTotal;
            int want = Math.max(0, total - players.size());
            adjust(s, st, level, null, all, want);
            st.initialDone = true;
            return;
        }
        for (Team t : Team.values()) {
            int humans = 0;
            for (UUID id : s.getPlayerUUIDs()) {
                if (s.getPlayerTeam(id) == t) {
                    humans++;
                }
            }
            int size = Math.max(cfg.botTeamSize, maxTeam(s));
            adjust(s, st, level, t, alive.getOrDefault(t, new ArrayList<>()), Math.max(0, size - humans));
        }
    }

    private static int maxTeam(GameSession s) {
        int red = 0;
        int blue = 0;
        for (UUID id : s.getPlayerUUIDs()) {
            if (s.getPlayerTeam(id) == Team.RED) {
                red++;
            } else {
                blue++;
            }
        }
        return Math.max(red, blue);
    }

    private static void adjust(GameSession s, State st, ServerLevel level, Team team, List<BotEntity> current, int want) {
        for (int i = current.size(); i > want; i--) {
            BotEntity b = current.get(i - 1);
            st.bots.remove(b.getUUID());
            LIVE.remove(b.getUUID());
            b.discard();
        }
        for (int i = current.size(); i < want; i++) {
            spawn(s, st, level, team);
        }
    }

    private static void spawn(GameSession s, State st, ServerLevel playerLevel, Team team) {
        List<SpawnPoint> spawns = team == Team.RED ? s.getMapDefinition().getRedSpawns()
                : team == Team.BLUE ? s.getMapDefinition().getBlueSpawns() : s.getMapDefinition().getSoloSpawns();
        if (spawns.isEmpty()) {
            spawns = s.getMapDefinition().getSoloSpawns();
        }
        if (spawns.isEmpty()) {
            return;
        }
        SpawnPoint sp = farthest(spawns, s, team, playerLevel);
        ServerLevel level = levelOf(sp, playerLevel);
        BotEntity bot = Npcs.BOT.get().create(level);
        if (bot == null) {
            return;
        }
        bot.team = team;
        bot.infected = InfectedManager.isActive(s) && st.initialDone;
        bot.moveTo(sp.getX() + (level.random.nextDouble() - 0.5), sp.getY(), sp.getZ() + (level.random.nextDouble() - 0.5), sp.getYaw(), 0f);
        String name = NAMES[st.nameIdx++ % NAMES.length];
        ChatFormatting color = team == null ? ChatFormatting.YELLOW : team.getChatColor();
        bot.setCustomName(Component.literal("[BOT] " + name).withStyle(color));
        equip(bot, team, level, gunPool(s));
        if (bot.infected) {
            equipInfected(bot);
        }
        bot.addTag(BotEntity.TAG);
        LIVE.add(bot.getUUID());
        if (level.addFreshEntity(bot)) {
            st.bots.add(bot.getUUID());
            TaczBridge.draw(bot);
        } else {
            LIVE.remove(bot.getUUID());
        }
    }

    /**
     * Armes principales debloquees au niveau moyen des joueurs de la partie (catalogue codmatchmaking) :
     * pas d'arme de niveau 50 face a des joueurs niveau 20. Liste botWeapons si le catalogue est vide.
     */
    private static List<String> gunPool(GameSession s) {
        int sum = 0;
        int n = 0;
        for (UUID id : s.getPlayerUUIDs()) {
            sum += com.codmatchmaking.progression.ProgressionManager.getInstance().getOrCreate(id).getLevel();
            n++;
        }
        int avg = n == 0 ? 1 : Math.max(1, Math.round((float) sum / n));
        List<String> out = new ArrayList<>();
        try {
            for (com.codmatchmaking.weapon.WeaponDefinition w : com.codmatchmaking.weapon.WeaponRegistry.getInstance()
                    .getUnlockedWeapons(avg, com.codmatchmaking.weapon.WeaponCategory.PRIMARY)) {
                out.add(w.getId());
            }
        } catch (Throwable ignored) {
        }
        return out.isEmpty() ? BrConfig.get().botWeapons : out;
    }

    private static void equip(BotEntity bot, Team team, ServerLevel level, List<String> guns) {
        ItemStack gun = ItemStack.EMPTY;
        for (int tries = 0; tries < 6 && gun.isEmpty(); tries++) {
            try {
                gun = TaczLoadoutBuilder.buildGunStack(guns.get(level.random.nextInt(guns.size())), new HashMap<>());
            } catch (Throwable t) {
                gun = ItemStack.EMPTY;
            }
            if (gun == null) {
                gun = ItemStack.EMPTY;
            }
        }
        bot.setItemSlot(EquipmentSlot.MAINHAND, gun.isEmpty() ? new ItemStack(Items.IRON_SWORD) : gun);
        if (team != null) {
            // Plastron teint aux couleurs de l'equipe : seul moyen de distinguer allies et ennemis.
            ItemStack chest = new ItemStack(Items.LEATHER_CHESTPLATE);
            CompoundTag display = chest.getOrCreateTagElement("display");
            display.putInt("color", team == Team.RED ? 0xB02E26 : 0x3C44AA);
            bot.setItemSlot(EquipmentSlot.CHEST, chest);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            bot.setDropChance(slot, 0f);
        }
    }

    /** Bot passe chez les infectes : epee, plastron vert, plus rapide et plus dangereux au corps a corps. */
    static void equipInfected(BotEntity bot) {
        bot.infected = true;
        bot.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        ItemStack chest = new ItemStack(Items.LEATHER_CHESTPLATE);
        chest.getOrCreateTagElement("display").putInt("color", 0x3B7A1E);
        bot.setItemSlot(EquipmentSlot.CHEST, chest);
        var speed = bot.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.setBaseValue(0.40);
        }
        var dmg = bot.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        if (dmg != null) {
            dmg.setBaseValue(7);
        }
        if (bot.getCustomName() != null) {
            bot.setCustomName(Component.literal(bot.getCustomName().getString()).withStyle(ChatFormatting.DARK_GREEN));
        }
        bot.target = null;
        bot.reaction = 0;
    }

    /** Bots vivants d'une partie. */
    public static List<BotEntity> botsOf(GameSession s) {
        List<BotEntity> out = new ArrayList<>();
        State st = STATES.get(s);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (st == null || server == null) {
            return out;
        }
        for (UUID id : st.bots) {
            for (ServerLevel l : server.getAllLevels()) {
                if (l.getEntity(id) instanceof BotEntity b && b.isAlive()) {
                    out.add(b);
                    break;
                }
            }
        }
        return out;
    }

    public static boolean isInfected(BotEntity b) {
        return b.infected;
    }

    private static SpawnPoint farthest(List<SpawnPoint> spawns, GameSession s, Team team, ServerLevel level) {
        List<LivingEntity> enemies = new ArrayList<>();
        for (ServerPlayer p : players(s)) {
            if (team == null || s.getPlayerTeam(p.getUUID()) != team) {
                enemies.add(p);
            }
        }
        List<SpawnPoint> sorted = new ArrayList<>(spawns);
        sorted.sort((a, b) -> Double.compare(nearest(b, enemies), nearest(a, enemies)));
        int half = Math.max(1, sorted.size() / 2);
        return sorted.get(level.random.nextInt(half));
    }

    private static double nearest(SpawnPoint sp, List<LivingEntity> enemies) {
        double best = Double.MAX_VALUE;
        for (LivingEntity e : enemies) {
            best = Math.min(best, e.distanceToSqr(sp.getX(), sp.getY(), sp.getZ()));
        }
        return best;
    }

    private static ServerLevel levelOf(SpawnPoint sp, ServerLevel fallback) {
        ResourceLocation id = sp.getDimension() == null ? null : ResourceLocation.tryParse(sp.getDimension());
        if (id == null) {
            return fallback;
        }
        ServerLevel l = fallback.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        return l != null ? l : fallback;
    }

    private static List<ServerPlayer> players(GameSession s) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        List<ServerPlayer> out = new ArrayList<>();
        if (server == null) {
            return out;
        }
        for (UUID id : s.getPlayerUUIDs()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    /** Partie d'un bot (meme mort : il reste dans la liste jusqu'au prochain rebalance). */
    static GameSession sessionOf(BotEntity bot) {
        synchronized (STATES) {
            for (Map.Entry<GameSession, State> e : STATES.entrySet()) {
                if (e.getValue().bots.contains(bot.getUUID())) {
                    return e.getKey();
                }
            }
        }
        return null;
    }

    private static Team teamOf(GameSession s, Entity e) {
        if (e instanceof BotEntity b) {
            return b.team;
        }
        return e instanceof ServerPlayer p ? s.getPlayerTeam(p.getUUID()) : null;
    }

    /** Allies : meme equipe en TDM. En FFA personne n'est allie. */
    private static boolean allied(GameSession s, Entity a, Entity b) {
        if (s != null && a != b && InfectedManager.isActive(s)) {
            return InfectedManager.isInfected(s, a) == InfectedManager.isInfected(s, b);
        }
        if (s == null || s.isFFA() || a == b) {
            return a == b;
        }
        Team ta = teamOf(s, a);
        return ta != null && ta == teamOf(s, b);
    }

    // ------------------------------------------------------------------ pilotage

    /** Appele a chaque tick serveur par le bot. */
    static void think(BotEntity bot) {
        GameSession s = sessionOf(bot);
        if (s == null || s.getState() != MatchState.PLAYING) {
            bot.getNavigation().stop();
            return;
        }
        if (++bot.thinkTicks % 10 == 0 || bot.target == null || !bot.target.isAlive()) {
            pickTarget(bot, s);
        }
        LivingEntity t = bot.target;
        if (t == null) {
            roam(bot, s);
            return;
        }
        double dist = bot.distanceTo(t);
        if (bot.infected) {
            // Infecte : fonce sur sa cible et frappe au contact, sans temps de reaction.
            bot.getLookControl().setLookAt(t, 60f, 60f);
            if (bot.thinkTicks % 5 == 0) {
                bot.getNavigation().moveTo(t, 1.25);
            }
            if (dist < 2.6 && bot.thinkTicks % 12 == 0) {
                bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                bot.doHurtTarget(t);
            }
            return;
        }
        if (bot.targetVisible) {
            bot.getLookControl().setLookAt(t, 60f, 60f);
            if (dist > 22) {
                if (bot.thinkTicks % 20 == 0) {
                    bot.getNavigation().moveTo(t, 1.0);
                }
            } else {
                bot.getNavigation().stop();
                if (--bot.strafeTicks <= 0) {
                    bot.strafeTicks = 15 + bot.getRandom().nextInt(30);
                    bot.strafeDir = bot.getRandom().nextBoolean() ? 1f : -1f;
                }
                bot.getMoveControl().strafe(dist < 6 ? -0.4f : 0f, bot.strafeDir * 0.45f);
            }
            fire(bot, t, dist);
        } else {
            bot.reaction = 0;
            if (bot.thinkTicks % 20 == 0) {
                bot.getNavigation().moveTo(t, 1.0);
            }
        }
    }

    private static void pickTarget(BotEntity bot, GameSession s) {
        LivingEntity bestVisible = null;
        double dv = Double.MAX_VALUE;
        LivingEntity bestAny = null;
        double da = Double.MAX_VALUE;
        List<LivingEntity> candidates = new ArrayList<>(players(s));
        State st = STATES.get(s);
        if (st != null && bot.level() instanceof ServerLevel l) {
            for (UUID id : st.bots) {
                if (l.getEntity(id) instanceof BotEntity o && o != bot) {
                    candidates.add(o);
                }
            }
        }
        for (LivingEntity c : candidates) {
            if (!c.isAlive() || c.level() != bot.level() || c.isSpectator() || allied(s, bot, c)
                    || (c instanceof ServerPlayer p && (p.isCreative() || s.isInvincible(p.getUUID())))) {
                continue;
            }
            double d = bot.distanceToSqr(c);
            if (d > 64 * 64) {
                continue;
            }
            if (d < da) {
                da = d;
                bestAny = c;
            }
            if (d < dv && bot.hasLineOfSight(c)) {
                dv = d;
                bestVisible = c;
            }
        }
        LivingEntity next = bestVisible != null ? bestVisible : bestAny;
        // Touche par quelqu'un : il riposte sur son agresseur s'il le voit.
        LivingEntity hurtBy = bot.getLastHurtByMob();
        if (hurtBy != null && hurtBy.isAlive() && bot.tickCount - bot.getLastHurtByMobTimestamp() < 60
                && !allied(s, bot, hurtBy) && bot.hasLineOfSight(hurtBy)) {
            next = hurtBy;
            bestVisible = hurtBy;
        }
        if (next != bot.target) {
            bot.reaction = 0;
        }
        bot.target = next;
        bot.targetVisible = bestVisible != null;
    }

    private static void roam(BotEntity bot, GameSession s) {
        if (bot.goal == null || bot.getNavigation().isDone() || bot.thinkTicks % 200 == 0) {
            List<SpawnPoint> sp = new ArrayList<>(s.getMapDefinition().getSoloSpawns());
            sp.addAll(s.getMapDefinition().getRedSpawns());
            sp.addAll(s.getMapDefinition().getBlueSpawns());
            if (sp.isEmpty()) {
                return;
            }
            SpawnPoint p = sp.get(bot.getRandom().nextInt(sp.size()));
            bot.goal = new Vec3(p.getX(), p.getY(), p.getZ());
            bot.getNavigation().moveTo(p.getX(), p.getY(), p.getZ(), 0.9);
        }
    }

    private static void fire(BotEntity bot, LivingEntity t, double dist) {
        BrConfig cfg = BrConfig.get();
        if (bot.reaction == 0) {
            bot.reactionGoal = cfg.botReactionTicks + bot.getRandom().nextInt(11);
        }
        if (bot.reaction < bot.reactionGoal) {
            bot.reaction++;
            return;
        }
        if (bot.pause > 0) {
            bot.pause--;
            return;
        }
        if (bot.burst <= 0) {
            bot.burst = 3 + bot.getRandom().nextInt(4);
        }
        Vec3 eye = bot.getEyePosition();
        Vec3 aim = new Vec3(t.getX(), t.getY() + t.getBbHeight() * 0.7, t.getZ());
        double dx = aim.x - eye.x;
        double dy = aim.y - eye.y;
        double dz = aim.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        // Cible qui bouge, ou loin : moins precis. Premier tir d'une rafale : un peu plus large.
        double moving = t.getDeltaMovement().horizontalDistance();
        float spread = (float) (cfg.botSpread * (moving > 0.08 ? 1.6 : 1.0) * (dist > 30 ? 1.3 : 1.0));
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f + (float) bot.getRandom().nextGaussian() * spread;
        float pitch = (float) -(Mth.atan2(dy, h) * Mth.RAD_TO_DEG) + (float) bot.getRandom().nextGaussian() * spread;
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setXRot(pitch);
        if (!(bot.getMainHandItem().getItem() == Items.IRON_SWORD)) {
            String r = TaczBridge.shoot(bot, pitch, yaw);
            if (r.equals("SUCCESS")) {
                if (--bot.burst <= 0) {
                    bot.pause = 15 + bot.getRandom().nextInt(21);
                }
            } else if ((r.equals("NOT_DRAW") || r.equals("ERROR")) && ++bot.drawRetry % 40 == 0) {
                TaczBridge.draw(bot);
            }
        } else if (dist < 2.5 && bot.thinkTicks % 12 == 0) {
            bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            bot.doHurtTarget(t);
        } else if (dist >= 2.5 && bot.thinkTicks % 10 == 0) {
            bot.getNavigation().moveTo(t, 1.1);
        }
    }

    // ------------------------------------------------------------------ evenements

    /** Avant codmatchmaking (NORMAL) : note le kill d'un bot pour reduire l'XP qu'il va donner. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeathEarly(LivingDeathEvent e) {
        if (e.getEntity() instanceof BotEntity && !Parcours.isTarget(e.getEntity()) && e.getSource().getEntity() instanceof ServerPlayer p) {
            synchronized (PENDING_XP) {
                PENDING_XP.merge(p.getUUID(), 1, Integer::sum);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity().level().isClientSide()) {
            return;
        }
        Entity killer = e.getSource().getEntity();
        if (e.getEntity() instanceof BotEntity bot) {
            if (Parcours.isTarget(bot)) {
                return;
            }
            LIVE.remove(bot.getUUID());
            GameSession s = sessionOf(bot);
            if (killer instanceof ServerPlayer p) {
                Challenges.progress(p, Challenges.Type.KILLS, 1);
                Entity direct = e.getSource().getDirectEntity();
                ItemStack held = p.getMainHandItem();
                boolean melee = direct == null || direct == p;
                if (melee && (StatsEvents.weaponKey(held).startsWith("MeleeWeaponId:")
                        || held.getItem() instanceof net.minecraft.world.item.SwordItem
                        || held.getItem() instanceof net.minecraft.world.item.AxeItem)) {
                    Challenges.progress(p, Challenges.Type.KNIFE_KILLS, 1);
                }
            } else if (killer instanceof BotEntity kb && s != null) {
                teamPoint(s, kb);
            }
            return;
        }
        if (e.getEntity() instanceof ServerPlayer && killer instanceof BotEntity kb) {
            GameSession s = sessionOf(kb);
            if (s != null) {
                teamPoint(s, kb);
            }
        }
    }

    /** TDM : point pour l'equipe du bot, fin de partie a la limite. */
    private static void teamPoint(GameSession s, BotEntity kb) {
        if (s.isFFA() || kb.team == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        GameSessionAccessor acc = (GameSessionAccessor) (Object) s;
        int score;
        if (kb.team == Team.RED) {
            score = s.getRedScore() + 1;
            acc.frontline$setRedScore(score);
        } else {
            score = s.getBlueScore() + 1;
            acc.frontline$setBlueScore(score);
        }
        acc.frontline$syncScoreboardToAll();
        acc.frontline$syncStateToAll();
        int limit = s.getMapDefinition().getKillLimit();
        if (limit > 0 && score >= limit) {
            acc.frontline$endMatch();
        }
    }

    /** Degats des bots sur les joueurs reduits (botDamagePercent). */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent e) {
        if (e.getEntity() instanceof ServerPlayer && e.getSource().getEntity() instanceof BotEntity) {
            e.setAmount(e.getAmount() * Math.max(0, BrConfig.get().botDamagePercent) / 100f);
        }
    }

    /** Pas de tir ami : bots et joueurs de la meme equipe ne se blessent pas. */
    @SubscribeEvent
    public static void onAttack(LivingAttackEvent e) {
        Entity src = e.getSource().getEntity();
        LivingEntity victim = e.getEntity();
        if (src == null || victim.level().isClientSide() || (!(src instanceof BotEntity) && !(victim instanceof BotEntity))) {
            return;
        }
        BotEntity bot = victim instanceof BotEntity b ? b : (BotEntity) src;
        GameSession s = sessionOf(bot);
        if (s != null && src != victim && allied(s, src, victim)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent e) {
        if (e.getEntity() instanceof BotEntity) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onXp(LivingExperienceDropEvent e) {
        if (e.getEntity() instanceof BotEntity) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof BotEntity && !LIVE.contains(e.getEntity().getUUID())
                && !Parcours.isTarget(e.getEntity())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            synchronized (PENDING_XP) {
                PENDING_XP.clear();
            }
        }
    }

    // ------------------------------------------------------------------ XP reduite (ProgressionManagerMixin)

    public static void beginKillXp(ServerPlayer p) {
        synchronized (PENDING_XP) {
            Integer n = PENDING_XP.get(p.getUUID());
            scaling = n != null && n > 0;
            if (scaling) {
                if (n == 1) {
                    PENDING_XP.remove(p.getUUID());
                } else {
                    PENDING_XP.put(p.getUUID(), n - 1);
                }
            }
        }
    }

    public static void endKillXp() {
        scaling = false;
    }

    public static int scaleKillXp(int xp) {
        if (!scaling) {
            return xp;
        }
        int pct = Math.max(0, Math.min(100, BrConfig.get().botKillXpPercent));
        return Math.max(pct > 0 ? 1 : 0, Math.round(xp * pct / 100f));
    }

    /** Nombre de bots en jeu (commande d'admin / debug). */
    public static int count() {
        return LIVE.size();
    }

}
