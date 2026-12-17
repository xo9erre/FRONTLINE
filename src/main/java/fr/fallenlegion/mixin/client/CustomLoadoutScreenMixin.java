package fr.fallenlegion.mixin.client;

import com.codmatchmaking.client.gui.CustomLoadoutScreen;
import com.codmatchmaking.loadout.CustomLoadout;
import fr.fallenlegion.client.TrimSlots;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Menu des loadouts perso : 4 cases TRIM (casque, plastron, jambieres, bottes) sous les cases objets,
 * dans la colonne des armures. codmatchmaking est en noms SRG (m_88315_ = render, m_6375_ = mouseClicked).
 * require = 0 : si cmm change, le menu reste utilisable sans les cases.
 */
@Mixin(value = CustomLoadoutScreen.class, remap = false)
public abstract class CustomLoadoutScreenMixin {
    @Shadow
    private CustomLoadout editingLoadout;
    @Shadow
    private int selectedTab;
    @Shadow
    private int grenadeSlotX;
    @Shadow
    private int[] itemSlotY;

    private String[] fallenlegion$armor() {
        CustomLoadout l = editingLoadout;
        return l == null ? new String[4]
                : new String[]{l.getHeadArmorId(), l.getChestArmorId(), l.getLegsArmorId(), l.getFeetArmorId()};
    }

    @Inject(method = "m_88315_", at = @At("TAIL"), require = 0)
    private void fallenlegion$renderTrims(GuiGraphics g, int mouseX, int mouseY, float partial, CallbackInfo ci) {
        TrimSlots.render(g, grenadeSlotX, itemSlotY[0] + 28, selectedTab, fallenlegion$armor(), mouseX, mouseY);
    }

    @Inject(method = "m_6375_", at = @At("HEAD"), cancellable = true, require = 0)
    private void fallenlegion$clickTrims(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button == 0 && TrimSlots.click((CustomLoadoutScreen) (Object) this, grenadeSlotX, itemSlotY[0] + 28, selectedTab,
                fallenlegion$armor(), mouseX, mouseY)) {
            cir.setReturnValue(true);
        }
    }
}
