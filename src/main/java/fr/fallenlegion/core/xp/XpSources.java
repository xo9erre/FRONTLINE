package fr.fallenlegion.core.xp;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import fr.fallenlegion.core.LrBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Sources d'XP en dehors des matchs, qui alimentent la progression de COD Matchmaking :
 * temps de jeu, monstres tues, premiere connexion du jour, commande /tdmxp.
 */
public final class XpSources {

    private static int tickCounter;
    private static final Map<UUID, Integer> PLAY_SECONDS = new HashMap<>();
    private static final Map<UUID, long[]> MOB_WINDOW = new HashMap<>(); // [debutFenetreMs, xpDonne]
    private static final Properties DAILY = new Properties();
    private static boolean dailyLoaded;

    private XpSources() {}

    // ------------------------------------------------------------------ attribution

    /** Ajoute de l'XP via la progression de COD Matchmaking. Renvoie le niveau atteint, ou -1 en cas d'echec. */
    public static int award(ServerPlayer player, int amount, String reason, boolean notify) {
        if (player == null || amount <= 0) {
            return -1;
        }
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> pmClass = Class.forName("com.codmatchmaking.progression.ProgressionManager", true, cl);
            Object pm = pmClass.getMethod("getInstance").invoke(null);
            UUID id = player.getUUID();
            Object prog = pmClass.getMethod("getOrCreate", UUID.class).invoke(pm, id);
            boolean leveledUp = (Boolean) prog.getClass().getMethod("addXp", int.class).invoke(prog, amount);
            int level = ((Number) prog.getClass().getMethod("getLevel").invoke(prog)).intValue();
            pmClass.getMethod("save", UUID.class).invoke(pm, id);
            pmClass.getMethod("syncToPlayer", ServerPlayer.class).invoke(pm, player);
            // Meme affichage que les gains d'XP du mod : popup "+XP" et ecran "LEVEL UP" sur le HUD.
            if (notify || leveledUp) {
                sendXpPopup(player, amount, leveledUp, level);
            }
            if (notify && reason != null) {
                fr.fallenlegion.Chat.send(player, fr.fallenlegion.Chat.Tag.XP, fr.fallenlegion.Chat.hl(fr.fallenlegion.Chat.Tag.XP, "+" + amount + " XP").append(fr.fallenlegion.Chat.muted("  " + reason)));
            }
            if (leveledUp) {
                // Messages et son d'origine de COD Matchmaking.
                fr.fallenlegion.Chat.send(player, fr.fallenlegion.Chat.Tag.XP, fr.fallenlegion.Chat.text("Niveau supérieur : ")
                        .append(fr.fallenlegion.Chat.hl(fr.fallenlegion.Chat.Tag.XP, "niveau " + level)));
                playLevelUpSound(player);
            }
            return level;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Impossible d'ajouter de l'XP : {}", String.valueOf(t));
            return -1;
        }
    }

    /** Niveau COD Matchmaking d'un joueur (meme hors ligne), ou -1 si illisible. */
    public static int level(UUID id) {
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> pmClass = Class.forName("com.codmatchmaking.progression.ProgressionManager", true, cl);
            Object pm = pmClass.getMethod("getInstance").invoke(null);
            Object prog = pmClass.getMethod("getOrCreate", UUID.class).invoke(pm, id);
            return ((Number) prog.getClass().getMethod("getLevel").invoke(prog)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Envoie le paquet d'XP du mod (popup +XP, annonce de niveau sur le HUD). */
    private static void sendXpPopup(ServerPlayer player, int amount, boolean leveledUp, int level) {
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> packetClass = Class.forName("com.codmatchmaking.network.server.S2CXpGainPacket", true, cl);
            Object packet = packetClass.getConstructor(int.class, boolean.class, boolean.class, int.class)
                    .newInstance(amount, false, leveledUp, level);
            Class<?> handler = Class.forName("com.codmatchmaking.network.PacketHandler", true, cl);
            for (java.lang.reflect.Method m : handler.getMethods()) {
                if (m.getName().equals("sendToPlayer") && m.getParameterCount() == 2) {
                    m.invoke(null, packet, player);
                    return;
                }
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Popup d'XP impossible : {}", String.valueOf(t));
        }
    }

    /** Son de niveau superieur du mod (volume 0.3, comme les kills). */
    private static void playLevelUpSound(ServerPlayer player) {
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> sounds = Class.forName("com.codmatchmaking.init.ModSounds", true, cl);
            Object holder = sounds.getField("LEVEL_UP").get(null);
            Object event = holder.getClass().getMethod("get").invoke(holder);
            Class<?> sourceClass = Class.forName("net.minecraft.sounds.SoundSource", true, cl);
            Object players = null;
            for (Object c : sourceClass.getEnumConstants()) {
                if (c instanceof Enum<?> e && e.name().equals("PLAYERS")) {
                    players = c;
                }
            }
            for (java.lang.reflect.Method m : player.getClass().getMethods()) {
                if (m.getName().equals("m_6330_") && m.getParameterCount() == 4) {
                    m.invoke(player, event, players, 0.3f, 1.0f);
                    return;
                }
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Son de niveau impossible : {}", String.valueOf(t));
        }
    }

    private static boolean inMatch(UUID id) {
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> gmClass = Class.forName("com.codmatchmaking.game.GameManager", true, cl);
            Object gm = gmClass.getMethod("getInstance").invoke(null);
            return gmClass.getMethod("getSessionForPlayer", UUID.class).invoke(gm, id) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ hooks (appeles par le mixin)

    /** Temps de jeu : XP toutes les N minutes pour les joueurs connectes (en match comme hors match). */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        try {
            if (!"END".equals(String.valueOf(event.phase))) {
                return;
            }
            XpConfig.load();
            if (XpConfig.playtimeAmount <= 0) {
                return;
            }
            if (++tickCounter < 20) {
                return;
            }
            tickCounter = 0;
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            List<ServerPlayer> players = server.getPlayerList().getPlayers();
            Set<UUID> online = new HashSet<>();
            int threshold = XpConfig.playtimeEveryMinutes * 60;
            for (ServerPlayer p : players) {
                UUID id = p.getUUID();
                online.add(id);
                int secs = PLAY_SECONDS.merge(id, 1, Integer::sum);
                if (secs >= threshold) {
                    PLAY_SECONDS.put(id, 0);
                    award(p, XpConfig.playtimeAmount, "temps de jeu", true);
                }
            }
            PLAY_SECONDS.keySet().retainAll(online);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] XP temps de jeu : {}", String.valueOf(t));
        }
    }

    /** Monstres tues : XP par monstre, avec un plafond par heure et par joueur. */
    public static void onDeath(LivingDeathEvent event) {
        try {
            LivingEntity victim = event.getEntity();
            if (!(victim instanceof Enemy)) {
                return;
            }
            XpConfig.load();
            Entity killer = event.getSource().getEntity();
            if (!(killer instanceof ServerPlayer sp)) {
                return;
            }
            UUID id = sp.getUUID();
            if (inMatch(id)) {
                return;
            }
            fr.fallenlegion.core.unlock.UnlockManager.rollMobDrop(sp);
            if (XpConfig.mobAmount <= 0) {
                return;
            }
            long now = System.currentTimeMillis();
            long[] w = MOB_WINDOW.computeIfAbsent(id, k -> new long[]{now, 0});
            if (now - w[0] >= 3_600_000L) {
                w[0] = now;
                w[1] = 0;
            }
            if (w[1] + XpConfig.mobAmount > XpConfig.mobMaxPerHour) {
                return;
            }
            w[1] += XpConfig.mobAmount;
            award(sp, XpConfig.mobAmount, null, false);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] XP monstres : {}", String.valueOf(t));
        }
    }

    /** Premiere connexion du jour : bonus d'XP. */
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        try {
            XpConfig.load();
            if (XpConfig.dailyAmount <= 0 && XpConfig.caseDailyCase.isEmpty()) {
                return;
            }
            Player p = event.getEntity();
            if (!(p instanceof ServerPlayer sp)) {
                return;
            }
            String today = LocalDate.now().toString();
            String key = sp.getUUID().toString();
            synchronized (DAILY) {
                loadDaily();
                if (today.equals(DAILY.getProperty(key))) {
                    return;
                }
                DAILY.setProperty(key, today);
                saveDaily();
            }
            if (XpConfig.dailyAmount > 0) {
                award(sp, XpConfig.dailyAmount, "connexion du jour", true);
            }
            fr.fallenlegion.core.cases.CaseManager.onDailyLogin(sp);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] XP connexion : {}", String.valueOf(t));
        }
    }

    private static void loadDaily() {
        if (dailyLoaded) {
            return;
        }
        dailyLoaded = true;
        Path file = fr.fallenlegion.Legacy.config("daily.properties");
        try {
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    DAILY.load(in);
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-daily.properties impossible : {}", String.valueOf(e));
        }
    }

    private static void saveDaily() {
        Path file = fr.fallenlegion.Legacy.config("daily.properties");
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream os = Files.newOutputStream(file)) {
                DAILY.store(os, "Core - derniere connexion recompensee par joueur");
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-daily.properties impossible : {}", String.valueOf(e));
        }
    }

    /** Pseudos des joueurs connectes (completion des commandes). */
    public static List<String> onlineNames() {
        List<String> names = new java.util.ArrayList<>();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                names.add(p.getName().getString());
            }
        }
        return names;
    }

    /** XP necessaire au joueur pour passer au niveau suivant (progression de COD Matchmaking), ou 0 si inconnue. */
    public static int xpNeededForNextLevel(ServerPlayer player) {
        try {
            ClassLoader cl = XpSources.class.getClassLoader();
            Class<?> pmClass = Class.forName("com.codmatchmaking.progression.ProgressionManager", true, cl);
            Object pm = pmClass.getMethod("getInstance").invoke(null);
            Object prog = pmClass.getMethod("getOrCreate", UUID.class).invoke(pm, player.getUUID());
            return ((Number) prog.getClass().getMethod("getXpNeededForNextLevel").invoke(prog)).intValue();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Joueur connecte par UUID (ou null). */
    public static ServerPlayer findPlayer(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList().getPlayer(id);
    }

    /** Tous les joueurs connectes. */
    public static List<ServerPlayer> onlinePlayers() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(server.getPlayerList().getPlayers());
    }

    /** Pour la commande : retrouve un joueur connecte par son pseudo. */
    public static ServerPlayer findPlayer(String name) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return null;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getName().getString().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }
}
