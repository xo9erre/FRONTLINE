package fr.fallenlegion.core.dom;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import fr.fallenlegion.core.LrBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Mode Domination pour COD Matchmaking : une map qui a des points de capture (/tdmdom add) devient une map domination.
 * - Les points se capturent en restant dedans ; a plusieurs on capture plus vite ; a deux equipes c'est conteste.
 * - Chaque point possede rapporte des points a son equipe a intervalle regulier (le score = rouge/bleu du mod).
 * - Les kills ne donnent plus de points (stats et XP conservees).
 * - La limite de score = l'objectif de la map (/tdm setobj), le chrono = celui de la map.
 * Tout passe par reflexion sur GameSession.
 */
public final class DomManager {

    private static final class PointState {
        final DomPoint point;
        double progress; // +1 = rouge, -1 = bleu
        int owner;       // 0 neutre, 1 rouge, 2 bleu
        boolean contested;

        PointState(DomPoint point) {
            this.point = point;
        }
    }

    private static final class State {
        final List<PointState> points = new ArrayList<>();
        int tick;
    }

    private static final Map<Object, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private DomManager() {}

    // ------------------------------------------------------------------ hooks (appeles par le mixin)

    public static void onStartMatch(Object session) {
        try {
            DomConfig.load();
            Object mapDef = call(session, "getMapDefinition");
            String map = String.valueOf(call(mapDef, "getName"));
            if (!fr.fallenlegion.core.ModeStore.DOMINATION.equals(fr.fallenlegion.core.ModeStore.get(map))) {
                return;
            }
            List<DomPoint> defs = DomStore.get(map);
            if (defs.isEmpty()) {
                say(session, "DOMINATION : aucun point sur cette map ! Utilise /tdmdom add " + map + " A (match normal en attendant).",
                        ChatFormatting.RED);
                return;
            }
            State st = new State();
            for (DomPoint d : defs) {
                st.points.add(new PointState(d));
            }
            STATES.put(session, st);
            setInt(session, "redScore", 0);
            setInt(session, "blueScore", 0);
            StringBuilder names = new StringBuilder();
            for (DomPoint d : defs) {
                names.append(names.length() == 0 ? "" : ", ").append(d.name);
            }
            say(session, "DOMINATION - capture les points (" + names + ") pour marquer !", ChatFormatting.GOLD);
            LrBridge.LOGGER.info("[FallenLegion] Domination demarree sur {} avec {} points.", map, defs.size());
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Domination onStartMatch : {}", String.valueOf(t));
        }
    }

    /** Remplace recordKill : stats/serie/soin uniquement, pas de points de score. Renvoie true = annuler l'original. */
    @SuppressWarnings("unchecked")
    public static boolean onKill(Object session, ServerPlayer killer) {
        if (STATES.get(session) == null) {
            return false;
        }
        try {
            if (killer == null || !isPlaying(session)) {
                return true;
            }
            UUID id = killer.getUUID();
            Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
            if (teams.get(id) == null) {
                return true;
            }
            ((Map<UUID, Integer>) getField(session, "playerKills")).merge(id, 1, Integer::sum);
            ((Map<UUID, Integer>) getField(session, "playerKillStreaks")).merge(id, 1, Integer::sum);
            killer.setHealth(killer.getMaxHealth());
            killer.displayClientMessage(Component.literal("+1 KILL").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD), true);
            call(session, "syncScoreboardToAll");
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Domination onKill : {}", String.valueOf(t));
        }
        return true;
    }

    /** Fin de match : on dit aux clients de masquer l'interface. */
    @SuppressWarnings("unchecked")
    public static void onEndMatch(Object session) {
        State st = STATES.remove(session);
        if (st == null) {
            return;
        }
        try {
            Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
            for (UUID id : new ArrayList<>(teams.keySet())) {
                Object online = call(session, "getOnlinePlayer", id);
                if (online instanceof ServerPlayer p) {
                    DomNet.sendToPlayer(new S2CDominationPacket(false, 0, 0, 0, 0, new ArrayList<>()), p);
                }
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Domination onEndMatch : {}", String.valueOf(t));
        }
    }

    @SuppressWarnings("unchecked")
    public static void onTick(Object session, MinecraftServer server) {
        State st = STATES.get(session);
        if (st == null) {
            return;
        }
        try {
            if (!isPlaying(session)) {
                return;
            }
            Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");

            // 1) presence des joueurs sur chaque point
            int n = st.points.size();
            int[] red = new int[n];
            int[] blue = new int[n];
            for (Map.Entry<UUID, Object> e : new ArrayList<>(teams.entrySet())) {
                Object online = call(session, "getOnlinePlayer", e.getKey());
                if (!(online instanceof ServerPlayer p) || !isAlive(p)) {
                    continue;
                }
                String dim = p.level().dimension().location().toString();
                double x = p.getX();
                double y = p.getY();
                double z = p.getZ();
                boolean isRed = "RED".equals(teamName(e.getValue()));
                for (int i = 0; i < n; i++) {
                    if (st.points.get(i).point.contains(dim, x, y, z)) {
                        if (isRed) {
                            red[i]++;
                        } else {
                            blue[i]++;
                        }
                    }
                }
            }

            // 2) capture
            double base = 1.0 / (DomConfig.captureSeconds * 20.0);
            for (int i = 0; i < n; i++) {
                PointState ps = st.points.get(i);
                ps.contested = red[i] > 0 && blue[i] > 0;
                if (!ps.contested) {
                    if (red[i] > 0) {
                        ps.progress = Math.min(1.0, ps.progress + base * Math.min(red[i], 3));
                    } else if (blue[i] > 0) {
                        ps.progress = Math.max(-1.0, ps.progress - base * Math.min(blue[i], 3));
                    }
                }
                updateOwner(session, ps);
            }

            // 3) score
            st.tick++;
            int interval = DomConfig.scoreIntervalSeconds * 20;
            if (st.tick % interval == 0) {
                int rs = getInt(session, "redScore");
                int bs = getInt(session, "blueScore");
                for (PointState ps : st.points) {
                    if (ps.owner == 1) {
                        rs += DomConfig.pointsPerHold;
                    } else if (ps.owner == 2) {
                        bs += DomConfig.pointsPerHold;
                    }
                }
                setInt(session, "redScore", rs);
                setInt(session, "blueScore", bs);
                call(session, "syncStateToAll");
                Object mapDef = call(session, "getMapDefinition");
                int limit = ((Number) call(mapDef, "getKillLimit")).intValue();
                if (limit > 0 && (rs >= limit || bs >= limit)) {
                    call(session, "endMatch");
                    return;
                }
            }

            // 4) interface : 4 mises a jour par seconde
            if (st.tick % 5 == 0) {
                sendUi(session, st, teams);
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Domination onTick : {}", String.valueOf(t));
        }
    }

    // ------------------------------------------------------------------ logique

    private static void updateOwner(Object session, PointState ps) throws Exception {
        if (ps.owner == 1 && ps.progress <= 0) {
            ps.owner = 0;
            say(session, "Point " + ps.point.name + " neutralise !", ChatFormatting.GRAY);
        } else if (ps.owner == 2 && ps.progress >= 0) {
            ps.owner = 0;
            say(session, "Point " + ps.point.name + " neutralise !", ChatFormatting.GRAY);
        }
        if (ps.progress >= 1.0 && ps.owner != 1) {
            ps.owner = 1;
            say(session, "Point " + ps.point.name + " capture par l'equipe ROUGE !", ChatFormatting.RED);
        } else if (ps.progress <= -1.0 && ps.owner != 2) {
            ps.owner = 2;
            say(session, "Point " + ps.point.name + " capture par l'equipe BLEUE !", ChatFormatting.BLUE);
        }
    }

    private static void sendUi(Object session, State st, Map<UUID, Object> teams) throws Exception {
        int rs = getInt(session, "redScore");
        int bs = getInt(session, "blueScore");
        Object mapDef = call(session, "getMapDefinition");
        int limit = ((Number) call(mapDef, "getKillLimit")).intValue();
        List<S2CDominationPacket.PointInfo> infos = new ArrayList<>();
        for (PointState ps : st.points) {
            DomPoint d = ps.point;
            infos.add(new S2CDominationPacket.PointInfo(d.name, d.dimension, (int) Math.round(d.x), (int) Math.round(d.y),
                    (int) Math.round(d.z), (int) Math.round(d.radius), ps.owner, (int) Math.round(ps.progress * 1000), ps.contested));
        }
        for (Map.Entry<UUID, Object> e : new ArrayList<>(teams.entrySet())) {
            Object online = call(session, "getOnlinePlayer", e.getKey());
            if (online instanceof ServerPlayer p) {
                int myTeam = "RED".equals(teamName(e.getValue())) ? 0 : 1;
                DomNet.sendToPlayer(new S2CDominationPacket(true, myTeam, rs, bs, limit, infos), p);
            }
        }
    }

    // ------------------------------------------------------------------ utilitaires (reflexion)

    private static boolean isPlaying(Object session) throws Exception {
        Object state = getField(session, "state");
        return state instanceof Enum<?> e && "PLAYING".equals(e.name());
    }

    private static String teamName(Object team) {
        return team instanceof Enum<?> e ? e.name() : String.valueOf(team);
    }

    private static boolean isAlive(ServerPlayer player) {
        try {
            return (Boolean) player.getClass().getMethod("m_6084_").invoke(player);
        } catch (Throwable t) {
            return true;
        }
    }

    private static void say(Object session, String text, ChatFormatting color) throws Exception {
        call(session, "broadcastMessage", Component.literal(text).withStyle(color));
    }

    private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // on remonte la hierarchie
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object getField(Object o, String name) throws Exception {
        return findField(o.getClass(), name).get(o);
    }

    private static int getInt(Object o, String name) throws Exception {
        return findField(o.getClass(), name).getInt(o);
    }

    private static void setInt(Object o, String name, int v) throws Exception {
        findField(o.getClass(), name).setInt(o, v);
    }

    private static Method findMethod(Class<?> c, String name) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        return findMethod(o.getClass(), name).invoke(o, args);
    }
}
