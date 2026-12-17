package fr.fallenlegion.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.fallenlegion.NpcEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Rendu d'un PNJ : modele de joueur (large ou fin selon le skin), armure, objet en main, nom. */
@OnlyIn(Dist.CLIENT)
public class NpcRenderer extends LivingEntityRenderer<NpcEntity, PlayerModel<NpcEntity>> {
    private final PlayerModel<NpcEntity> wide;
    private final PlayerModel<NpcEntity> slim;

    public NpcRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        wide = model;
        slim = new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        addLayer(new HumanoidArmorLayer<>(this, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)), ctx.getModelManager()));
        addLayer(new ItemInHandLayer<>(this, ctx.getItemInHandRenderer()));
        addLayer(new CustomHeadLayer<>(this, ctx.getModelSet(), ctx.getItemInHandRenderer()));
    }

    private void skin(NpcEntity e) {
        SkinCache.request(e.skinId(), e.skinName().isEmpty() ? "npc" : e.skinName(), e.skinValue(), e.skinSignature());
    }

    @Override
    public void render(NpcEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        skin(e);
        model = SkinCache.slim(e.skinId()) ? slim : wide;
        super.render(e, yaw, partial, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(NpcEntity e) {
        return SkinCache.skin(e.skinId());
    }

    @Override
    protected boolean shouldShowName(NpcEntity e) {
        return e.hasCustomName() && e.isCustomNameVisible();
    }

    @Override
    protected void scale(NpcEntity e, PoseStack pose, float partial) {
        pose.scale(0.9375F, 0.9375F, 0.9375F);
    }
}
