package fr.fallenlegion.core;

import java.lang.reflect.Method;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import fr.fallenlegion.core.unlock.UnlockManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** /tdmlr check <id> : diagnostic d'un couteau/grenade LR Tactical dans COD Matchmaking (op niveau 2). */
public final class LrCheckCommand {

    private static final SuggestionProvider<CommandSourceStack> IDS = (ctx, builder) -> {
        for (String id : UnlockManager.allWeaponIds()) {
            builder.suggest(id);
        }
        return builder.buildFuture();
    };

    private LrCheckCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tdmlr")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("check")
                                .executes(LrCheckCommand::checkHand)
                                .then(Commands.argument("id", StringArgumentType.greedyString()).suggests(IDS)
                                        .executes(LrCheckCommand::check))));
    }

    private static void line(CommandContext<CommandSourceStack> ctx, String text, ChatFormatting color) {
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }

    /** /tdmlr check sans id : lit l'id dans l'objet tenu en main (tags LR, sinon nom d'objet). */
    private static int checkHand(CommandContext<CommandSourceStack> ctx) {
        try {
            Object player = ctx.getSource().getClass().getMethod("m_230896_").invoke(ctx.getSource());
            if (player == null) {
                line(ctx, "Cette commande sans id doit etre lancee par un joueur qui tient l'objet.", ChatFormatting.RED);
                return 0;
            }
            ItemStack held = (ItemStack) player.getClass().getMethod("m_21205_").invoke(player);
            if (held.isEmpty()) {
                line(ctx, "Tiens le couteau ou la grenade en main (main principale).", ChatFormatting.RED);
                return 0;
            }
            Object tag = held.getClass().getMethod("m_41783_").invoke(held);
            line(ctx, "Objet tenu : " + held + " | tag NBT : " + tag, ChatFormatting.GOLD);
            String id = null;
            if (tag != null) {
                Method has = tag.getClass().getMethod("m_128425_", String.class, int.class);
                Method get = tag.getClass().getMethod("m_128461_", String.class);
                for (String key : new String[]{"MeleeWeaponId", "ThrowableId", "ConsumableId"}) {
                    if ((Boolean) has.invoke(tag, key, 8)) {
                        id = String.valueOf(get.invoke(tag, key));
                        line(ctx, "Id lu dans le tag " + key + " : " + id, ChatFormatting.GREEN);
                        break;
                    }
                }
            }
            if (id == null) {
                line(ctx, "Aucun tag MeleeWeaponId/ThrowableId : cet objet n'est pas un couteau/une grenade LR \"configure\" "
                        + "(prends-le depuis l'onglet creatif LR Tactical).", ChatFormatting.RED);
                return 0;
            }
            return run(ctx, id);
        } catch (Throwable t) {
            line(ctx, "Diagnostic impossible : " + t, ChatFormatting.RED);
            return 0;
        }
    }

    private static int check(CommandContext<CommandSourceStack> ctx) {
        return run(ctx, StringArgumentType.getString(ctx, "id").trim());
    }

    private static int run(CommandContext<CommandSourceStack> ctx, String id) {
        line(ctx, "== Diagnostic : " + id, ChatFormatting.GOLD);

        Object def = UnlockManager.weaponDef(id);
        if (def == null) {
            line(ctx, "Registre COD Matchmaking : ABSENT (fais /tdm weapon scan ou /tdm weapon add)", ChatFormatting.RED);
        } else {
            try {
                Object cat = def.getClass().getMethod("getCategory").invoke(def);
                Object lvl = def.getClass().getMethod("getUnlockLevel").invoke(def);
                line(ctx, "Registre COD Matchmaking : categorie " + cat + ", niveau " + lvl, ChatFormatting.GREEN);
            } catch (Throwable t) {
                line(ctx, "Registre COD Matchmaking : present (details illisibles : " + t + ")", ChatFormatting.YELLOW);
            }
        }

        line(ctx, "LR Tactical : " + LrBridge.describe(id), ChatFormatting.WHITE);

        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", true, LrCheckCommand.class.getClassLoader());
            Method m = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            Object opt = m.invoke(null, new ResourceLocation(id));
            boolean present = opt instanceof java.util.Optional<?> o && o.isPresent();
            line(ctx, "TACZ (index d'armes) : " + (present ? "OUI, c'est aussi une arme TACZ" : "non"), ChatFormatting.WHITE);
        } catch (Throwable t) {
            line(ctx, "TACZ : verification impossible (" + t + ")", ChatFormatting.YELLOW);
        }

        ItemStack stack = LrBridge.buildStack(id);
        if (stack.isEmpty()) {
            line(ctx, "Objet fabrique par l'addon : AUCUN (cet id n'est ni un couteau ni une grenade LR connue)", ChatFormatting.RED);
        } else {
            line(ctx, "Objet fabrique par l'addon : OK -> " + stack, ChatFormatting.GREEN);
        }
        return 1;
    }
}
