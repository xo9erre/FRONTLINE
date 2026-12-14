package fr.frontlinemain.mixin.client;

import com.codmatchmaking.client.TaczItemCache;
import fr.frontlinemain.RankView;
import fr.frontlinemain.Rewards;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Infobulle : "Unlock Level: 10011" -> "Rang ranked requis : Or III". */
@Mixin(value = TaczItemCache.class, remap = false)
public abstract class TaczItemCacheMixin {

    @Inject(method = {"getWeaponTooltip", "getAttachmentTooltip"}, require = 0, at = @At("RETURN"))
    private static void frontline$tooltip(String displayName, String id, int unlockLevel, String category, boolean unlocked,
                                          CallbackInfoReturnable<List<Component>> cir) {
        if (!Rewards.isReward(unlockLevel)) {
            return;
        }
        List<Component> lines = cir.getReturnValue();
        if (lines == null || lines.size() < 4) {
            return;
        }
        boolean ok = RankView.meets(unlockLevel);
        ChatFormatting color = ok ? ChatFormatting.GREEN : ChatFormatting.RED;
        try {
            lines.set(2, Component.literal("Recompense ranked : " + RankView.label(unlockLevel)).withStyle(color));
            lines.set(3, Component.literal(ok ? "EQUIPABLE (rang tenu)" : "VERROUILLE (rang ranked insuffisant)").withStyle(color));
        } catch (UnsupportedOperationException ignored) {
        }
    }
}
