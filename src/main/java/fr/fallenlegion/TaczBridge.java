package fr.fallenlegion;

import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Tir TaCZ pour une entite qui n'est pas un joueur (bots). TaCZ donne a toute LivingEntity un
 * IGunOperator : on degaine l'arme tenue en main et on tire dans une direction (balles, sons et
 * degats TaCZ normaux). TaCZ n'est pas une dependance de compilation : tout passe par reflexion.
 * Les entites non joueurs ne consomment pas de munitions (regle TaCZ).
 */
public final class TaczBridge {
    private TaczBridge() {
    }

    private static Method from;
    private static Method init;
    private static Method draw;
    private static Method shoot;
    private static boolean ready;
    private static boolean tried;

    private static synchronized boolean ready() {
        if (!tried) {
            tried = true;
            try {
                Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
                from = op.getMethod("fromLivingEntity", LivingEntity.class);
                init = op.getMethod("initialData");
                draw = op.getMethod("draw", Supplier.class);
                shoot = op.getMethod("shoot", Supplier.class, Supplier.class);
                ready = true;
            } catch (Throwable t) {
                FallenLegion.LOGGER.warn("[FallenLegion] TaCZ introuvable : les bots ne pourront pas tirer ({})", t.toString());
            }
        }
        return ready;
    }

    /** Degaine l'arme en main principale. */
    public static void draw(LivingEntity e) {
        if (!ready()) {
            return;
        }
        try {
            Object op = from.invoke(null, e);
            init.invoke(op);
            Supplier<ItemStack> held = e::getMainHandItem;
            draw.invoke(op, held);
        } catch (Throwable t) {
            FallenLegion.LOGGER.debug("[FallenLegion] draw bot: {}", t.toString());
        }
    }

    /** Tire ; renvoie le nom du resultat TaCZ (SUCCESS, COOL_DOWN, NOT_DRAW...) ou "ERROR". */
    public static String shoot(LivingEntity e, float pitch, float yaw) {
        if (!ready()) {
            return "ERROR";
        }
        try {
            Object op = from.invoke(null, e);
            Supplier<Float> p = () -> pitch;
            Supplier<Float> y = () -> yaw;
            Object r = shoot.invoke(op, p, y);
            return String.valueOf(r);
        } catch (Throwable t) {
            return "ERROR";
        }
    }
}
