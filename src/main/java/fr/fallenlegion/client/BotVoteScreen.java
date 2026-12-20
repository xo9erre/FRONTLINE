package fr.fallenlegion.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu du vote des bots, ouvert au debut du vote pour rendre la souris au joueur. Le panneau et ses cases sont
 * dessines par BotVoteHud (par-dessus tout ecran) ; ici on bloque juste Echap tant que le joueur n'a pas vote.
 */
@OnlyIn(Dist.CLIENT)
public class BotVoteScreen extends Screen {
    public BotVoteScreen() {
        super(Component.literal("Vote des bots"));
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return BotVoteHud.voted();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (!BotVoteHud.isOpen()) {
            Minecraft.getInstance().setScreen(null);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        // Pas de fond : la partie reste visible derriere.
        String hint = BotVoteHud.voted() ? "Échap pour fermer" : "Vote pour reprendre la main";
        Txt.center(g, font, hint, width / 2, 82, width - 20, BotVoteHud.voted() ? 0xFFCCCCCC : 0xFFFFD24A);
        super.render(g, mx, my, partial);
    }
}
