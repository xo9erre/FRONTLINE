package fr.fallenlegion.core.cases;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.dom.DomNet;
import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.core.xp.XpConfig;
import fr.fallenlegion.core.xp.XpSources;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Ouverture des caisses : tirage cote serveur (jamais cote client), attribution, animation, annonce. */
public final class CaseManager {

    private static final Random RANDOM = new Random();
    private static final int CARDS = 50;
    private static final int DURATION_MS = 6000;

    private record Pending(UUID player, int[] ticks, List<String> lines, ChatFormatting color, String broadcast, ChatFormatting broadcastColor) {}

    private static final List<Pending> PENDING = new ArrayList<>();
    private static final Set<UUID> OPENING = new HashSet<>();
    private static final Set<String> WARNED = new HashSet<>();

    private CaseManager() {}

    // ------------------------------------------------------------------ tirage

    /** Lots utilisables : on ecarte les armes inconnues du registre COD Matchmaking. */
    private static List<CaseConfig.Loot> usableLoot(CaseConfig.Case c) {
        List<CaseConfig.Loot> out = new ArrayList<>();
        for (CaseConfig.Loot l : c.loot) {
            if (l.type.equals("weapon") && UnlockManager.weaponDef(l.id) == null) {
                if (WARNED.add(c.id + "/" + l.id)) {
                    LrBridge.LOGGER.warn("[FallenLegion] Caisse {} : arme inconnue '{}' (fais /tdm weapon scan ou /tdm weapon add) - lot ignore.", c.id, l.id);
                }
                continue;
            }
            out.add(l);
        }
        return out;
    }

    /** Tire un lot : d'abord un palier (selon les poids), puis un lot de ce palier. */
    static CaseConfig.Loot roll(List<CaseConfig.Loot> loot) {
        Map<String, List<CaseConfig.Loot>> byTier = new LinkedHashMap<>();
        for (CaseConfig.Loot l : loot) {
            if (l.weight > 0 && CaseConfig.TIERS.get(l.tier).weight() > 0) {
                byTier.computeIfAbsent(l.tier, k -> new ArrayList<>()).add(l);
            }
        }
        if (byTier.isEmpty()) {
            return null;
        }
        double total = 0;
        for (String t : byTier.keySet()) {
            total += CaseConfig.TIERS.get(t).weight();
        }
        double r = RANDOM.nextDouble() * total;
        String chosen = null;
        for (String t : byTier.keySet()) {
            r -= CaseConfig.TIERS.get(t).weight();
            chosen = t;
            if (r < 0) {
                break;
            }
        }
        List<CaseConfig.Loot> pool = byTier.get(chosen);
        double sum = 0;
        for (CaseConfig.Loot l : pool) {
            sum += l.weight;
        }
        double x = RANDOM.nextDouble() * sum;
        for (CaseConfig.Loot l : pool) {
            x -= l.weight;
            if (x < 0) {
                return l;
            }
        }
        return pool.get(pool.size() - 1);
    }

    /** Chances (en %) de chaque lot d'une caisse, dans l'ordre de usableLoot. */
    public static Map<CaseConfig.Loot, Double> odds(CaseConfig.Case c) {
        List<CaseConfig.Loot> loot = usableLoot(c);
        Map<String, Double> tierSum = new LinkedHashMap<>();
        double tierTotal = 0;
        for (CaseConfig.Loot l : loot) {
            if (!tierSum.containsKey(l.tier)) {
                tierTotal += CaseConfig.TIERS.get(l.tier).weight();
            }
            tierSum.merge(l.tier, l.weight, Double::sum);
        }
        Map<CaseConfig.Loot, Double> out = new LinkedHashMap<>();
        for (CaseConfig.Loot l : loot) {
            double pt = CaseConfig.TIERS.get(l.tier).weight() / Math.max(1e-9, tierTotal);
            out.put(l, 100.0 * pt * l.weight / Math.max(1e-9, tierSum.get(l.tier)));
        }
        return out;
    }

    // ------------------------------------------------------------------ ouverture

    /** Ouvre une caisse. Renvoie un message d'erreur, ou null si tout est bon. */
    public static String open(ServerPlayer player, String caseId) {
        CaseConfig.ensureLoaded();
        CaseConfig.Case c = CaseConfig.CASES.get(caseId.toLowerCase());
        if (c == null) {
            return "Caisse inconnue : " + caseId + ".";
        }
        UUID id = player.getUUID();
        if (OPENING.contains(id)) {
            return "Une caisse est deja en cours d'ouverture, attends la fin de l'animation.";
        }
        if (CaseData.get(id, c.id) < 1) {
            return "Tu n'as pas de \"" + c.name + "\".";
        }
        List<CaseConfig.Loot> loot = usableLoot(c);
        CaseConfig.Loot win = roll(loot);
        if (win == null) {
            return "Cette caisse est vide ou mal configuree (voir fallenlegion-cases.json).";
        }
        markKnivesExclusive(loot);
        CaseData.add(id, c.id, -1);

        String resultLabel = applyReward(player, win);
        CaseConfig.Tier tier = CaseConfig.TIERS.get(win.tier);

        List<S2CCaseOpenPacket.Card> cards = new ArrayList<>();
        int winner = CARDS - 12 + RANDOM.nextInt(5); // 38..42 : la roulette passe devant beaucoup de cartes
        for (int i = 0; i < CARDS; i++) {
            CaseConfig.Loot l = i == winner ? win : roll(loot);
            cards.add(new S2CCaseOpenPacket.Card(l.displayLabel(), CaseConfig.TIERS.get(l.tier).rgb()));
        }
        S2CCaseOpenPacket packet = new S2CCaseOpenPacket(c.name, DURATION_MS, winner, RANDOM.nextInt(1001), resultLabel,
                tier.label(), tier.rgb(), cards);
        try {
            DomNet.sendCase(packet, player);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Animation de caisse impossible : {}", String.valueOf(t));
        }
        OPENING.add(id);
        fr.fallenlegion.Quests.event(player, fr.fallenlegion.Quests.Trigger.CRATES, 1);

        ChatFormatting color = nearest(tier.rgb());
        String name = player.getName().getString();
        String broadcast = tier.broadcast() ? name + " obtient " + resultLabel + " · " + tier.label() + " · " + c.name : null;
        List<String> lines = new ArrayList<>();
        lines.add("Tu obtiens " + resultLabel + " · " + tier.label());
        PENDING.add(new Pending(id, new int[]{DURATION_MS / 50 + 8}, lines, color, broadcast, color));
        return null;
    }

    private static void markKnivesExclusive(List<CaseConfig.Loot> loot) {
        List<String> ids = new ArrayList<>();
        for (CaseConfig.Loot l : loot) {
            if (l.type.equals("knife")) {
                ids.add(l.id);
            }
        }
        if (!ids.isEmpty()) {
            UnlockManager.addRewardsForced(ids);
        }
    }

    /** Donne le lot au joueur (doublon = XP). Renvoie le texte du resultat. */
    private static String applyReward(ServerPlayer player, CaseConfig.Loot l) {
        UUID id = player.getUUID();
        switch (l.type) {
            case "xp": {
                int amount = l.amount > 0 ? l.amount : (int) Math.max(1, Math.round(XpSources.xpNeededForNextLevel(player) * l.percent / 100.0));
                XpSources.award(player, amount, null, false);
                return "+" + amount + " XP";
            }
            case "streak":
            case "anim": {
                String key = l.type + ":" + l.id;
                String name = l.label != null && !l.label.isBlank() ? l.label : (l.type.equals("anim") ? "Animation " : "Série ") + l.id;
                if (UnlockManager.has(id, key)) {
                    int xp = (int) Math.max(1, Math.round(XpSources.xpNeededForNextLevel(player) * CaseConfig.duplicateXpPercent / 100.0));
                    XpSources.award(player, xp, null, false);
                    return name + " (doublon : +" + xp + " XP)";
                }
                UnlockManager.grantForced(player, key);
                fr.fallenlegion.Cosmetics.sync(player);
                return name;
            }
            case "trim": {
                String name = l.label != null && !l.label.isBlank() ? l.label : fr.fallenlegion.Trims.label(l.id);
                if (fr.fallenlegion.Trims.unlocked(id, l.id)) {
                    int xp = (int) Math.max(1, Math.round(XpSources.xpNeededForNextLevel(player) * CaseConfig.duplicateXpPercent / 100.0));
                    XpSources.award(player, xp, null, false);
                    return name + " (doublon : +" + xp + " XP)";
                }
                fr.fallenlegion.Trims.give(player, l.id, false);
                return name;
            }
            case "weapon":
            case "knife": {
                String name = l.label != null && !l.label.isBlank() ? l.label : UnlockManager.displayName(l.id);
                if (UnlockManager.has(id, l.id)) {
                    int xp = (int) Math.max(1, Math.round(XpSources.xpNeededForNextLevel(player) * CaseConfig.duplicateXpPercent / 100.0));
                    XpSources.award(player, xp, null, false);
                    return name + " (doublon : +" + xp + " XP)";
                }
                if (l.type.equals("weapon")) {
                    UnlockManager.grant(player, l.id, false);
                } else {
                    UnlockManager.grantForced(player, l.id);
                }
                return name;
            }
            default:
                return l.displayLabel();
        }
    }

    // ------------------------------------------------------------------ caisses offertes

    public static void give(UUID player, String caseId, int amount) {
        CaseData.add(player, caseId.toLowerCase(), amount);
    }

    public static void onDailyLogin(ServerPlayer player) {
        try {
            XpConfig.load();
            if (XpConfig.caseDailyCase.isEmpty()) {
                return;
            }
            CaseConfig.ensureLoaded();
            CaseConfig.Case c = CaseConfig.CASES.get(XpConfig.caseDailyCase.toLowerCase());
            if (c == null) {
                return;
            }
            CaseData.add(player.getUUID(), c.id, XpConfig.caseDailyAmount);
            fr.fallenlegion.Chat.send(player, fr.fallenlegion.Chat.Tag.CAISSE, fr.fallenlegion.Chat.text("Cadeau du jour : ")
                    .append(fr.fallenlegion.Chat.hl(fr.fallenlegion.Chat.Tag.CAISSE, XpConfig.caseDailyAmount + " × " + c.name))
                    .append(fr.fallenlegion.Chat.muted(" · menu CAISSES ou /caisses")));
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Caisse quotidienne : {}", String.valueOf(t));
        }
    }

    // ------------------------------------------------------------------ revelation (apres l'animation)

    /** Appele a chaque tick serveur. */
    public static void onServerTick() {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Pending> due = new ArrayList<>();
        for (Pending p : PENDING) {
            if (--p.ticks()[0] <= 0) {
                due.add(p);
            }
        }
        for (Pending p : due) {
            PENDING.remove(p);
            OPENING.remove(p.player());
            ServerPlayer sp = XpSources.findPlayer(p.player());
            if (sp != null) {
                for (String line : p.lines()) {
                    fr.fallenlegion.Chat.send(sp, fr.fallenlegion.Chat.Tag.CAISSE, Component.literal(line).withStyle(p.color()));
                }
            }
            if (p.broadcast() != null) {
                for (ServerPlayer other : XpSources.onlinePlayers()) {
                    fr.fallenlegion.Chat.send(other, fr.fallenlegion.Chat.Tag.CAISSE, Component.literal(p.broadcast()).withStyle(p.broadcastColor()));
                }
            }
        }
    }

    // ------------------------------------------------------------------ couleurs de chat

    private static final ChatFormatting[] CHAT = {ChatFormatting.BLACK, ChatFormatting.DARK_BLUE, ChatFormatting.DARK_GREEN,
            ChatFormatting.DARK_AQUA, ChatFormatting.DARK_RED, ChatFormatting.DARK_PURPLE, ChatFormatting.GOLD, ChatFormatting.GRAY,
            ChatFormatting.DARK_GRAY, ChatFormatting.BLUE, ChatFormatting.GREEN, ChatFormatting.AQUA, ChatFormatting.RED,
            ChatFormatting.LIGHT_PURPLE, ChatFormatting.YELLOW, ChatFormatting.WHITE};
    private static final int[] CHAT_RGB = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    /** Couleur de chat Minecraft la plus proche d'une couleur de palier. */
    public static ChatFormatting nearest(int rgb) {
        int best = 15;
        long bestD = Long.MAX_VALUE;
        for (int i = 1; i < CHAT_RGB.length; i++) {
            int dr = ((rgb >> 16) & 255) - ((CHAT_RGB[i] >> 16) & 255);
            int dg = ((rgb >> 8) & 255) - ((CHAT_RGB[i] >> 8) & 255);
            int db = (rgb & 255) - (CHAT_RGB[i] & 255);
            long d = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return CHAT[best];
    }
}
