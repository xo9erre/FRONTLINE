package fr.fallenlegion;

import java.util.ArrayList;
import java.util.List;

/** config/fallenlegion/config.json */
public class BrConfig {
    private static BrConfig instance = new BrConfig();

    /** Arme donnee a tout le monde au debut (id TaCZ). gat:glock_19 = pack "Guns and Targets". */
    public String startWeapon = "gat:glock_19";
    /** Arme de secours si startWeapon n'existe pas sur le serveur. */
    public String fallbackWeapon = "tacz:glock_17";
    /** Emplacement (0-8, barre rapide) de la caisse de munitions infinie. Les 5 autres places libres sont 0-4 si = 5. */
    public int ammoBoxSlot = 5;
    /** Nombre d'emplacements libres (hors caisse de munitions). */
    public int freeSlots = 5;
    /** Interdit la seconde main (sinon elle ferait un 7e emplacement). */
    public boolean lockOffhand = true;
    /** Coupe la regeneration naturelle (codmatchmaking remplit la faim en permanence, ce qui soigne en continu). */
    public boolean disableNaturalRegen = true;
    /** Si la regle keepInventory est active, lache quand meme le butin du mort au sol. */
    public boolean dropLootOnDeath = true;
    /** Affiche survivants + zone dans la barre d'action. */
    public boolean actionBar = true;
    /** Duree max de la partie en secondes. 0 = calculee a partir des phases de zone + 120 s. */
    public int matchTimeSeconds = 0;

    /** Zone automatique : marge ajoutee autour des spawns solo (en blocs). */
    public double autoZoneMargin = 32.0;
    /** Degats par seconde hors zone avant la premiere fermeture. */
    public float damageBeforeFirstPhase = 1.0F;
    /** Temps passe a la taille finale avant la fin forcee (s). */
    public int finalPhaseSeconds = 90;
    public List<ZonePhase> zonePhases = defaultPhases();

    // ---------------------------------------------------------------- vote de fin de match
    /** Vote du mode de jeu puis de la carte (sinon : vote de carte d'origine de codmatchmaking). */
    public boolean modeVote = true;
    public int modeVoteSeconds = 15;
    public int mapVoteSeconds = 15;
    /** L'ecran de vote affiche 6 lignes au plus sur un petit ecran. */
    public int maxVoteOptions = 6;

    // ---------------------------------------------------------------- infecte
    /** Arme des infectes : objet, ou id de couteau / grenade LR (MeleeWeaponId, ThrowableId). */
    public String infectedWeapon = "minecraft:iron_sword";
    /** 1 infecte de depart pour ce nombre de joueurs (6 = 1 infecte pour 6, au moins 1). */
    public int infectedRatio = 6;
    /** Niveau de vitesse des infectes (0 = Vitesse I, 1 = Vitesse II, -1 = aucune). */
    public int infectedSpeed = 1;
    /** XP codmatchmaking donnee a chaque survivant en fin de partie. */
    public int infectedSurviveXp = 200;
    /** Duree d'une partie Infecte en minutes (remplace le chrono de la carte). */
    public int infectedMinutes = 15;
    /** Infecte avec bots : participants au total (joueurs + bots). */
    public int infectedBotTotal = 8;

    // ---------------------------------------------------------------- survie
    /** Arme de depart en Survie : objet, ou id de couteau LR. */
    public String coopWeapon = "minecraft:iron_sword";
    /** Caisses de ravitaillement posees a chaque vague (au plus ; joueurs + 2 sinon). */
    public int coopCratesMax = 6;
    /** Vitesse des zombies a la vague 1 (1.0 = vanilla), +2 % par vague, plafond x1.8. */
    public double coopZombieSpeed = 1.3;
    /** Degats ajoutes a tous les monstres (le serveur est en facile), +0.5 par vague en plus. */
    public double coopDamageBonus = 2.0;
    /** Armes de la boutique Survie (menu Stats > SURVIE). */
    public String coopShopPistol = "tacz:glock_17";
    public String coopShopSmg = "tacz:hk_mp5a5";
    public String coopShopRifle = "tacz:type_81";
    /** XP de kill codmatchmaking donnee pour un monstre, en % de l'XP d'un kill de joueur. */
    public int coopKillXpPercent = 20;

    // ---------------------------------------------------------------- bots
    /** Vote des bots au debut des parties TDM / FFA (hors ranked, BR, Infecte, Survie, Gun Game). */
    public boolean botsEnabled = true;
    public int botVoteSeconds = 15;
    /** TDM : chaque equipe est completee jusqu'a ce nombre (joueurs + bots). */
    public int botTeamSize = 4;
    /** FFA : participants au total (joueurs + bots). */
    public int botFfaTotal = 6;
    /** XP de kill codmatchmaking pour un bot, en % d'un kill de joueur. */
    public int botKillXpPercent = 50;
    /** Dispersion du tir des bots en degres (plus haut = moins precis), x1.6 sur une cible qui bouge. */
    public double botSpread = 3.0;
    /** Temps de reaction avant le premier tir sur une cible (ticks), + 0 a 10 au hasard. */
    public int botReactionTicks = 16;
    /** Degats des bots sur les joueurs, en % des degats de l'arme. */
    public int botDamagePercent = 60;
    /** Armes TaCZ des bots (une au hasard par bot). */
    public java.util.List<String> botWeapons = new java.util.ArrayList<>(java.util.List.of(
            "tacz:type_81", "tacz:hk_mp5a5", "tacz:ump45", "tacz:ak47", "tacz:m4a1"));

    // ---------------------------------------------------------------- ranked
    public int rankedKillPoints = 10;
    /** Ajoute a chaque mort (negatif = perte). */
    public int rankedDeathPoints = -5;
    /** Les points ne descendent pas sous cette valeur. */
    public int rankedMinPoints = 0;

    // ---------------------------------------------------------------- rangs
    /** Rangs du plus bas au plus haut (icones fournies pour 6 rangs ; au-dela, l'icone du dernier). */
    public List<String> rankNames = new ArrayList<>(List.of("Bronze", "Argent", "Or", "Platine", "Diamant", "Elite"));
    /** Divisions par rang : 3 = Argent I, Argent II, Argent III (icones fournies pour 3). */
    public int divisionsPerRank = 3;
    /** Points pour passer du tout premier palier (Bronze I) au suivant (Bronze II). */
    public int rankFirstStep = 100;
    /** Points pour passer de l'avant-dernier palier au dernier (Elite II vers Elite III). */
    public int rankLastStep = 600;
    /**
     * Forme de la courbe entre les deux : "geometrique" (chaque palier coute un peu plus cher que
     * le precedent, en pourcentage constant) ou "lineaire" (augmentation constante en points).
     */
    public String rankCurve = "geometrique";
    /**
     * Protection contre la retrogradation : une fois un palier atteint, on ne le perd que si on
     * descend sous son seuil de plus de cette fraction de la marche precedente (0.25 = 25 %).
     * 0 = aucune protection.
     */
    public double rankProtection = 0.25;
    // ---------------------------------------------------------------- saisons
    /** Saisons ranked (fin et reset UNIQUEMENT a la main : /fl saison fin). false = pas de saisons. */
    public boolean seasons = true;
    /**
     * Commandes de fin de saison selon le meilleur RANG atteint (nom de rankNames), {player} et
     * {rank} remplaces. Ex. "Or": ["tdmweapon give {player} knife_skins:karambit_or"].
     */
    public java.util.Map<String, List<String>> seasonRewards = new java.util.LinkedHashMap<>();

    /** Armes tenues par le top 1, 2 et 3 sur le podium du classement (pack TaCZ de base). */
    public List<String> podiumWeapons = new ArrayList<>(List.of("tacz:rpg7", "tacz:ai_awp", "tacz:m249"));

    private transient int[] thresholds;

    /** Seuils cumules de chaque palier (index 0 = 0 point), arrondis a 5. */
    public int[] rankThresholds() {
        if (thresholds != null) {
            return thresholds;
        }
        int n = Math.max(1, rankNames.size() * Math.max(1, divisionsPerRank));
        int[] t = new int[n];
        double first = Math.max(1, rankFirstStep);
        double last = Math.max(1, rankLastStep);
        boolean linear = "lineaire".equalsIgnoreCase(rankCurve) || "linear".equalsIgnoreCase(rankCurve);
        double total = 0;
        for (int i = 0; i < n - 1; i++) {
            double k = n > 2 ? (double) i / (n - 2) : 0;
            double step = linear ? first + (last - first) * k : first * Math.pow(last / first, k);
            total += step;
            t[i + 1] = (int) (Math.round(total / 5.0) * 5);
        }
        thresholds = t;
        return t;
    }

    /** Palier atteint avec ces points (0 = premier rang, premiere division). */
    public int rankIndex(int points) {
        int[] t = rankThresholds();
        int idx = 0;
        for (int i = 0; i < t.length; i++) {
            if (points >= t[i]) {
                idx = i;
            }
        }
        return idx;
    }

    public int divisions() {
        return Math.max(1, divisionsPerRank);
    }

    public static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 1 && n <= r.length ? r[n - 1] : String.valueOf(n);
    }

    /** Nom du palier, ex. "Argent II". */
    public String rankName(int index) {
        if (rankNames.isEmpty()) {
            return "";
        }
        String name = rankNames.get(rankTier(index));
        return divisions() > 1 ? name + " " + roman(index % divisions() + 1) : name;
    }

    /** Rang (0 = premier nom de rankNames) d'un palier. */
    public int rankTier(int index) {
        return Math.min(rankNames.size() - 1, index / divisions());
    }

    /** Division (0 = I) d'un palier. */
    public int rankDivision(int index) {
        return index % divisions();
    }

    /** Points du palier suivant, -1 au palier maximal. */
    public int nextThreshold(int points) {
        int[] t = rankThresholds();
        int idx = rankIndex(points);
        return idx + 1 < t.length ? t[idx + 1] : -1;
    }

    public String tierFor(int points) {
        return rankName(rankIndex(points));
    }

    public static class ZonePhase {
        /** Attente avant de commencer a retrecir (s). */
        public int waitSeconds;
        /** Duree du retrecissement (s). */
        public int shrinkSeconds;
        /** Taille visee, en fraction de la taille de depart (0.5 = moitie). */
        public double sizeFraction;
        /** Degats par seconde hors zone pendant cette phase. */
        public float damagePerSecond;

        public ZonePhase() {
        }

        public ZonePhase(int wait, int shrink, double fraction, float damage) {
            this.waitSeconds = wait;
            this.shrinkSeconds = shrink;
            this.sizeFraction = fraction;
            this.damagePerSecond = damage;
        }
    }

    private static List<ZonePhase> defaultPhases() {
        List<ZonePhase> list = new ArrayList<>();
        list.add(new ZonePhase(60, 60, 0.55, 1.0F));
        list.add(new ZonePhase(45, 45, 0.30, 2.0F));
        list.add(new ZonePhase(40, 40, 0.14, 3.0F));
        list.add(new ZonePhase(30, 30, 0.04, 5.0F));
        return list;
    }

    public static BrConfig get() {
        return instance;
    }

    public static void load() {
        BrConfig c = Json.load("config.json", BrConfig.class, BrConfig::new);
        if (c.zonePhases == null) {
            c.zonePhases = defaultPhases();
        }
        if (c.botWeapons == null || c.botWeapons.isEmpty()) {
            c.botWeapons = new BrConfig().botWeapons;
        }
        if (c.podiumWeapons == null) {
            c.podiumWeapons = new ArrayList<>();
        }
        if (c.seasonRewards == null) {
            c.seasonRewards = new java.util.LinkedHashMap<>();
        }
        if (c.rankNames == null || c.rankNames.isEmpty()) {
            c.rankNames = new ArrayList<>(List.of("Bronze", "Argent", "Or", "Platine", "Diamant", "Elite"));
        }
        c.maxVoteOptions = Math.max(2, Math.min(10, c.maxVoteOptions));
        c.freeSlots = Math.max(1, Math.min(8, c.freeSlots));
        c.ammoBoxSlot = Math.max(0, Math.min(8, c.ammoBoxSlot));
        instance = c;
    }

    /** Duree totale prevue de la partie en ticks. */
    public int matchTicks() {
        if (matchTimeSeconds > 0) {
            return matchTimeSeconds * 20;
        }
        int total = finalPhaseSeconds + 120;
        for (ZonePhase p : zonePhases) {
            total += Math.max(0, p.waitSeconds) + Math.max(0, p.shrinkSeconds);
        }
        return total * 20;
    }
}
