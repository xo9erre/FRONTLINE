package fr.fallenlegion.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Invisibilite (serie "Invisibilite tactique", potion) : en vanilla l'armure et l'objet en main
 * restent affiches et trahissent le joueur. On ne les dessine plus quand l'entite est invisible
 * pour ce client (les coequipiers qui voient les invisibles alliés les voient toujours).
 */
@Mixin({HumanoidArmorLayer.class, ItemInHandLayer.class})
public abstract class InvisibleLayersMixin {
    @Inject(method = "m_6494_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void fallenlegion$hideWhenInvisible(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity,
                                                float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                                                float netHeadYaw, float headPitch, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && entity.isInvisibleTo(mc.player)) {
            ci.cancel();
        }
    }
}
