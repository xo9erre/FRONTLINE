package fr.frontlinemain;

import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.SpawnPoint;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.border.WorldBorder;

/** Etat d'une partie BR en cours (une par GameSession). */
public class BrMatch {
    public final GameSession session;
    public final String mapName;
    public final Set<UUID> alive = new LinkedHashSet<>();
    public final Set<UUID> kitted = new HashSet<>();
    public final Map<UUID, Integer> kills = new HashMap<>();
    public final Set<Integer> usedSpawns = new HashSet<>();
    public int startCount;
    public int ticks;
    public UUID lastEliminated;

    // Zone (carre centre sur cx/cz, comme la bordure du monde)
    public String dimension = "minecraft:overworld";
    public double cx;
    public double cz;
    public double startSize;
    public double size;
    public int phase;
    public boolean shrinking;
    public boolean finalStage;
    public int stageTicks;
    public int stageTotal;
    public double fromSize;
    public double toSize;

    public BrMatch(GameSession session) {
        this.session = session;
        this.mapName = session.getMapDefinition().getName();
        initZone();
    }

    private void initZone() {
        BrConfig cfg = BrConfig.get();
        MapDefinition def = session.getMapDefinition();
        List<SpawnPoint> spawns = def.getSoloSpawns();
        BrMaps.MapData data = BrMaps.get(mapName);
        if (!spawns.isEmpty()) {
            dimension = spawns.get(0).getDimension();
        }
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (SpawnPoint s : spawns) {
            minX = Math.min(minX, s.getX());
            maxX = Math.max(maxX, s.getX());
            minZ = Math.min(minZ, s.getZ());
            maxZ = Math.max(maxZ, s.getZ());
        }
        if (spawns.isEmpty()) {
            minX = maxX = minZ = maxZ = 0;
        }
        if (data != null && data.zoneCenterX != null && data.zoneCenterZ != null) {
            cx = data.zoneCenterX;
            cz = data.zoneCenterZ;
        } else {
            cx = (minX + maxX) / 2.0;
            cz = (minZ + maxZ) / 2.0;
        }
        if (data != null && data.zoneSize != null && data.zoneSize > 2) {
            startSize = data.zoneSize;
        } else {
            // Assez grand pour contenir tous les spawns depuis le centre choisi, plus la marge.
            double half = Math.max(Math.max(Math.abs(maxX - cx), Math.abs(minX - cx)),
                    Math.max(Math.abs(maxZ - cz), Math.abs(minZ - cz)));
            startSize = Math.max(32.0, 2 * (half + cfg.autoZoneMargin));
        }
        size = startSize;
        phase = 0;
        shrinking = false;
        if (cfg.zonePhases.isEmpty()) {
            finalStage = true;
        } else {
            stageTotal = stageTicks = Math.max(1, cfg.zonePhases.get(0).waitSeconds * 20);
        }
    }

    /** Avance la zone d'un tick. Retourne un message a annoncer si la phase change, sinon null. */
    public String tickZone() {
        if (finalStage) {
            return null;
        }
        List<BrConfig.ZonePhase> phases = BrConfig.get().zonePhases;
        stageTicks--;
        if (shrinking) {
            double progress = 1.0 - (double) Math.max(0, stageTicks) / (double) stageTotal;
            size = fromSize + (toSize - fromSize) * progress;
        }
        if (stageTicks > 0) {
            return null;
        }
        if (!shrinking) {
            BrConfig.ZonePhase p = phases.get(phase);
            fromSize = size;
            toSize = Math.max(2.0, startSize * p.sizeFraction);
            shrinking = true;
            stageTotal = stageTicks = Math.max(1, p.shrinkSeconds * 20);
            return "LA ZONE SE RESSERRE ! (" + p.shrinkSeconds + " s)";
        }
        size = toSize;
        shrinking = false;
        phase++;
        if (phase >= phases.size()) {
            finalStage = true;
            return "ZONE FINALE. Plus de fermeture.";
        }
        int wait = phases.get(phase).waitSeconds;
        stageTotal = stageTicks = Math.max(1, wait * 20);
        return "Prochaine fermeture de zone dans " + wait + " s";
    }

    public float damagePerSecond() {
        BrConfig cfg = BrConfig.get();
        List<BrConfig.ZonePhase> phases = cfg.zonePhases;
        if (phases.isEmpty()) {
            return cfg.damageBeforeFirstPhase;
        }
        if (finalStage) {
            return phases.get(phases.size() - 1).damagePerSecond;
        }
        if (shrinking) {
            return phases.get(phase).damagePerSecond;
        }
        return phase == 0 ? cfg.damageBeforeFirstPhase : phases.get(phase - 1).damagePerSecond;
    }

    public boolean inZoneDimension(ServerPlayer p) {
        return p.level().dimension().location().toString().equals(dimension);
    }

    public boolean isOutside(ServerPlayer p) {
        if (!inZoneDimension(p)) {
            return false;
        }
        double half = size / 2.0;
        return Math.abs(p.getX() - cx) > half || Math.abs(p.getZ() - cz) > half;
    }

    /** Envoie au joueur une bordure "fictive" qui represente la zone (le vrai monde n'est pas modifie). */
    public void sendBorder(ServerPlayer p) {
        if (!inZoneDimension(p)) {
            return;
        }
        WorldBorder wb = new WorldBorder();
        wb.setCenter(cx, cz);
        wb.setWarningBlocks(4);
        wb.setWarningTime(10);
        if (shrinking && stageTicks > 0) {
            wb.lerpSizeBetween(size, toSize, stageTicks * 50L);
        } else {
            wb.setSize(size);
        }
        p.connection.send(new ClientboundInitializeBorderPacket(wb));
    }

    /** Remet au joueur la vraie bordure de son monde. */
    public static void resetBorder(ServerPlayer p) {
        p.connection.send(new ClientboundInitializeBorderPacket(p.serverLevel().getWorldBorder()));
    }

    public String zoneStatus() {
        if (finalStage) {
            return "zone finale";
        }
        int s = Math.max(0, stageTicks) / 20;
        return shrinking ? "se resserre (" + s + " s)" : "fermeture dans " + s + " s";
    }
}
