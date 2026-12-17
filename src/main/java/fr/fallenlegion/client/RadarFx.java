package fr.fallenlegion.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.joml.Matrix4f;

/**
 * Radar de serie en impulsions : a chaque bip, une onde verte part du joueur et s'etend ; chaque
 * ennemi s'allume (contour rouge) quand l'onde l'atteint. Tout est cote client : le serveur
 * n'envoie que la liste des ennemis et leur distance.
 */
public final class RadarFx {
    private RadarFx() {
    }

    /** Duree de l'onde (ms). */
    private static final float SWEEP_MS = 1200F;
    /** Rayon visuel max de l'onde (le radar d'equipe porte plus loin : les lointains s'allument en fin d'onde). */
    private static final float MAX_VISUAL = 64F;
    private static final float SWEEP_TICKS = SWEEP_MS / 50F;
    private static final SoundEvent PING = SoundEvent.createVariableRangeEvent(new ResourceLocation("fallenlegion", "radar_ping"));

    private record Wave(Vec3 origin, float radius, long start) {
    }

    private static final List<Wave> WAVES = new ArrayList<>();
    private static long flashStart;

    public static void pulse(int[] ids, float[] dists, float range, int hold) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        float visual = Math.min(range, MAX_VISUAL);
        long now = System.currentTimeMillis();
        WAVES.add(new Wave(mc.player.position(), visual, now));
        flashStart = now;
        for (int i = 0; i < ids.length; i++) {
            float f = Math.min(1F, dists[i] / visual);
            // Onde en ease-out r = R(1-(1-t)^2) : t = 1 - sqrt(1 - d/R).
            float t = 1F - (float) Math.sqrt(1F - f);
            GlowState.reveal(ids[i], Math.round(t * SWEEP_TICKS), hold);
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(PING, 1F, 0.9F));
    }

    private static float ease(float t) {
        float u = 1F - t;
        return 1F - u * u;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || WAVES.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Vec3 cam = e.getCamera().getPosition();
        PoseStack pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        Iterator<Wave> it = WAVES.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            float t = (now - w.start()) / SWEEP_MS;
            if (t >= 1F) {
                it.remove();
                continue;
            }
            float r = Math.max(0.5F, w.radius() * ease(t));
            float a = 0.55F * (1F - t) * Math.min(1F, t * 8F);
            wall(b, m, w.origin(), r, a);
            // Echo plus faible derriere le front d'onde.
            wall(b, m, w.origin(), r * 0.82F, a * 0.35F);
        }
        Tesselator.getInstance().end();

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    /** Mur cylindrique : transparent en bas et en haut, plus lumineux a hauteur de torse. */
    private static void wall(BufferBuilder b, Matrix4f m, Vec3 o, float r, float a) {
        if (a <= 0.01F) {
            return;
        }
        int seg = Math.max(48, Math.min(160, (int) (r * 3)));
        float y0 = (float) o.y - 1.2F;
        float y1 = (float) o.y + 0.9F;
        float y2 = (float) o.y + 3.2F;
        float cr = 0.30F, cg = 1F, cb = 0.48F;
        for (int i = 0; i < seg; i++) {
            double a0 = Math.PI * 2 * i / seg;
            double a1 = Math.PI * 2 * (i + 1) / seg;
            float x0 = (float) (o.x + Math.cos(a0) * r);
            float z0 = (float) (o.z + Math.sin(a0) * r);
            float x1 = (float) (o.x + Math.cos(a1) * r);
            float z1 = (float) (o.z + Math.sin(a1) * r);
            b.vertex(m, x0, y0, z0).color(cr, cg, cb, 0F).endVertex();
            b.vertex(m, x1, y0, z1).color(cr, cg, cb, 0F).endVertex();
            b.vertex(m, x1, y1, z1).color(cr, cg, cb, a).endVertex();
            b.vertex(m, x0, y1, z0).color(cr, cg, cb, a).endVertex();

            b.vertex(m, x0, y1, z0).color(cr, cg, cb, a).endVertex();
            b.vertex(m, x1, y1, z1).color(cr, cg, cb, a).endVertex();
            b.vertex(m, x1, y2, z1).color(cr, cg, cb, 0F).endVertex();
            b.vertex(m, x0, y2, z0).color(cr, cg, cb, 0F).endVertex();
        }
    }

    /** Bref liseré vert sur les bords de l'ecran au moment du bip. */
    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post e) {
        long dt = System.currentTimeMillis() - flashStart;
        if (flashStart == 0 || dt > 600) {
            return;
        }
        float a = 0.35F * (1F - dt / 600F);
        int alpha = (int) (a * 255) << 24;
        int c = alpha | 0x4CFF7A;
        int w = e.getWindow().getGuiScaledWidth();
        int h = e.getWindow().getGuiScaledHeight();
        int s = 18;
        var g = e.getGuiGraphics();
        g.fillGradient(0, 0, w, s, c, c & 0x00FFFFFF);
        g.fillGradient(0, h - s, w, h, c & 0x00FFFFFF, c);
        // Bords lateraux : bandes en degrade horizontal approchees par colonnes.
        for (int i = 0; i < s; i++) {
            int ca = (int) (a * 255 * (1F - i / (float) s)) << 24 | 0x4CFF7A;
            g.fill(i, 0, i + 1, h, ca);
            g.fill(w - 1 - i, 0, w - i, h, ca);
        }
    }
}
