package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CParcours;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Parcours chronometre facon Gauntlet : depart, cibles (soldats immobiles a abattre en courant), arrivee.
 * Le chrono part quand le joueur quitte la zone de depart et s'arrete dans la zone d'arrivee ; chaque cible
 * encore debout ajoute PENALTY secondes. Arme imposee, inventaire rendu a la fin. Un coureur a la fois.
 * Fantome : le meilleur temps absolu est rejoue par un mannequin transparent pendant la course.
 * Recompenses : XP au premier passage du jour et a chaque record perso ; top 3 de la semaine : une caisse.
 * Construction (op) : /parcours depart | arrivee | cible | retirer | vider | arme <id> | info.
 * Donnees : config/fallenlegion/parcours.json et parcours-fantome.json.
 */
public final class Parcours {
    private Parcours() {
    }

    public static final String TARGET_TAG = "fl_cible";
    private static final double START_RADIUS = 2.0;
    private static final double FINISH_RADIUS = 2.0;
    private static final double PENALTY = 2.0;
    private static final int MAX_TICKS = 20 * 60 * 3;
    private static final int DAILY_XP = 200;
    private static final int RECORD_XP = 100;
    private static final String WEEKLY_CASE = "arsenal";

    public static class Pos {
        public String dim = "minecraft:overworld";
        public double x;
        public double y;
        public double z;
        public float yaw;

        static Pos of(ServerPlayer p) {
            Pos o = new Pos();
            o.dim = p.level().dimension().location().toString();
            o.x = p.getX();
            o.y = p.getY();
            o.z = p.getZ();
            o.yaw = p.getYRot();
            return o;
        }

        Vec3 vec() {
            return new Vec3(x, y, z);
        }
    }

    public static class Time {
        public String name;
        public int ms;
        public String date;
    }

    public static class Data {
        public Pos start;
        public Pos finish;
        public List<Pos> targets = new ArrayList<>();
        public String weapon = "tacz:hk_mp5a5";
        /** uuid -> meilleur temps absolu. */
        public Map<String, Time> best = new HashMap<>();
        /** Semaine en cours (Challenges.weekKey) et meilleurs temps de la semaine. */
        public String week = "";
        public Map<String, Time> weekly = new HashMap<>();
        /** uuid -> dernier jour ou l'XP du premier passage a ete donnee. */
        public Map<String, String> daily = new HashMap<>();
    }

    /** Trajet du record absolu : x, y, z, yaw toutes les 2 ticks. */
    public static class Ghost {
        public String name = "";
        public int ms;
        public List<Float> frames = new ArrayList<>();
    }

    private static final class Run {
        UUID player;
        ListTag inventory;
        Pos back;
        GameType mode;
        final List<UUID> targets = new ArrayList<>();
        UUID ghost;
        int ticks;
        boolean started;
        final List<Float> frames = new ArrayList<>();
    }

    private static Data data;
    private static Ghost ghost;
    private static Run run;

    private static synchronized Data data() {
        if (data == null) {
            data = Json.load("parcours.json", Data.class, Data::new);
            if (data.targets == null) {
                data.targets = new ArrayList<>();
            }
            if (data.best == null) {
                data.best = new HashMap<>();
            }
            if (data.weekly == null) {
                data.weekly = new HashMap<>();
            }
            if (data.daily == null) {
                data.daily = new HashMap<>();
            }
        }
        return data;
    }

    private static synchronized Ghost ghost() {
        if (ghost == null) {
            ghost = Json.load("parcours-fantome.json", Ghost.class, Ghost::new);
            if (ghost.frames == null) {
                ghost.frames = new ArrayList<>();
            }
        }
        return ghost;
    }

    private static void save() {
        Json.save("parcours.json", data());
    }

    public static boolean isTarget(Entity e) {
        return e.getTags().contains(TARGET_TAG);
    }

    // ------------------------------------------------------------------ commandes

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("parcours")
                .then(Commands.literal("jouer").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    String err = play(p);
                    if (err != null) {
                        p.sendSystemMessage(Component.literal(err).withStyle(ChatFormatting.RED));
                    }
                    return 1;
                }))
                .then(Commands.literal("quitter").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (run != null && run.player.equals(p.getUUID())) {
                        stop(p.getServer(), "abandon");
                    }
                    return 1;
                }))
                .then(Commands.literal("depart").requires(s -> s.hasPermission(2)).executes(c -> {
                    data().start = Pos.of(c.getSource().getPlayerOrException());
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("Départ placé."), false);
                    return 1;
                }))
                .then(Commands.literal("arrivee").requires(s -> s.hasPermission(2)).executes(c -> {
                    data().finish = Pos.of(c.getSource().getPlayerOrException());
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("Arrivée placée (rayon " + FINISH_RADIUS + ")."), false);
                    return 1;
                }))
                .then(Commands.literal("cible").requires(s -> s.hasPermission(2)).executes(c -> {
                    data().targets.add(Pos.of(c.getSource().getPlayerOrException()));
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("Cible " + data().targets.size() + " placée (elle te regarde dans ta direction)."), false);
                    return 1;
                }))
                .then(Commands.literal("retirer").requires(s -> s.hasPermission(2)).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Pos best = null;
                    double bd = 9;
                    for (Pos t : data().targets) {
                        double dd = t.vec().distanceToSqr(p.position());
                        if (t.dim.equals(p.level().dimension().location().toString()) && dd < bd) {
                            bd = dd;
                            best = t;
                        }
                    }
                    if (best == null) {
                        c.getSource().sendFailure(Component.literal("Aucune cible à moins de 3 blocs."));
                        return 0;
                    }
                    data().targets.remove(best);
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("Cible retirée (" + data().targets.size() + " restantes)."), false);
                    return 1;
                }))
                .then(Commands.literal("vider").requires(s -> s.hasPermission(2)).executes(c -> {
                    data().targets.clear();
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("Toutes les cibles retirées."), false);
                    return 1;
                }))
                .then(Commands.literal("arme").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.greedyString()).executes(c -> {
                            data().weapon = StringArgumentType.getString(c, "id").trim();
                            save();
                            c.getSource().sendSuccess(() -> Component.literal("Arme du parcours : " + data().weapon), false);
                            return 1;
                        })))
                .then(Commands.literal("reset").requires(s -> s.hasPermission(2)).executes(c -> {
                    data().best.clear();
                    data().weekly.clear();
                    save();
                    ghost = new Ghost();
                    Json.save("parcours-fantome.json", ghost);
                    c.getSource().sendSuccess(() -> Component.literal("Temps et fantôme effacés."), false);
                    return 1;
                }))
                .then(Commands.literal("info").requires(s -> s.hasPermission(2)).executes(c -> {
                    Data dd = data();
                    c.getSource().sendSuccess(() -> Component.literal("Départ : " + (dd.start != null ? "oui" : "NON") + " · arrivée : "
                            + (dd.finish != null ? "oui" : "NON") + " · cibles : " + dd.targets.size() + " · arme : " + dd.weapon), false);
                    return 1;
                })));
    }

    // ------------------------------------------------------------------ course

    public static String play(ServerPlayer p) {
        Data d = data();
        if (d.start == null || d.finish == null) {
            return "Le parcours n'est pas encore construit.";
        }
        if (GameManager.getInstance().isPlayerInGame(p.getUUID())) {
            return "Quitte ta partie avant de lancer le parcours.";
        }
        if (run != null) {
            ServerPlayer other = p.getServer().getPlayerList().getPlayer(run.player);
            return other == p ? "Tu es déjà sur le parcours (/parcours quitter)."
                    : "Parcours occupé par " + (other == null ? "un joueur" : other.getGameProfile().getName()) + ". Réessaie dans un instant.";
        }
        ServerLevel level = level(p.getServer(), d.start.dim);
        if (level == null) {
            return "Dimension du parcours introuvable.";
        }
        Run r = new Run();
        r.player = p.getUUID();
        r.inventory = p.getInventory().save(new ListTag());
        r.back = Pos.of(p);
        r.mode = p.gameMode.getGameModeForPlayer();
        run = r;
        p.getInventory().clearContent();
        ItemStack gun;
        try {
            gun = TaczLoadoutBuilder.buildGunStack(d.weapon, new HashMap<>());
        } catch (Throwable t) {
            gun = ItemStack.EMPTY;
        }
        if (gun != null && !gun.isEmpty()) {
            p.getInventory().setItem(0, gun);
        }
        ItemStack ammo = TaczLoadoutBuilder.buildCreativeAmmoBox();
        if (!ammo.isEmpty()) {
            p.getInventory().setItem(8, ammo);
        }
        p.getInventory().selected = 0;
        p.setGameMode(GameType.ADVENTURE);
        p.teleportTo(level, d.start.x, d.start.y, d.start.z, d.start.yaw, 0f);
        p.setHealth(p.getMaxHealth());
        p.inventoryMenu.broadcastChanges();
        for (Pos t : d.targets) {
            ServerLevel tl = level(p.getServer(), t.dim);
            if (tl == null) {
                continue;
            }
            BotEntity b = Npcs.BOT.get().create(tl);
            if (b == null) {
                continue;
            }
            b.moveTo(t.x, t.y, t.z, t.yaw + 180f, 0f);
            b.setYHeadRot(t.yaw + 180f);
            b.setNoAi(true);
            b.addTag(TARGET_TAG);
            b.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1);
            b.setHealth(1);
            if (tl.addFreshEntity(b)) {
                r.targets.add(b.getUUID());
            }
        }
        Ghost g = ghost();
        if (g.frames.size() >= 4) {
            BotEntity gh = Npcs.BOT.get().create(level);
            if (gh != null) {
                gh.moveTo(g.frames.get(0), g.frames.get(1), g.frames.get(2), g.frames.get(3), 0f);
                gh.setNoAi(true);
                gh.setGhost(true);
                gh.setInvulnerable(true);
                gh.noPhysics = true;
                gh.setNoGravity(true);
                gh.addTag(TARGET_TAG);
                gh.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, MAX_TICKS + 200, 0, false, false));
                gh.addEffect(new MobEffectInstance(MobEffects.GLOWING, MAX_TICKS + 200, 0, false, false));
                if (level.addFreshEntity(gh)) {
                    r.ghost = gh.getUUID();
                }
            }
        }
        p.sendSystemMessage(Component.literal("[PARCOURS] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("Abats les " + r.targets.size() + " cibles et rejoins l'arrivée. Chaque cible ratée : +"
                        + (int) PENALTY + " s. Le chrono part quand tu quittes le départ."
                        + (r.ghost != null ? " Le fantôme rejoue le record (" + fmt(g.ms) + ", " + g.name + ")." : "")
                        + " /parcours quitter pour abandonner.").withStyle(ChatFormatting.GRAY)));
        return null;
    }

    private static ServerLevel level(MinecraftServer server, String dim) {
        ResourceLocation id = ResourceLocation.tryParse(dim);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || run == null) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        Run r = run;
        ServerPlayer p = server.getPlayerList().getPlayer(r.player);
        if (p == null) {
            stop(server, "déconnexion");
            return;
        }
        Data d = data();
        if (!r.started) {
            if (p.position().distanceToSqr(d.start.vec()) > START_RADIUS * START_RADIUS) {
                r.started = true;
                p.displayClientMessage(Component.literal("GO !").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD), true);
            } else {
                if (server.getTickCount() % 20 == 0) {
                    p.displayClientMessage(Component.literal("Avance pour lancer le chrono").withStyle(ChatFormatting.GOLD), true);
                }
                return;
            }
        }
        r.ticks++;
        if (r.ticks % 2 == 0) {
            r.frames.add((float) p.getX());
            r.frames.add((float) p.getY());
            r.frames.add((float) p.getZ());
            r.frames.add(p.getYRot());
        }
        moveGhost(server, r);
        int alive = aliveTargets(server, r);
        if (r.ticks % 4 == 0) {
            p.displayClientMessage(Component.literal(fmt(r.ticks * 50) + "  ·  cibles " + (r.targets.size() - alive) + "/" + r.targets.size())
                    .withStyle(ChatFormatting.YELLOW), true);
        }
        if (p.level().dimension().location().toString().equals(d.finish.dim)
                && p.position().distanceToSqr(d.finish.vec()) < FINISH_RADIUS * FINISH_RADIUS) {
            finish(server, p, r, alive);
            return;
        }
        if (r.ticks > MAX_TICKS) {
            stop(server, "temps dépassé (3 min)");
        }
    }

    private static int aliveTargets(MinecraftServer server, Run r) {
        int n = 0;
        for (UUID id : r.targets) {
            for (ServerLevel l : server.getAllLevels()) {
                Entity t = l.getEntity(id);
                if (t != null && t.isAlive()) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static void moveGhost(MinecraftServer server, Run r) {
        if (r.ghost == null) {
            return;
        }
        List<Float> f = ghost().frames;
        int i = (r.ticks / 2) * 4;
        for (ServerLevel l : server.getAllLevels()) {
            Entity g = l.getEntity(r.ghost);
            if (g != null) {
                if (i + 3 < f.size()) {
                    g.moveTo(f.get(i), f.get(i + 1), f.get(i + 2), f.get(i + 3), 0f);
                    g.setYHeadRot(f.get(i + 3));
                } else {
                    g.discard();
                    r.ghost = null;
                }
                return;
            }
        }
    }

    private static void finish(MinecraftServer server, ServerPlayer p, Run r, int alive) {
        int ms = r.ticks * 50 + (int) (alive * PENALTY * 1000);
        String name = p.getGameProfile().getName();
        String me = p.getUUID().toString();
        List<String> lines = new ArrayList<>();
        lines.add("Temps : " + fmt(ms) + (alive > 0 ? " (dont +" + (int) (alive * PENALTY) + " s pour " + alive + " cible(s) ratée(s))" : " · sans faute"));
        int xp = 0;
        synchronized (Parcours.class) {
            Data d = data();
            rollWeek(d);
            String today = LocalDate.now().toString();
            if (!today.equals(d.daily.get(me))) {
                d.daily.put(me, today);
                xp += DAILY_XP;
                lines.add("Premier passage du jour : +" + DAILY_XP + " XP");
            }
            Time best = d.best.get(me);
            if (best == null || ms < best.ms) {
                d.best.put(me, time(name, ms));
                if (best != null) {
                    xp += RECORD_XP;
                    lines.add("Record perso battu (ancien : " + fmt(best.ms) + ") : +" + RECORD_XP + " XP");
                }
            }
            Time wk = d.weekly.get(me);
            if (wk == null || ms < wk.ms) {
                d.weekly.put(me, time(name, ms));
            }
            Ghost g = ghost();
            if (g.frames.isEmpty() || ms < g.ms) {
                Ghost ng = new Ghost();
                ng.name = name;
                ng.ms = ms;
                ng.frames = new ArrayList<>(r.frames);
                ghost = ng;
                Json.save("parcours-fantome.json", ng);
                lines.add("RECORD ABSOLU ! Ton fantôme remplace " + (g.frames.isEmpty() ? "personne" : g.name + " (" + fmt(g.ms) + ")"));
                server.getPlayerList().broadcastSystemMessage(Component.literal("[PARCOURS] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        .append(Component.literal(name + " bat le record : " + fmt(ms)).withStyle(ChatFormatting.YELLOW)), false);
            }
            save();
        }
        stop(server, null);
        if (xp > 0) {
            Grants.xp(p, xp);
        }
        int rank = weeklyRank(me);
        lines.add("Classement de la semaine : " + rank + "e");
        p.sendSystemMessage(Component.literal("[PARCOURS] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(String.join("\n", lines)).withStyle(ChatFormatting.WHITE)));
    }

    private static Time time(String name, int ms) {
        Time t = new Time();
        t.name = name;
        t.ms = ms;
        t.date = LocalDate.now().toString();
        return t;
    }

    /** Fin de course (abandon, mort, deconnexion ou arrivee) : cibles retirees, joueur rendu a son etat d'avant. */
    private static void stop(MinecraftServer server, String why) {
        Run r = run;
        run = null;
        if (r == null) {
            return;
        }
        for (ServerLevel l : server.getAllLevels()) {
            for (UUID id : r.targets) {
                Entity t = l.getEntity(id);
                if (t != null) {
                    t.discard();
                }
            }
            if (r.ghost != null) {
                Entity g = l.getEntity(r.ghost);
                if (g != null) {
                    g.discard();
                }
            }
        }
        ServerPlayer p = server.getPlayerList().getPlayer(r.player);
        if (p == null) {
            pendingRestore.put(r.player, r);
            return;
        }
        restore(server, p, r);
        if (why != null) {
            p.sendSystemMessage(Component.literal("[PARCOURS] Course arrêtée : " + why).withStyle(ChatFormatting.RED));
        }
    }

    private static final Map<UUID, Run> pendingRestore = new HashMap<>();

    private static void restore(MinecraftServer server, ServerPlayer p, Run r) {
        p.getInventory().clearContent();
        p.getInventory().load(r.inventory);
        p.inventoryMenu.broadcastChanges();
        p.setGameMode(r.mode == null ? GameType.ADVENTURE : r.mode);
        ServerLevel back = level(server, r.back.dim);
        if (back != null) {
            p.teleportTo(back, r.back.x, r.back.y, r.back.z, r.back.yaw, 0f);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            Run r = pendingRestore.remove(p.getUUID());
            if (r != null) {
                restore(p.getServer(), p, r);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (run != null && run.player.equals(e.getEntity().getUUID()) && e.getEntity() instanceof ServerPlayer p) {
            // Restaure tout de suite, avant la sauvegarde du joueur.
            Run r = run;
            run = null;
            for (ServerLevel l : p.getServer().getAllLevels()) {
                for (UUID id : r.targets) {
                    Entity t = l.getEntity(id);
                    if (t != null) {
                        t.discard();
                    }
                }
                if (r.ghost != null && l.getEntity(r.ghost) != null) {
                    l.getEntity(r.ghost).discard();
                }
            }
            restore(p.getServer(), p, r);
        }
    }

    /** Le coureur ne prend pas de degats (chute, etc.) ; les cibles ne sont touchees que par lui. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent e) {
        Run r = run;
        if (r == null) {
            return;
        }
        if (e.getEntity().getUUID().equals(r.player)) {
            e.setCanceled(true);
            return;
        }
        if (isTarget(e.getEntity()) && (e.getSource().getEntity() == null || !e.getSource().getEntity().getUUID().equals(r.player))) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent e) {
        if (run != null && e.getEntity().getUUID().equals(run.player)) {
            stop(e.getEntity().getServer(), "mort");
        }
    }

    // ------------------------------------------------------------------ classement

    /** Nouvelle semaine : caisse pour le top 3 de la semaine passee, puis remise a zero. */
    private static void rollWeek(Data d) {
        String w = Challenges.weekKey();
        if (w.equals(d.week)) {
            return;
        }
        if (!d.week.isEmpty()) {
            List<Map.Entry<String, Time>> top = sorted(d.weekly);
            for (int i = 0; i < Math.min(3, top.size()); i++) {
                try {
                    CaseBridge.give(UUID.fromString(top.get(i).getKey()), WEEKLY_CASE, 1);
                } catch (Throwable ignored) {
                }
            }
        }
        d.week = w;
        d.weekly.clear();
        save();
    }

    private static List<Map.Entry<String, Time>> sorted(Map<String, Time> m) {
        List<Map.Entry<String, Time>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Integer.compare(a.getValue().ms, b.getValue().ms));
        return l;
    }

    private static synchronized int weeklyRank(String me) {
        List<Map.Entry<String, Time>> l = sorted(data().weekly);
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).getKey().equals(me)) {
                return i + 1;
            }
        }
        return l.size() + 1;
    }

    static String fmt(int ms) {
        return String.format(java.util.Locale.ROOT, "%d:%02d.%02d", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
    }

    // ------------------------------------------------------------------ menu

    public static void handle(ServerPlayer p, String action) {
        String msg = "";
        boolean ok = true;
        boolean close = false;
        if (action.equals("play")) {
            String err = play(p);
            ok = err == null;
            msg = err == null ? "" : err;
            close = ok;
        }
        send(p, msg, ok, close);
    }

    public static synchronized void send(ServerPlayer p, String msg, boolean ok, boolean close) {
        Data d = data();
        rollWeek(d);
        S2CParcours s = new S2CParcours();
        s.message = msg;
        s.ok = ok;
        s.close = close;
        s.ready = d.start != null && d.finish != null;
        s.targets = d.targets.size();
        s.weapon = d.weapon;
        Ghost g = ghost();
        s.recordName = g.frames.isEmpty() ? "" : g.name;
        s.recordMs = g.frames.isEmpty() ? 0 : g.ms;
        Time mine = d.best.get(p.getUUID().toString());
        s.bestMs = mine == null ? 0 : mine.ms;
        Time wk = d.weekly.get(p.getUUID().toString());
        s.weekMs = wk == null ? 0 : wk.ms;
        s.weekLeft = Challenges.timeLeft(true);
        ServerPlayer runner = run == null ? null : p.getServer().getPlayerList().getPlayer(run.player);
        s.busy = runner == null ? "" : runner.getGameProfile().getName();
        List<Map.Entry<String, Time>> top = sorted(d.weekly);
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            Time t = top.get(i).getValue();
            s.top.add(new S2CParcours.Row(t.name, t.ms, top.get(i).getKey().equals(p.getUUID().toString())));
        }
        FlNetwork.sendTo(p, s);
    }
}
