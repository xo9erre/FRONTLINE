package fr.fallenlegion;

import com.google.gson.reflect.TypeToken;
import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.core.xp.XpSources;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CReferral;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Parrainage. Chaque joueur a un code personnel (FL-XXXXXX) visible dans le menu PARRAINAGE.
 * Un nouveau joueur saisit le code de son parrain dans le meme menu ; quand il atteint le niveau cible,
 * les deux sont recompenses (arme et skin exclusifs, caisses).
 *
 * Tout est decide cote serveur : un seul parrain par compte et definitif, pas d'auto-parrainage,
 * pas de boucle (A parraine B et B parraine A), refus si les deux comptes partagent la meme connexion
 * (empreinte d'IP salee, jamais l'IP en clair), essais limites, journal dans la console.
 * Donnees : world/fallenlegion/referrals.json ; reglages : config/fallenlegion/referral.json.
 */
public final class Referrals {
    private Referrals() {
    }

    public static class Config {
        public int targetLevel = 10;
        public int windowDays = 3;
        public boolean blockSameIp = true;
        public int maxRewardedReferrals = 10;
        public int maxReferrals = 50;
        public String weapon = "lradd:xm8";
        public String weaponLabel = "XM8";
        public String knife = "knife_skins:karambit_parrain";
        public String knifeLabel = "Karambit Parrain";
        public int knifeAtReferrals = 3;
        public String referralCase = "arsenal";
        public int referralCaseAmount = 1;
        public String sponsorCase = "prototype";
        public int sponsorCaseAmount = 1;
        public int attemptsPer10Min = 5;
    }

    static class Link {
        String by;
        long at;
        /** 0 en cours, 1 valide, 2 bloque (meme connexion). */
        int state;
        long doneAt;
    }

    static class Data {
        String salt;
        Map<String, String> codes = new HashMap<>();
        Map<String, Link> links = new HashMap<>();
        Map<String, Long> firstSeen = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        Map<String, String> net = new HashMap<>();
        /** Filleuls valides dont le parrain n'a pas encore recu la recompense (il etait hors ligne). */
        Map<String, List<String>> pending = new HashMap<>();
        Map<String, Integer> rewarded = new HashMap<>();
    }

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RNG = new SecureRandom();
    private static Config cfg = new Config();
    private static Data data = new Data();
    private static final Map<String, String> BY_CODE = new HashMap<>();
    private static final Map<UUID, Deque<Long>> ATTEMPTS = new HashMap<>();
    private static Path file;

    // ------------------------------------------------------------------ chargement

    public static void loadConfig() {
        cfg = Json.load("referral.json", Config.class, Config::new);
    }

    public static Config config() {
        return cfg;
    }

    public static synchronized void loadData(MinecraftServer server) {
        loadConfig();
        file = server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion").resolve("referrals.json");
        data = new Data();
        try {
            if (Files.exists(file)) {
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    Data d = Json.GSON.fromJson(r, new TypeToken<Data>() { }.getType());
                    if (d != null) {
                        data = d;
                    }
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.error("[FallenLegion] referrals.json illisible : {}", String.valueOf(e));
            try {
                Files.copy(file, file.resolveSibling("referrals.json.bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ignored) {
            }
        }
        if (data.codes == null) {
            data.codes = new HashMap<>();
        }
        if (data.links == null) {
            data.links = new HashMap<>();
        }
        if (data.firstSeen == null) {
            data.firstSeen = new HashMap<>();
        }
        if (data.names == null) {
            data.names = new HashMap<>();
        }
        if (data.net == null) {
            data.net = new HashMap<>();
        }
        if (data.pending == null) {
            data.pending = new HashMap<>();
        }
        if (data.rewarded == null) {
            data.rewarded = new HashMap<>();
        }
        if (data.salt == null || data.salt.isEmpty()) {
            byte[] b = new byte[16];
            RNG.nextBytes(b);
            data.salt = HexFormat.of().formatHex(b);
        }
        BY_CODE.clear();
        data.codes.forEach((u, c) -> BY_CODE.put(c, u));
        // Arme et skin du parrainage : jamais par les niveaux ni en caisse.
        UnlockManager.addRewardsForced(List.of(cfg.weapon, cfg.knife));
        save();
    }

    private static synchronized void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("referrals.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(data, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            LrBridge.LOGGER.error("[FallenLegion] Ecriture de referrals.json impossible : {}", String.valueOf(e));
        }
    }

    // ------------------------------------------------------------------ outils

    private static synchronized String codeOf(UUID id) {
        String key = id.toString();
        String c = data.codes.get(key);
        if (c == null) {
            do {
                StringBuilder sb = new StringBuilder("FL-");
                for (int i = 0; i < 6; i++) {
                    sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
                }
                c = sb.toString();
            } while (BY_CODE.containsKey(c));
            data.codes.put(key, c);
            BY_CODE.put(c, key);
            save();
        }
        return c;
    }

    public static String codeFor(ServerPlayer p) {
        return codeOf(p.getUUID());
    }

    /** "fl 7k2q-ab" -> "FL-7K2QAB" ; accepte le code avec ou sans prefixe, espaces et tirets. */
    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (s.startsWith("FL")) {
            s = s.substring(2);
        }
        return s.isEmpty() || s.length() > 12 ? "" : "FL-" + s;
    }

    private static String fingerprint(String ip) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((data.salt + "|" + ip).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h, 0, 12);
        } catch (Exception e) {
            return "";
        }
    }

    private static String name(String uuid) {
        String n = data.names.get(uuid);
        return n == null ? uuid.substring(0, 8) : n;
    }

    private static boolean sameConnection(String a, String b) {
        if (!cfg.blockSameIp) {
            return false;
        }
        String x = data.net.get(a);
        String y = data.net.get(b);
        return x != null && !x.isEmpty() && x.equals(y);
    }

    private static long windowMs() {
        return cfg.windowDays * 24L * 3600_000L;
    }

    private static int referralCount(String sponsor) {
        int n = 0;
        for (Link l : data.links.values()) {
            if (sponsor.equals(l.by)) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ evenements

    public static void onLogin(ServerPlayer p) {
        String key = p.getUUID().toString();
        synchronized (Referrals.class) {
            data.names.put(key, p.getGameProfile().getName());
            data.firstSeen.putIfAbsent(key, System.currentTimeMillis());
            String fp = fingerprint(p.getIpAddress());
            if (!fp.isEmpty()) {
                data.net.put(key, fp);
            }
            codeOf(p.getUUID());
            save();
        }
        check(p);
        flushSponsor(p);
    }

    /** Appele regulierement : valide les filleuls connectes qui ont atteint le niveau cible. */
    public static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Link l = data.links.get(p.getUUID().toString());
            if (l != null && l.state == 0) {
                check(p);
            }
        }
    }

    private static void check(ServerPlayer p) {
        String key = p.getUUID().toString();
        Link l;
        synchronized (Referrals.class) {
            l = data.links.get(key);
            if (l == null || l.state != 0) {
                return;
            }
            int level = XpSources.level(p.getUUID());
            if (level < cfg.targetLevel) {
                return;
            }
            if (sameConnection(key, l.by)) {
                l.state = 2;
                l.doneAt = System.currentTimeMillis();
                save();
                LrBridge.LOGGER.warn("[FallenLegion] Parrainage bloque (meme connexion) : {} -> {}", name(l.by), p.getGameProfile().getName());
                Chat.send(p, Chat.Tag.PARRAINAGE, Chat.text("Parrainage non récompensé : ton compte et celui de ton parrain utilisent la même connexion."));
                return;
            }
            l.state = 1;
            l.doneAt = System.currentTimeMillis();
            data.pending.computeIfAbsent(l.by, k -> new ArrayList<>()).add(key);
            save();
        }
        LrBridge.LOGGER.info("[FallenLegion] Parrainage valide : {} -> {} (niveau {})", name(l.by), p.getGameProfile().getName(), cfg.targetLevel);
        rewardReferral(p, name(l.by));
        ServerPlayer sponsor = p.server.getPlayerList().getPlayer(UUID.fromString(l.by));
        if (sponsor != null) {
            flushSponsor(sponsor);
        }
    }

    private static void rewardReferral(ServerPlayer p, String sponsorName) {
        grantWeapon(p, cfg.weapon);
        if (!cfg.referralCase.isEmpty() && cfg.referralCaseAmount > 0) {
            CaseBridge.give(p.getUUID(), cfg.referralCase, cfg.referralCaseAmount);
        }
        Chat.send(p, Chat.Tag.PARRAINAGE, Chat.text("Niveau " + cfg.targetLevel + " atteint, parrainage de " + sponsorName + " validé : ")
                .append(Chat.hl(Chat.Tag.PARRAINAGE, cfg.weaponLabel))
                .append(Chat.text(cfg.referralCaseAmount > 0 ? " + " + cfg.referralCaseAmount + " × " + CaseBridge.caseName(cfg.referralCase) : "")));
        CaseBridge.sync(p, false);
    }

    /** Donne au parrain les recompenses des filleuls valides pendant son absence. */
    private static void flushSponsor(ServerPlayer sponsor) {
        String key = sponsor.getUUID().toString();
        List<String> done;
        synchronized (Referrals.class) {
            done = data.pending.remove(key);
            if (done == null || done.isEmpty()) {
                return;
            }
            save();
        }
        for (String filleul : done) {
            int n;
            synchronized (Referrals.class) {
                n = data.rewarded.merge(key, 1, Integer::sum);
                save();
            }
            if (n > cfg.maxRewardedReferrals) {
                Chat.send(sponsor, Chat.Tag.PARRAINAGE, Chat.text(name(filleul) + " a atteint le niveau " + cfg.targetLevel
                        + ". Merci ! (plafond de " + cfg.maxRewardedReferrals + " filleuls récompensés atteint)"));
                continue;
            }
            StringBuilder gains = new StringBuilder();
            if (n == 1 && grantWeapon(sponsor, cfg.weapon)) {
                gains.append(cfg.weaponLabel);
            }
            if (n == cfg.knifeAtReferrals) {
                UnlockManager.grantForced(sponsor, cfg.knife);
                gains.append(gains.length() > 0 ? " + " : "").append(cfg.knifeLabel);
            }
            if (!cfg.sponsorCase.isEmpty() && cfg.sponsorCaseAmount > 0) {
                CaseBridge.give(sponsor.getUUID(), cfg.sponsorCase, cfg.sponsorCaseAmount);
                gains.append(gains.length() > 0 ? " + " : "").append(cfg.sponsorCaseAmount).append(" × ").append(CaseBridge.caseName(cfg.sponsorCase));
            }
            Chat.send(sponsor, Chat.Tag.PARRAINAGE, Chat.text("Ton filleul " + name(filleul) + " a atteint le niveau " + cfg.targetLevel + " : ")
                    .append(Chat.hl(Chat.Tag.PARRAINAGE, gains.length() > 0 ? gains.toString() : "merci !")));
            LrBridge.LOGGER.info("[FallenLegion] Recompense de parrain #{} pour {} (filleul {})", n, sponsor.getGameProfile().getName(), name(filleul));
        }
        CaseBridge.sync(sponsor, false);
    }

    private static boolean grantWeapon(ServerPlayer p, String id) {
        if (UnlockManager.has(p.getUUID(), id)) {
            return false;
        }
        if (!UnlockManager.grant(p, id, false)) {
            UnlockManager.grantForced(p, id);
        }
        return true;
    }

    // ------------------------------------------------------------------ saisie d'un code

    /** Renvoie null si c'est accepte, sinon le message d'erreur. */
    public static String submit(ServerPlayer p, String raw) {
        UUID id = p.getUUID();
        String key = id.toString();
        long now = System.currentTimeMillis();
        synchronized (Referrals.class) {
            Deque<Long> q = ATTEMPTS.computeIfAbsent(id, k -> new ArrayDeque<>());
            while (!q.isEmpty() && now - q.peekFirst() > 600_000L) {
                q.pollFirst();
            }
            if (q.size() >= cfg.attemptsPer10Min) {
                return "Trop d'essais. Réessaie dans quelques minutes.";
            }
            q.addLast(now);

            if (data.links.containsKey(key)) {
                return "Tu as déjà un parrain.";
            }
            Long first = data.firstSeen.get(key);
            if (first != null && now - first > windowMs()) {
                return "Le code se saisit dans les " + cfg.windowDays + " jours qui suivent ta première connexion.";
            }
            int level = XpSources.level(id);
            if (level >= cfg.targetLevel) {
                return "Le parrainage est réservé aux joueurs sous le niveau " + cfg.targetLevel + ".";
            }
            String code = normalize(raw);
            String sponsor = BY_CODE.get(code);
            if (sponsor == null) {
                return "Code inconnu. Vérifie-le auprès de ton parrain.";
            }
            if (sponsor.equals(key)) {
                return "Tu ne peux pas utiliser ton propre code.";
            }
            Link back = data.links.get(sponsor);
            if (back != null && key.equals(back.by)) {
                return "Tu as parrainé ce joueur : il ne peut pas être ton parrain.";
            }
            if (sameConnection(key, sponsor)) {
                return "Ce code vient d'un compte qui utilise la même connexion que toi.";
            }
            if (referralCount(sponsor) >= cfg.maxReferrals) {
                return "Ce parrain a atteint le nombre maximum de filleuls.";
            }
            Link l = new Link();
            l.by = sponsor;
            l.at = now;
            data.links.put(key, l);
            save();
        }
        String sponsorName = name(data.links.get(key).by);
        LrBridge.LOGGER.info("[FallenLegion] Parrainage enregistre : {} parraine {}", sponsorName, p.getGameProfile().getName());
        Chat.send(p, Chat.Tag.PARRAINAGE, Chat.text("Parrain enregistré : ").append(Chat.hl(Chat.Tag.PARRAINAGE, sponsorName))
                .append(Chat.muted(" · récompenses au niveau " + cfg.targetLevel)));
        ServerPlayer sp = p.server.getPlayerList().getPlayer(UUID.fromString(data.links.get(key).by));
        if (sp != null) {
            Chat.send(sp, Chat.Tag.PARRAINAGE, Chat.text("Nouveau filleul : ").append(Chat.hl(Chat.Tag.PARRAINAGE, p.getGameProfile().getName()))
                    .append(Chat.muted(" · récompense quand il atteint le niveau " + cfg.targetLevel)));
            if (FlNetwork.hasMod(sp)) {
                sendMenu(sp, null, false);
            }
        }
        check(p);
        return null;
    }

    // ------------------------------------------------------------------ menu

    public static void sendMenu(ServerPlayer p, String message, boolean ok) {
        String key = p.getUUID().toString();
        String code = codeOf(p.getUUID());
        String sponsor = "";
        int sponsorState = -1;
        boolean canEnter;
        String hint;
        List<String[]> mineList = new ArrayList<>();
        int myLevel = XpSources.level(p.getUUID());
        synchronized (Referrals.class) {
            Link mine = data.links.get(key);
            if (mine != null) {
                sponsor = name(mine.by);
                sponsorState = mine.state;
            }
            long now = System.currentTimeMillis();
            Long first = data.firstSeen.get(key);
            long left = first == null ? windowMs() : first + windowMs() - now;
            if (mine != null) {
                canEnter = false;
                hint = "";
            } else if (myLevel >= cfg.targetLevel) {
                canEnter = false;
                hint = "Réservé aux joueurs sous le niveau " + cfg.targetLevel + ".";
            } else if (left <= 0) {
                canEnter = false;
                hint = "Délai de " + cfg.windowDays + " jours dépassé.";
            } else {
                canEnter = true;
                long h = left / 3600_000L;
                hint = "Encore " + (h >= 24 ? (h / 24) + " j " + (h % 24) + " h" : Math.max(1, h) + " h") + " pour saisir un code.";
            }
            for (Map.Entry<String, Link> e : data.links.entrySet()) {
                if (key.equals(e.getValue().by)) {
                    mineList.add(new String[]{e.getKey(), String.valueOf(e.getValue().state), String.valueOf(e.getValue().at)});
                }
            }
        }
        // Niveaux lus hors du verrou (COD Matchmaking).
        List<S2CReferral.Row> withLevels = new ArrayList<>();
        for (String[] m : mineList) {
            int lv = Math.max(0, XpSources.level(UUID.fromString(m[0])));
            withLevels.add(new S2CReferral.Row(name(m[0]), lv, Integer.parseInt(m[1]), Long.parseLong(m[2])));
        }
        withLevels.sort((a, b) -> Long.compare(b.at(), a.at()));
        if (withLevels.size() > 40) {
            withLevels = new ArrayList<>(withLevels.subList(0, 40));
        }
        List<String> rewards = List.of(
                "Filleul au niveau " + cfg.targetLevel + " : " + cfg.weaponLabel + (cfg.referralCaseAmount > 0 ? " + " + cfg.referralCaseAmount + " × " + CaseBridge.caseName(cfg.referralCase) : ""),
                "Parrain, 1er filleul : " + cfg.weaponLabel + (cfg.sponsorCaseAmount > 0 ? " + " + cfg.sponsorCaseAmount + " × " + CaseBridge.caseName(cfg.sponsorCase) : ""),
                "Parrain, chaque filleul : " + cfg.sponsorCaseAmount + " × " + CaseBridge.caseName(cfg.sponsorCase) + " (max " + cfg.maxRewardedReferrals + ")",
                "Parrain, " + cfg.knifeAtReferrals + "e filleul : " + cfg.knifeLabel + " (exclusif)");
        FlNetwork.sendTo(p, new S2CReferral(code, sponsor, sponsorState, canEnter, hint, Math.max(0, myLevel), cfg.targetLevel,
                withLevels, rewards, message == null ? "" : message, ok));
    }

    // ------------------------------------------------------------------ administration

    /** Texte d'information pour /fl parrainage info. */
    public static synchronized List<String> info(String playerName) {
        List<String> out = new ArrayList<>();
        String uuid = null;
        for (Map.Entry<String, String> n : data.names.entrySet()) {
            if (n.getValue().equalsIgnoreCase(playerName)) {
                uuid = n.getKey();
            }
        }
        if (uuid == null) {
            out.add("Joueur inconnu du parrainage : " + playerName);
            return out;
        }
        out.add(name(uuid) + " · code " + data.codes.getOrDefault(uuid, "?"));
        Link l = data.links.get(uuid);
        out.add("Parrain : " + (l == null ? "aucun" : name(l.by) + " (" + (l.state == 0 ? "en cours" : l.state == 1 ? "validé" : "bloqué") + ")"));
        int n = 0;
        for (Map.Entry<String, Link> e : data.links.entrySet()) {
            if (uuid.equals(e.getValue().by)) {
                n++;
                out.add("  filleul " + name(e.getKey()) + " : " + (e.getValue().state == 0 ? "en cours" : e.getValue().state == 1 ? "validé" : "bloqué"));
            }
        }
        out.add(n + " filleul(s), " + data.rewarded.getOrDefault(uuid, 0) + " récompense(s) de parrain données");
        return out;
    }

    /** Nombre de filleuls valides d'un joueur. */
    public static synchronized int validated(UUID uuid) {
        String id = uuid.toString();
        int n = 0;
        for (Link l : data.links.values()) {
            if (id.equals(l.by) && l.state == 1) {
                n++;
            }
        }
        return n;
    }

    /** Retire le parrain d'un joueur (lien non valide uniquement). */
    public static synchronized String unlink(String playerName) {
        for (Map.Entry<String, String> n : data.names.entrySet()) {
            if (n.getValue().equalsIgnoreCase(playerName)) {
                Link l = data.links.get(n.getKey());
                if (l == null) {
                    return n.getValue() + " n'a pas de parrain.";
                }
                if (l.state == 1) {
                    return "Parrainage déjà validé et récompensé : rien n'est retiré.";
                }
                data.links.remove(n.getKey());
                save();
                LrBridge.LOGGER.info("[FallenLegion] Parrainage retire par un admin : {} -> {}", name(l.by), n.getValue());
                return "Parrain retiré pour " + n.getValue() + ".";
            }
        }
        return "Joueur inconnu du parrainage : " + playerName;
    }

    public static synchronized List<String> knownNames() {
        return new ArrayList<>(data.names.values());
    }
}
