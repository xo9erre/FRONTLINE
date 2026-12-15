package fr.frontlinemain;

import com.codmatchmaking.game.GameManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import fr.frontlinemain.net.FlNetwork;
import fr.frontlinemain.net.S2CCrateRoll;
import fr.frontlinemain.net.S2CCrates;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

/**
 * Pont vers les caisses de codlrfix (contenu dans config/codlrfix-cases.json, stock dans
 * config/codlrfix-cases-data.properties). frontlinemain y ajoute un menu et une roulette avec icones.
 *
 * Icone d'un lot : champ facultatif "icon" dans codlrfix-cases.json (id d'objet, NBT possible :
 * "tacz:modern_kinetic_gun{GunId:\"tacz:ak47\"}"), sinon : arme/couteau = l'objet de l'arme,
 * XP = fiole d'experience. codlrfix ignore ce champ, il reste compatible.
 *
 * Tout passe par reflexion : sans codlrfix, le menu indique simplement qu'il manque.
 */
public final class CaseBridge {
    private CaseBridge() {
    }

    private static final Random RANDOM = new Random();
    private static final int CARDS = 50;
    private static final int DURATION_MS = 6000;

    private static boolean resolved;
    private static boolean ok;
    private static Map<String, Object> cases;
    private static Map<String, Object> tiers;
    private static Method ensureLoaded;
    private static Method dataGet;
    private static Method dataAdd;
    private static Method usableLoot;
    private static Method roll;
    private static Method markKnives;
    private static Method applyReward;
    private static Method odds;
    private static Method managerOpen;
    private static Method managerGive;
    private static Method displayLabel;
    private static Method unlockHas;
    private static Method unlockName;
    private static Method xpAward;
    private static Method xpNeeded;

    /** Icones lues dans codlrfix-cases.json : caisse -> signature du lot -> icone. */
    private static Map<String, Map<String, String>> icons = new HashMap<>();

    /** Joueur -> tick de fin d'animation. */
    private static final Map<UUID, Integer> OPENING = new HashMap<>();
    private record Pending(UUID player, int at, Component line, Component broadcast) {
    }

    private static final List<Pending> PENDING = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private static boolean ready() {
        if (resolved) {
            return ok;
        }
        resolved = true;
        if (!ModList.get().isLoaded("codlrfix")) {
            return false;
        }
        try {
            Class<?> cfg = Class.forName("fr.codlrfix.cases.CaseConfig");
            Class<?> caseCls = Class.forName("fr.codlrfix.cases.CaseConfig$Case");
            Class<?> lootCls = Class.forName("fr.codlrfix.cases.CaseConfig$Loot");
            Class<?> data = Class.forName("fr.codlrfix.cases.CaseData");
            Class<?> mgr = Class.forName("fr.codlrfix.cases.CaseManager");
            cases = (Map<String, Object>) cfg.getField("CASES").get(null);
            tiers = (Map<String, Object>) cfg.getField("TIERS").get(null);
            ensureLoaded = cfg.getMethod("ensureLoaded");
            dataGet = data.getMethod("get", UUID.class, String.class);
            dataAdd = data.getMethod("add", UUID.class, String.class, int.class);
            managerOpen = mgr.getMethod("open", ServerPlayer.class, String.class);
            managerGive = mgr.getMethod("give", UUID.class, String.class, int.class);
            odds = mgr.getMethod("odds", caseCls);
            displayLabel = lootCls.getMethod("displayLabel");
            usableLoot = mgr.getDeclaredMethod("usableLoot", caseCls);
            roll = mgr.getDeclaredMethod("roll", List.class);
            markKnives = mgr.getDeclaredMethod("markKnivesExclusive", List.class);
            applyReward = mgr.getDeclaredMethod("applyReward", ServerPlayer.class, lootCls);
            try {
                Class<?> um = Class.forName("fr.codlrfix.unlock.UnlockManager");
                Class<?> xs = Class.forName("fr.codlrfix.xp.XpSources");
                unlockHas = um.getMethod("has", UUID.class, String.class);
                unlockName = um.getMethod("displayName", String.class);
                xpAward = xs.getMethod("award", ServerPlayer.class, int.class, String.class, boolean.class);
                xpNeeded = xs.getMethod("xpNeededForNextLevel", ServerPlayer.class);
            } catch (Throwable t) {
                // Doublons : on laisse alors la regle de codlrfix (duplicateXpPercent global).
                unlockHas = null;
                FrontlineMain.LOGGER.warn("[frontlinemain] doublons par rarete indisponibles : {}", t.toString());
            }
            for (Method m : new Method[]{usableLoot, roll, markKnives, applyReward}) {
                m.setAccessible(true);
            }
            ok = true;
        } catch (Throwable t) {
            FrontlineMain.LOGGER.warn("[frontlinemain] caisses codlrfix inaccessibles (version differente ?) : {}", t.toString());
            ok = false;
        }
        return ok;
    }

    public static boolean available() {
        return ready();
    }

    private static Object field(Object o, String name) {
        try {
            Field f = o.getClass().getField(name);
            return f.get(o);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object tierCall(Object tier, String method) {
        try {
            return tier.getClass().getMethod(method).invoke(tier);
        } catch (Exception e) {
            return null;
        }
    }

    private static void load() throws Exception {
        ensureLoaded.invoke(null);
    }

    // ------------------------------------------------------------------ infos

    public static String caseName(String id) {
        if (id == null || !ready()) {
            return id;
        }
        try {
            load();
            Object c = cases.get(id.toLowerCase(java.util.Locale.ROOT));
            Object n = c == null ? null : field(c, "name");
            return n == null ? id : String.valueOf(n);
        } catch (Exception e) {
            return id;
        }
    }

    /** Ajoute des caisses ; renvoie le nom de la caisse, ou null si elle n'existe pas. */
    public static String give(UUID uuid, String id, int n) {
        if (!ready()) {
            return null;
        }
        try {
            load();
            String key = id.toLowerCase(java.util.Locale.ROOT);
            Object c = cases.get(key);
            if (c == null) {
                return null;
            }
            managerGive.invoke(null, uuid, key, n);
            return String.valueOf(field(c, "name"));
        } catch (Exception e) {
            FrontlineMain.LOGGER.warn("[frontlinemain] don de caisse impossible : {}", e.toString());
            return null;
        }
    }

    private static String sig(Object loot) {
        return field(loot, "type") + "|" + field(loot, "id") + "|" + field(loot, "amount") + "|"
                + field(loot, "percent") + "|" + field(loot, "tier") + "|" + field(loot, "label");
    }

    private static String sig(JsonObject o) {
        String type = str(o, "type", "").toLowerCase(java.util.Locale.ROOT);
        Object id = o.has("id") && !o.get("id").isJsonNull() ? o.get("id").getAsString() : null;
        int amount = o.has("amount") ? (int) o.get("amount").getAsDouble() : 0;
        double percent = o.has("percent") ? o.get("percent").getAsDouble() : 0.0;
        Object label = o.has("label") && !o.get("label").isJsonNull() ? o.get("label").getAsString() : null;
        return type + "|" + id + "|" + amount + "|" + percent + "|" + str(o, "tier", "") + "|" + label;
    }

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? def : e.getAsString();
    }

    /** Relit les champs "icon" de codlrfix-cases.json (commentaires // acceptes). */
    public static void reloadIcons() {
        Map<String, Map<String, String>> out = new HashMap<>();
        Path f = Path.of("config", "codlrfix-cases.json");
        if (Files.exists(f)) {
            try {
                JsonReader r = new JsonReader(new StringReader(Files.readString(f)));
                r.setLenient(true);
                JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                JsonObject cs = root.getAsJsonObject("cases");
                if (cs != null) {
                    for (Map.Entry<String, JsonElement> e : cs.entrySet()) {
                        JsonArray loot = e.getValue().getAsJsonObject().getAsJsonArray("loot");
                        if (loot == null) {
                            continue;
                        }
                        Map<String, String> m = new HashMap<>();
                        for (JsonElement le : loot) {
                            JsonObject o = le.getAsJsonObject();
                            if (o.has("icon") && !o.get("icon").isJsonNull()) {
                                m.put(sig(o), o.get("icon").getAsString());
                            }
                        }
                        out.put(e.getKey().toLowerCase(java.util.Locale.ROOT), m);
                    }
                }
            } catch (Exception e) {
                FrontlineMain.LOGGER.warn("[frontlinemain] icones de codlrfix-cases.json illisibles : {}", e.toString());
            }
        }
        icons = out;
    }

    private static S2CCrates.Loot lootRow(String caseId, Object loot, double pct) throws Exception {
        Object tier = tiers.get(String.valueOf(field(loot, "tier")));
        int rgb = tier == null ? 0xFFFFFF : (Integer) tierCall(tier, "rgb");
        String tierLabel = tier == null ? "" : String.valueOf(tierCall(tier, "label"));
        String type = String.valueOf(field(loot, "type"));
        byte kind = (byte) (type.equals("weapon") ? 1 : type.equals("knife") ? 2 : 0);
        Object id = field(loot, "id");
        String icon = icons.getOrDefault(caseId, Map.of()).getOrDefault(sig(loot), "");
        return new S2CCrates.Loot(String.valueOf(displayLabel.invoke(loot)), tierLabel, rgb, kind,
                id == null ? "" : String.valueOf(id), icon, pct);
    }

    /** Etat du menu pour un joueur. */
    @SuppressWarnings("unchecked")
    public static S2CCrates build(ServerPlayer player, boolean open) {
        List<S2CCrates.Case> rows = new ArrayList<>();
        boolean avail = ready();
        if (avail) {
            try {
                load();
                for (Map.Entry<String, Object> e : cases.entrySet()) {
                    Object c = e.getValue();
                    String id = e.getKey();
                    int count = (Integer) dataGet.invoke(null, player.getUUID(), id);
                    Map<Object, Double> od = (Map<Object, Double>) odds.invoke(null, c);
                    List<S2CCrates.Loot> loots = new ArrayList<>();
                    int best = 0xFFFFFF;
                    double bestW = Double.MAX_VALUE;
                    for (Map.Entry<Object, Double> l : od.entrySet()) {
                        S2CCrates.Loot row = lootRow(id, l.getKey(), l.getValue());
                        loots.add(row);
                        if (l.getValue() < bestW) {
                            bestW = l.getValue();
                            best = row.rgb();
                        }
                    }
                    loots.sort((a, b) -> Double.compare(a.pct(), b.pct()));
                    rows.add(new S2CCrates.Case(id, String.valueOf(field(c, "name")), count, best, loots));
                }
                rows.sort((a, b) -> Integer.compare(b.count() > 0 ? 1 : 0, a.count() > 0 ? 1 : 0));
            } catch (Exception e) {
                FrontlineMain.LOGGER.warn("[frontlinemain] lecture des caisses impossible : {}", e.toString());
            }
        }
        return new S2CCrates(open, avail, rows, Crates.infoLines(player.getUUID()));
    }

    public static void sync(ServerPlayer player, boolean open) {
        FlNetwork.sendTo(player, build(player, open));
    }

    // ------------------------------------------------------------------ ouverture

    public static void open(ServerPlayer player, String id) {
        MinecraftServer server = player.getServer();
        if (!ready()) {
            player.sendSystemMessage(Component.literal("Caisses indisponibles : codlrfix absent ou incompatible.").withStyle(ChatFormatting.RED));
            return;
        }
        int now = server.getTickCount();
        Integer busy = OPENING.get(player.getUUID());
        if (busy != null && busy > now) {
            return;
        }
        if (!Crates.get().openDuringMatch && GameManager.getInstance().getSessionForPlayer(player.getUUID()) != null) {
            player.sendSystemMessage(Component.literal("Ouvre tes caisses au lobby, pas pendant une partie.").withStyle(ChatFormatting.RED));
            return;
        }
        try {
            load();
            String key = id.toLowerCase(java.util.Locale.ROOT);
            Object c = cases.get(key);
            if (c == null || (Integer) dataGet.invoke(null, player.getUUID(), key) < 1) {
                sync(player, false);
                return;
            }
            List<?> usable = (List<?>) usableLoot.invoke(null, c);
            Object won = roll.invoke(null, usable);
            if (won == null) {
                player.sendSystemMessage(Component.literal("Cette caisse est vide ou mal configuree (codlrfix-cases.json).").withStyle(ChatFormatting.RED));
                return;
            }
            markKnives.invoke(null, usable);
            dataAdd.invoke(null, player.getUUID(), key, -1);
            String result = duplicate(player, won);
            if (result == null) {
                result = String.valueOf(applyReward.invoke(null, player, won));
            }
            Object tier = tiers.get(String.valueOf(field(won, "tier")));
            String tierLabel = String.valueOf(tierCall(tier, "label"));
            int tierRgb = (Integer) tierCall(tier, "rgb");
            boolean broadcast = Boolean.TRUE.equals(tierCall(tier, "broadcast"));

            int win = 38 + RANDOM.nextInt(5);
            List<S2CCrates.Loot> cards = new ArrayList<>();
            for (int i = 0; i < CARDS; i++) {
                Object l = i == win ? won : roll.invoke(null, usable);
                cards.add(lootRow(key, l, 0));
            }
            String caseName = String.valueOf(field(c, "name"));
            FlNetwork.sendTo(player, new S2CCrateRoll(caseName, DURATION_MS, win, RANDOM.nextInt(1001), result, tierLabel, tierRgb, cards));

            int end = now + DURATION_MS / 50 + 4;
            OPENING.put(player.getUUID(), end);
            Component line = Component.literal("Tu as obtenu : ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(result + "  [" + tierLabel + "]").withStyle(s -> s.withColor(tierRgb).withBold(true)));
            Component bc = broadcast ? Component.literal(player.getName().getString() + " a obtenu ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(result + " (" + tierLabel + ")").withStyle(s -> s.withColor(tierRgb).withBold(true)))
                    .append(Component.literal(" dans " + caseName + " !").withStyle(ChatFormatting.GRAY)) : null;
            PENDING.add(new Pending(player.getUUID(), end, line, bc));
        } catch (Throwable t) {
            // Version de codlrfix differente : on laisse codlrfix ouvrir avec sa propre roulette.
            FrontlineMain.LOGGER.warn("[frontlinemain] ouverture via codlrfix (sans icones) : {}", t.toString());
            try {
                Object err = managerOpen.invoke(null, player, id);
                if (err != null) {
                    player.sendSystemMessage(Component.literal(String.valueOf(err)).withStyle(ChatFormatting.RED));
                }
            } catch (Exception e) {
                player.sendSystemMessage(Component.literal("Ouverture impossible.").withStyle(ChatFormatting.RED));
            }
            sync(player, false);
        }
    }

    /**
     * Doublon d'arme ou de skin : XP selon la rarete (crates.json, duplicateXpByTier, en % de l'XP
     * du prochain niveau). Renvoie null si ce n'est pas un doublon : codlrfix donne alors le lot.
     */
    private static String duplicate(ServerPlayer player, Object loot) {
        String type = String.valueOf(field(loot, "type"));
        if (unlockHas == null || !(type.equals("weapon") || type.equals("knife"))) {
            return null;
        }
        try {
            String id = String.valueOf(field(loot, "id"));
            if (!Boolean.TRUE.equals(unlockHas.invoke(null, player.getUUID(), id))) {
                return null;
            }
            double pct = Crates.get().duplicatePercent(String.valueOf(field(loot, "tier")));
            int needed = (Integer) xpNeeded.invoke(null, player);
            int xp = (int) Math.max(1L, Math.round(needed * pct / 100.0));
            xpAward.invoke(null, player, xp, null, false);
            Object label = field(loot, "label");
            String name = label != null && !String.valueOf(label).isBlank() ? String.valueOf(label)
                    : String.valueOf(unlockName.invoke(null, id));
            return name + " (doublon : +" + xp + " XP)";
        } catch (Throwable t) {
            FrontlineMain.LOGGER.warn("[frontlinemain] doublon : regle de codlrfix utilisee ({})", t.toString());
            return null;
        }
    }

    /** Messages de fin d'animation (le gain est deja donne). */
    public static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        int now = server.getTickCount();
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (p.at() > now) {
                continue;
            }
            it.remove();
            OPENING.remove(p.player());
            ServerPlayer sp = server.getPlayerList().getPlayer(p.player());
            if (sp != null) {
                sp.sendSystemMessage(p.line());
                sync(sp, false);
            }
            if (p.broadcast() != null) {
                server.getPlayerList().broadcastSystemMessage(p.broadcast(), false);
            }
        }
    }

    public static void onLogout(ServerPlayer p) {
        OPENING.remove(p.getUUID());
    }
}
