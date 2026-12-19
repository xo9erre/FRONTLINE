package fr.fallenlegion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Remplissage / vidage des coffres enregistres d'une carte. */
public final class BrChests {
    private BrChests() {
    }

    public static Container container(MinecraftServer server, BrMaps.ChestPos c) {
        if (c == null || c.dim == null) {
            return null;
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(c.dim)));
        if (level == null) {
            return null;
        }
        // Sur le thread serveur, getBlockEntity charge le chunk si besoin.
        BlockEntity be = level.getBlockEntity(new BlockPos(c.x, c.y, c.z));
        return be instanceof Container ct ? ct : null;
    }

    /** @return nombre de coffres remplis */
    public static int fill(MinecraftServer server, BrMaps.MapData data, RandomSource random) {
        if (data == null) {
            return 0;
        }
        BrLoot.Table t = BrLoot.get();
        int filled = 0;
        for (BrMaps.ChestPos c : data.chests) {
            Container ct = container(server, c);
            if (ct == null) {
                FallenLegion.LOGGER.warn("[FallenLegion] pas de coffre en {}", c);
                continue;
            }
            ct.clearContent();
            int size = ct.getContainerSize();
            List<Integer> slots = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                slots.add(i);
            }
            Collections.shuffle(slots, new java.util.Random(random.nextLong()));
            int n = t.minItemsPerChest + (t.maxItemsPerChest > t.minItemsPerChest
                    ? random.nextInt(t.maxItemsPerChest - t.minItemsPerChest + 1) : 0);
            n = Math.min(n, size);
            for (int k = 0; k < n; k++) {
                ItemStack stack = ItemStack.EMPTY;
                for (int attempt = 0; attempt < 3 && stack.isEmpty(); attempt++) {
                    stack = BrLoot.roll(random);
                }
                if (!stack.isEmpty()) {
                    ct.setItem(slots.get(k), stack);
                }
            }
            ct.setChanged();
            filled++;
        }
        return filled;
    }

    /** Remplit un coffre avec la table de loot du BR (caisses de la Survie). */
    public static void fillOne(Container ct, RandomSource random) {
        BrLoot.Table t = BrLoot.get();
        ct.clearContent();
        int size = ct.getContainerSize();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            slots.add(i);
        }
        Collections.shuffle(slots, new java.util.Random(random.nextLong()));
        int n = t.minItemsPerChest + (t.maxItemsPerChest > t.minItemsPerChest
                ? random.nextInt(t.maxItemsPerChest - t.minItemsPerChest + 1) : 0);
        n = Math.min(n, size);
        for (int k = 0; k < n; k++) {
            ItemStack stack = ItemStack.EMPTY;
            for (int attempt = 0; attempt < 3 && stack.isEmpty(); attempt++) {
                stack = BrLoot.roll(random);
            }
            if (!stack.isEmpty()) {
                ct.setItem(slots.get(k), stack);
            }
        }
        ct.setChanged();
    }

    public static int clear(MinecraftServer server, BrMaps.MapData data) {
        if (data == null) {
            return 0;
        }
        int n = 0;
        for (BrMaps.ChestPos c : data.chests) {
            Container ct = container(server, c);
            if (ct != null) {
                ct.clearContent();
                ct.setChanged();
                n++;
            }
        }
        return n;
    }
}
