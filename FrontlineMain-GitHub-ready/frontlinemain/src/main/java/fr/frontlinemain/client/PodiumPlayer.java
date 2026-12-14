package fr.frontlinemain.client;

import com.mojang.authlib.GameProfile;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Joueur factice (jamais ajoute au monde) servant a dessiner le top 3 en pied avec son skin
 * et une arme en main. Place tres loin de la camera pour que Minecraft ne dessine pas son pseudo.
 */
@OnlyIn(Dist.CLIENT)
public class PodiumPlayer extends RemotePlayer {
    private static final Map<UUID, PodiumPlayer> CACHE = new HashMap<>();
    private static ClientLevel cacheLevel;

    public PodiumPlayer(ClientLevel level, GameProfile profile) {
        super(level, profile);
        setPos(0, -4000, 0);
    }

    /** Joueur factice pour ce classe, avec l'arme demandee en main (null si pas de monde charge). */
    public static PodiumPlayer get(UUID uuid, String name, ItemStack weapon) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        if (level != cacheLevel) {
            CACHE.clear();
            cacheLevel = level;
        }
        PodiumPlayer p = CACHE.computeIfAbsent(uuid, u -> new PodiumPlayer(level, new GameProfile(u, name)));
        ItemStack held = p.getMainHandItem();
        if (!ItemStack.isSameItemSameTags(held, weapon)) {
            p.setItemSlot(EquipmentSlot.MAINHAND, weapon.copy());
        }
        return p;
    }

    @Override
    public ResourceLocation getSkinTextureLocation() {
        return SkinCache.skin(getUUID());
    }

    @Override
    public String getModelName() {
        return SkinCache.slim(getUUID()) ? "slim" : "default";
    }

    @Override
    public boolean isModelPartShown(PlayerModelPart part) {
        return true;
    }
}
