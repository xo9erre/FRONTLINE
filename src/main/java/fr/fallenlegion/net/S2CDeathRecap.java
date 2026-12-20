package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Recapitulatif de mort : qui, avec quoi, a quelle distance, combien de vie il lui restait. */
public class S2CDeathRecap {
    public final String killer;
    public final String weapon;
    public final int distance;
    public final float health;
    public final float maxHealth;
    /** Cause quand il n'y a pas de tueur (chute, zone...). */
    public final String cause;

    public S2CDeathRecap(String killer, String weapon, int distance, float health, float maxHealth, String cause) {
        this.killer = killer == null ? "" : killer;
        this.weapon = weapon == null ? "" : weapon;
        this.distance = distance;
        this.health = health;
        this.maxHealth = maxHealth;
        this.cause = cause == null ? "" : cause;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(killer, 64);
        b.writeUtf(weapon, 512);
        b.writeVarInt(distance);
        b.writeFloat(health);
        b.writeFloat(maxHealth);
        b.writeUtf(cause, 96);
    }

    public static S2CDeathRecap decode(FriendlyByteBuf b) {
        return new S2CDeathRecap(b.readUtf(64), b.readUtf(512), b.readVarInt(), b.readFloat(), b.readFloat(), b.readUtf(96));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.DeathRecapHud.show(this));
        ctx.get().setPacketHandled(true);
    }
}
