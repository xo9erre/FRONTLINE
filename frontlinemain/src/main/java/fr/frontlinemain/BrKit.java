package fr.frontlinemain;

import com.codmatchmaking.loadout.LoadoutManager;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Equipement de depart et inventaire limite.
 *
 * Inventaire joueur : index 0-8 = barre rapide, 9-35 = inventaire principal.
 * Avec la config par defaut : 0-4 libres, 5 = caisse de munitions infinie, 6-35 = verrouilles
 * (remplis par des barrieres marquees qu'on ne peut ni jeter ni garder ailleurs).
 */
public final class BrKit {
    /** Tag NBT pose sur nos objets : 1 = case verrouillee, 2 = caisse de munitions. */
    public static final String TAG = "FrontlineBR";
    private static final int LOCK = 1;
    private static final int AMMO = 2;

    private enum Role { FREE, AMMO, LOCKED }

    private BrKit() {
    }

    public static boolean isTagged(ItemStack s) {
        return !s.isEmpty() && s.hasTag() && s.getTag().contains(TAG);
    }

    public static boolean isLock(ItemStack s) {
        return isTagged(s) && s.getTag().getInt(TAG) == LOCK;
    }

    public static boolean isAmmo(ItemStack s) {
        return isTagged(s) && s.getTag().getInt(TAG) == AMMO;
    }

    private static Role role(int index) {
        BrConfig c = BrConfig.get();
        if (index == c.ammoBoxSlot) {
            return Role.AMMO;
        }
        if (index > 8) {
            return Role.LOCKED;
        }
        // Les N premieres cases de la barre rapide (hors caisse) sont libres.
        int rank = index < c.ammoBoxSlot ? index : index - 1;
        return rank < c.freeSlots ? Role.FREE : Role.LOCKED;
    }

    private static ItemStack lockStack(int index) {
        ItemStack s = new ItemStack(Items.BARRIER);
        CompoundTag tag = s.getOrCreateTag();
        tag.putInt(TAG, LOCK);
        // Index different par case : les barrieres ne s'empilent pas entre elles.
        tag.putInt("FrontlineSlot", index);
        tag.putInt("HideFlags", 127);
        s.setHoverName(Component.literal("Emplacement verrouille").withStyle(ChatFormatting.DARK_GRAY));
        return s;
    }

    private static ItemStack ammoBox() {
        ItemStack s = TaczLoadoutBuilder.buildCreativeAmmoBox();
        if (s.isEmpty()) {
            return s;
        }
        s.getOrCreateTag().putInt(TAG, AMMO);
        s.setHoverName(Component.literal("Munitions infinies").withStyle(ChatFormatting.GOLD));
        return s;
    }

    private static int firstFreeIndex() {
        for (int i = 0; i < 9; i++) {
            if (role(i) == Role.FREE) {
                return i;
            }
        }
        return 0;
    }

    /** Vide l'inventaire et donne : arme de depart, caisse de munitions, cases verrouillees. */
    public static void giveKit(ServerPlayer player) {
        LoadoutManager.clearInventory(player);
        BrConfig c = BrConfig.get();
        ItemStack gun = TaczLoadoutBuilder.buildGunStack(c.startWeapon, null);
        if (gun.isEmpty()) {
            FrontlineMain.LOGGER.warn("[frontlinemain] arme de depart {} introuvable, secours {}", c.startWeapon, c.fallbackWeapon);
            gun = TaczLoadoutBuilder.buildGunStack(c.fallbackWeapon, null);
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            switch (role(i)) {
                case AMMO -> inv.items.set(i, ammoBox());
                case LOCKED -> inv.items.set(i, lockStack(i));
                default -> inv.items.set(i, ItemStack.EMPTY);
            }
        }
        int first = firstFreeIndex();
        inv.items.set(first, gun);
        inv.selected = first;
        player.connection.send(new ClientboundSetCarriedItemPacket(first));
        inv.setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    /**
     * A appeler a chaque tick pour un joueur vivant en BR : remet les cases verrouillees et la caisse,
     * deplace (ou lache au sol) ce qui a ete pose dans une case interdite, retire les doublons.
     */
    public static void enforce(ServerPlayer player) {
        Inventory inv = player.getInventory();
        BrConfig c = BrConfig.get();
        boolean changed = false;
        List<ItemStack> displaced = new ArrayList<>();

        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.items.get(i);
            switch (role(i)) {
                case FREE -> {
                    if (isTagged(s)) {
                        inv.items.set(i, ItemStack.EMPTY);
                        changed = true;
                    }
                }
                case AMMO -> {
                    if (!isAmmo(s)) {
                        if (!s.isEmpty() && !isTagged(s)) {
                            displaced.add(s);
                        }
                        inv.items.set(i, ammoBox());
                        changed = true;
                    } else if (s.getCount() != 1) {
                        s.setCount(1);
                        changed = true;
                    }
                }
                case LOCKED -> {
                    if (!isLock(s)) {
                        if (!s.isEmpty() && !isTagged(s)) {
                            displaced.add(s);
                        }
                        inv.items.set(i, lockStack(i));
                        changed = true;
                    } else if (s.getCount() != 1) {
                        s.setCount(1);
                        changed = true;
                    }
                }
            }
        }

        for (int i = 0; i < inv.armor.size(); i++) {
            if (isTagged(inv.armor.get(i))) {
                inv.armor.set(i, ItemStack.EMPTY);
                changed = true;
            }
        }

        ItemStack off = inv.offhand.get(0);
        if (isTagged(off)) {
            inv.offhand.set(0, ItemStack.EMPTY);
            changed = true;
        } else if (c.lockOffhand && !off.isEmpty()) {
            displaced.add(off);
            inv.offhand.set(0, ItemStack.EMPTY);
            changed = true;
        }

        if (isTagged(player.containerMenu.getCarried())) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
            changed = true;
        }

        for (ItemStack d : displaced) {
            boolean placed = false;
            for (int i = 0; i < 9 && !placed; i++) {
                if (role(i) == Role.FREE && inv.items.get(i).isEmpty()) {
                    inv.items.set(i, d);
                    placed = true;
                }
            }
            if (!placed) {
                player.drop(d, false);
                player.displayClientMessage(Component.literal("Inventaire plein (5 places) : objet lache au sol")
                        .withStyle(ChatFormatting.RED), true);
            }
        }

        if (changed) {
            inv.setChanged();
        }
    }

    /** Retire de l'inventaire tous les objets marques (cases verrouillees, caisse de munitions). */
    public static void strip(ServerPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isTagged(inv.getItem(i))) {
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
        if (isTagged(player.containerMenu.getCarried())) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        inv.setChanged();
    }
}
