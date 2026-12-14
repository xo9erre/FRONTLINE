package fr.frontlinemain;

import com.codmatchmaking.game.GameMode;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * /br (alias /frontline), niveau OP 2.
 *
 *  /br map <carte> on|off
 *  /br zone <carte> auto | here [taille] | size <taille>
 *  /br chest <carte> add [pos] | remove [pos] | scan <rayon> | list | clear | fill | empty
 *  /br loot list | add hand <poids> | remove <n> | lrids
 *  /br info <carte> | status | reload
 */
public final class BrCommand {
    private static final SuggestionProvider<CommandSourceStack> MAPS =
            (ctx, b) -> SharedSuggestionProvider.suggest(MapRegistry.getInstance().getMapNames(), b);

    private BrCommand() {
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> mapArg() {
        return Commands.argument("map", StringArgumentType.word()).suggests(MAPS);
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var root = Commands.literal("br").requires(s -> s.hasPermission(2))
            .then(Commands.literal("map").then(mapArg()
                .then(Commands.literal("on").executes(c -> setEnabled(c, true)))
                .then(Commands.literal("off").executes(c -> setEnabled(c, false)))))
            .then(Commands.literal("zone").then(mapArg()
                .then(Commands.literal("auto").executes(BrCommand::zoneAuto))
                .then(Commands.literal("here").executes(c -> zoneHere(c, null))
                    .then(Commands.argument("size", DoubleArgumentType.doubleArg(16, 10000))
                        .executes(c -> zoneHere(c, DoubleArgumentType.getDouble(c, "size")))))
                .then(Commands.literal("size").then(Commands.argument("size", DoubleArgumentType.doubleArg(16, 10000))
                    .executes(BrCommand::zoneSize)))))
            .then(Commands.literal("chest").then(mapArg()
                .then(Commands.literal("add").executes(c -> chestAdd(c, null))
                    .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> chestAdd(c, BlockPosArgument.getLoadedBlockPos(c, "pos")))))
                .then(Commands.literal("remove").executes(c -> chestRemove(c, null))
                    .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> chestRemove(c, BlockPosArgument.getLoadedBlockPos(c, "pos")))))
                .then(Commands.literal("scan").then(Commands.argument("radius", IntegerArgumentType.integer(1, 256))
                    .executes(BrCommand::chestScan)))
                .then(Commands.literal("list").executes(BrCommand::chestList))
                .then(Commands.literal("clear").executes(BrCommand::chestClear))
                .then(Commands.literal("fill").executes(BrCommand::chestFill))
                .then(Commands.literal("empty").executes(BrCommand::chestEmpty))))
            .then(Commands.literal("loot")
                .then(Commands.literal("list").executes(BrCommand::lootList))
                .then(Commands.literal("add").then(Commands.literal("hand")
                    .then(Commands.argument("weight", IntegerArgumentType.integer(1, 1000)).executes(BrCommand::lootAddHand))))
                .then(Commands.literal("remove").then(Commands.argument("index", IntegerArgumentType.integer(1))
                    .executes(BrCommand::lootRemove)))
                .then(Commands.literal("lrids").executes(BrCommand::lootLrIds)))
            .then(Commands.literal("info").then(mapArg().executes(BrCommand::mapInfo)))
            .then(Commands.literal("status").executes(BrCommand::status))
            .then(Commands.literal("reload").executes(BrCommand::reload));
        var node = d.register(root);
        d.register(Commands.literal("frontline").requires(s -> s.hasPermission(2)).redirect(node));
    }

    // ------------------------------------------------------------------ utilitaires

    private static void ok(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), true);
    }

    private static void info(CommandContext<CommandSourceStack> c, String text, ChatFormatting color) {
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }

    private static int fail(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
        return 0;
    }

    private static String mapName(CommandContext<CommandSourceStack> c) {
        return StringArgumentType.getString(c, "map");
    }

    private static MapDefinition mapDef(CommandContext<CommandSourceStack> c) {
        return MapRegistry.getInstance().getMap(mapName(c));
    }

    private static String dim(ServerLevel level) {
        return level.dimension().location().toString();
    }

    /** Bloc vise par le joueur (8 blocs max). */
    private static BlockPos lookedAt(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        HitResult hit = p.pick(8.0D, 1.0F, false);
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos();
        }
        return null;
    }

    // ------------------------------------------------------------------ map

    private static int setEnabled(CommandContext<CommandSourceStack> c, boolean on) {
        MapDefinition def = mapDef(c);
        if (def == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        if (on && def.getGameMode() != GameMode.FFA) {
            return fail(c, "La carte doit etre en FFA : /tdm setmode " + def.getName() + " ffa");
        }
        BrMaps.getOrCreate(def.getName()).enabled = on;
        BrMaps.save();
        ok(c, "Battle Royale " + (on ? "ACTIVE" : "desactive") + " sur " + def.getName());
        if (on) {
            int spawns = def.getSoloSpawns().size();
            if (spawns < def.getMaxPlayers()) {
                info(c, "Attention : " + spawns + " spawns solo pour " + def.getMaxPlayers()
                        + " joueurs max. Ajoute des spawns (/tdm ... solo) pour eviter les doublons.", ChatFormatting.YELLOW);
            }
            if (BrMaps.get(def.getName()).chests.isEmpty()) {
                info(c, "Aucun coffre enregistre : /br chest " + def.getName() + " scan <rayon> ou add.", ChatFormatting.YELLOW);
            }
        }
        return 1;
    }

    // ------------------------------------------------------------------ zone

    private static int zoneAuto(CommandContext<CommandSourceStack> c) {
        if (mapDef(c) == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        BrMaps.MapData d = BrMaps.getOrCreate(mapName(c));
        d.zoneCenterX = null;
        d.zoneCenterZ = null;
        d.zoneSize = null;
        BrMaps.save();
        ok(c, "Zone automatique (calculee depuis les spawns solo) pour " + mapName(c));
        return 1;
    }

    private static int zoneHere(CommandContext<CommandSourceStack> c, Double size) {
        if (mapDef(c) == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        Vec3 pos = c.getSource().getPosition();
        BrMaps.MapData d = BrMaps.getOrCreate(mapName(c));
        d.zoneCenterX = Math.floor(pos.x) + 0.5;
        d.zoneCenterZ = Math.floor(pos.z) + 0.5;
        if (size != null) {
            d.zoneSize = size;
        }
        BrMaps.save();
        ok(c, "Centre de zone : " + d.zoneCenterX + " / " + d.zoneCenterZ
                + (d.zoneSize != null ? ", taille " + d.zoneSize.intValue() : ", taille auto"));
        return 1;
    }

    private static int zoneSize(CommandContext<CommandSourceStack> c) {
        if (mapDef(c) == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        BrMaps.MapData d = BrMaps.getOrCreate(mapName(c));
        d.zoneSize = DoubleArgumentType.getDouble(c, "size");
        BrMaps.save();
        ok(c, "Taille de depart de la zone : " + d.zoneSize.intValue() + " blocs (cote du carre)");
        return 1;
    }

    // ------------------------------------------------------------------ coffres

    private static int chestAdd(CommandContext<CommandSourceStack> c, BlockPos pos) throws CommandSyntaxException {
        if (mapDef(c) == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        if (pos == null) {
            pos = lookedAt(c);
        }
        if (pos == null) {
            return fail(c, "Vise un coffre (8 blocs max) ou donne une position.");
        }
        ServerLevel level = c.getSource().getLevel();
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof net.minecraft.world.Container)) {
            return fail(c, "Pas de conteneur en " + pos.toShortString());
        }
        BrMaps.MapData d = BrMaps.getOrCreate(mapName(c));
        BrMaps.ChestPos cp = new BrMaps.ChestPos(dim(level), pos.getX(), pos.getY(), pos.getZ());
        if (d.chests.stream().anyMatch(cp::same)) {
            return fail(c, "Coffre deja enregistre.");
        }
        d.chests.add(cp);
        BrMaps.save();
        ok(c, "Coffre ajoute (" + d.chests.size() + " au total) : " + cp);
        return 1;
    }

    private static int chestRemove(CommandContext<CommandSourceStack> c, BlockPos pos) throws CommandSyntaxException {
        if (pos == null) {
            pos = lookedAt(c);
        }
        if (pos == null) {
            return fail(c, "Vise un coffre ou donne une position.");
        }
        BrMaps.MapData d = BrMaps.get(mapName(c));
        if (d == null) {
            return fail(c, "Aucune donnee BR pour " + mapName(c));
        }
        BrMaps.ChestPos cp = new BrMaps.ChestPos(dim(c.getSource().getLevel()), pos.getX(), pos.getY(), pos.getZ());
        if (!d.chests.removeIf(cp::same)) {
            return fail(c, "Ce coffre n'etait pas enregistre.");
        }
        BrMaps.save();
        ok(c, "Coffre retire (" + d.chests.size() + " restants).");
        return 1;
    }

    private static int chestScan(CommandContext<CommandSourceStack> c) {
        if (mapDef(c) == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        int r = IntegerArgumentType.getInteger(c, "radius");
        ServerLevel level = c.getSource().getLevel();
        Vec3 o = c.getSource().getPosition();
        BrMaps.MapData d = BrMaps.getOrCreate(mapName(c));
        String dim = dim(level);
        int added = 0;
        int minCx = ((int) Math.floor(o.x) - r) >> 4;
        int maxCx = ((int) Math.floor(o.x) + r) >> 4;
        int minCz = ((int) Math.floor(o.z) - r) >> 4;
        int maxCz = ((int) Math.floor(o.z) + r) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                for (BlockEntity be : List.copyOf(chunk.getBlockEntities().values())) {
                    if (!(be instanceof ChestBlockEntity) && !(be instanceof BarrelBlockEntity)) {
                        continue;
                    }
                    BlockPos p = be.getBlockPos();
                    if (Math.abs(p.getX() + 0.5 - o.x) > r || Math.abs(p.getZ() + 0.5 - o.z) > r) {
                        continue;
                    }
                    BrMaps.ChestPos cp = new BrMaps.ChestPos(dim, p.getX(), p.getY(), p.getZ());
                    if (d.chests.stream().noneMatch(cp::same)) {
                        d.chests.add(cp);
                        added++;
                    }
                }
            }
        }
        BrMaps.save();
        ok(c, added + " coffres/tonneaux ajoutes dans un carre de " + (2 * r) + " blocs (" + d.chests.size() + " au total).");
        return added;
    }

    private static int chestList(CommandContext<CommandSourceStack> c) {
        BrMaps.MapData d = BrMaps.get(mapName(c));
        if (d == null || d.chests.isEmpty()) {
            info(c, "Aucun coffre pour " + mapName(c), ChatFormatting.YELLOW);
            return 0;
        }
        info(c, d.chests.size() + " coffres :", ChatFormatting.GOLD);
        int i = 0;
        for (BrMaps.ChestPos cp : d.chests) {
            if (++i > 50) {
                info(c, "... (" + (d.chests.size() - 50) + " de plus, voir config/frontlinemain/maps.json)", ChatFormatting.GRAY);
                break;
            }
            info(c, " - " + cp, ChatFormatting.WHITE);
        }
        return d.chests.size();
    }

    private static int chestClear(CommandContext<CommandSourceStack> c) {
        BrMaps.MapData d = BrMaps.get(mapName(c));
        if (d == null) {
            return fail(c, "Aucune donnee BR pour " + mapName(c));
        }
        int n = d.chests.size();
        d.chests.clear();
        BrMaps.save();
        ok(c, n + " coffres oublies (les blocs ne sont pas touches).");
        return n;
    }

    private static int chestFill(CommandContext<CommandSourceStack> c) {
        int n = BrChests.fill(c.getSource().getServer(), BrMaps.get(mapName(c)), c.getSource().getLevel().getRandom());
        ok(c, n + " coffres remplis (test).");
        return n;
    }

    private static int chestEmpty(CommandContext<CommandSourceStack> c) {
        int n = BrChests.clear(c.getSource().getServer(), BrMaps.get(mapName(c)));
        ok(c, n + " coffres vides.");
        return n;
    }

    // ------------------------------------------------------------------ loot

    private static int lootList(CommandContext<CommandSourceStack> c) {
        BrLoot.Table t = BrLoot.get();
        info(c, "Loot : " + t.entries.size() + " entrees, " + t.minItemsPerChest + " a " + t.maxItemsPerChest
                + " objets par coffre", ChatFormatting.GOLD);
        int i = 1;
        for (BrLoot.Entry e : t.entries) {
            info(c, (i++) + ". " + e.describe(), ChatFormatting.WHITE);
        }
        return t.entries.size();
    }

    private static int lootAddHand(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        ItemStack held = p.getMainHandItem();
        if (held.isEmpty() || BrKit.isTagged(held)) {
            return fail(c, "Tiens en main l'objet a ajouter au loot.");
        }
        BrLoot.Entry e = BrLoot.addStack(held.copy(), IntegerArgumentType.getInteger(c, "weight"));
        ok(c, "Ajoute au loot : " + e.describe());
        return 1;
    }

    private static int lootRemove(CommandContext<CommandSourceStack> c) {
        int idx = IntegerArgumentType.getInteger(c, "index") - 1;
        BrLoot.Table t = BrLoot.get();
        if (idx < 0 || idx >= t.entries.size()) {
            return fail(c, "Numero invalide (voir /br loot list).");
        }
        BrLoot.Entry e = t.entries.remove(idx);
        BrLoot.save();
        ok(c, "Retire : " + e.describe());
        return 1;
    }

    private static int lootLrIds(CommandContext<CommandSourceStack> c) {
        List<String> thr = LrCompat.throwableIds();
        List<String> con = LrCompat.consumableIds();
        info(c, "Grenades LR (" + thr.size() + ") : " + String.join(", ", thr), ChatFormatting.WHITE);
        info(c, "Consommables LR (" + con.size() + ") : " + (con.isEmpty()
                ? "liste non disponible dans cette version (utilise /br loot add hand)" : String.join(", ", con)), ChatFormatting.WHITE);
        FrontlineMain.LOGGER.info("[frontlinemain] LR throwables: {}", thr);
        FrontlineMain.LOGGER.info("[frontlinemain] LR consumables: {}", con);
        return thr.size() + con.size();
    }

    // ------------------------------------------------------------------ divers

    private static int mapInfo(CommandContext<CommandSourceStack> c) {
        MapDefinition def = mapDef(c);
        if (def == null) {
            return fail(c, "Carte inconnue : " + mapName(c));
        }
        BrMaps.MapData d = BrMaps.get(def.getName());
        info(c, "== " + def.getName() + " ==", ChatFormatting.GOLD);
        info(c, "Mode codmatchmaking : " + def.getGameMode() + (def.getGameMode() == GameMode.FFA ? "" : " (doit etre FFA)"), ChatFormatting.WHITE);
        info(c, "BR active : " + (d != null && d.enabled), ChatFormatting.WHITE);
        info(c, "Spawns solo : " + def.getSoloSpawns().size() + " / joueurs " + def.getMinPlayers() + "-" + def.getMaxPlayers(), ChatFormatting.WHITE);
        info(c, "Coffres : " + (d == null ? 0 : d.chests.size()), ChatFormatting.WHITE);
        String zone = (d == null || d.zoneCenterX == null) ? "centre auto" : "centre " + d.zoneCenterX + " / " + d.zoneCenterZ;
        zone += (d == null || d.zoneSize == null) ? ", taille auto" : ", taille " + d.zoneSize.intValue();
        info(c, "Zone : " + zone, ChatFormatting.WHITE);
        info(c, "Duree max : " + BrConfig.get().matchTicks() / 20 + " s", ChatFormatting.WHITE);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        List<BrMatch> list = BrManager.matches();
        if (list.isEmpty()) {
            info(c, "Aucune partie BR en cours.", ChatFormatting.YELLOW);
        }
        for (BrMatch m : list) {
            info(c, m.mapName + " : " + m.alive.size() + "/" + m.startCount + " en vie, zone " + (int) m.size
                    + " blocs, " + m.zoneStatus(), ChatFormatting.WHITE);
        }
        return list.size();
    }

    private static int reload(CommandContext<CommandSourceStack> c) {
        FrontlineMain.reloadAll();
        Rewards.syncRankAll(c.getSource().getServer());
        ok(c, "Config, cartes et loot recharges.");
        return 1;
    }
}
