package fr.fallenlegion.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.fallenlegion.BotEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Rendu d'un bot : modele de joueur avec un skin par defaut (selon son UUID), armure, arme en main. Pas de nom. */
@OnlyIn(Dist.CLIENT)
public class BotRenderer extends LivingEntityRenderer<BotEntity, PlayerModel<BotEntity>> {
    private final PlayerModel<BotEntity> wide;
    private final PlayerModel<BotEntity> slim;

    public BotRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        wide = model;
        slim = new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        addLayer(new HumanoidArmorLayer<>(this, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)), ctx.getModelManager()));
        addLayer(new ItemInHandLayer<>(this, ctx.getItemInHandRenderer()));
    }

    @Override
    public void render(BotEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        model = "slim".equals(DefaultPlayerSkin.getSkinModelName(e.getUUID())) ? slim : wide;
        model.rightArmPose = HumanoidModel.ArmPose.BOW_AND_ARROW;
        super.render(e, yaw, partial, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(BotEntity e) {
        return DefaultPlayerSkin.getDefaultSkin(e.getUUID());
    }

    @Override
    protected boolean shouldShowName(BotEntity e) {
        return false;
    }

    @Override
    protected void scale(BotEntity e, PoseStack pose, float partial) {
        pose.scale(0.9375F, 0.9375F, 0.9375F);
    }
}
