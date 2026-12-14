package fr.frontlinemain.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.Property;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Skins des joueurs du classement, meme hors ligne. Le serveur envoie la propriete "textures"
 * relevee a leur derniere connexion ; a defaut, le SkinManager de Minecraft la demande a Mojang.
 * En attendant (ou en cas d'echec) : skin par defaut Steve/Alex.
 */
@OnlyIn(Dist.CLIENT)
public final class SkinCache {
    private static final Map<UUID, ResourceLocation> SKINS = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> SLIM = new ConcurrentHashMap<>();
    private static final Set<UUID> REQUESTED = ConcurrentHashMap.newKeySet();

    private SkinCache() {
    }

    public static void request(UUID uuid, String name, String value, String signature) {
        if (!REQUESTED.add(uuid)) {
            return;
        }
        GameProfile profile = new GameProfile(uuid, name);
        if (value != null && !value.isEmpty()) {
            profile.getProperties().put("textures",
                    new Property("textures", value, signature == null || signature.isEmpty() ? null : signature));
        }
        Minecraft.getInstance().getSkinManager().registerSkins(profile, (type, location, texture) -> {
            if (type == MinecraftProfileTexture.Type.SKIN) {
                SKINS.put(uuid, location);
                SLIM.put(uuid, "slim".equals(texture.getMetadata("model")));
            }
        }, false);
    }

    public static ResourceLocation skin(UUID uuid) {
        ResourceLocation loc = SKINS.get(uuid);
        return loc != null ? loc : DefaultPlayerSkin.getDefaultSkin(uuid);
    }

    public static boolean slim(UUID uuid) {
        Boolean b = SLIM.get(uuid);
        return b != null ? b : "slim".equals(DefaultPlayerSkin.getSkinModelName(uuid));
    }
}
