package fr.fallenlegion.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import fr.fallenlegion.Trims;
import fr.fallenlegion.net.C2STrims;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CTrims;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Choix du trim d'une piece d'armure d'un loadout : motif + materiau, avec apercu sur le joueur.
 * Ouvert depuis les cases TRIM du menu des loadouts ; chaque clic est enregistre tout de suite.
 */
@OnlyIn(Dist.CLIENT)
public class TrimScreen extends Screen {
    private static final String[] PIECE_NAMES = {"CASQUE", "PLASTRON", "JAMBIÈRES", "BOTTES"};
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int ACCENT = 0xFFFFAA00;
    private static final int CELL = 22;
    private static final int GAP = 3;
    private static final int LEFT_W = 118;
    private static final int PREVIEW_W = 120;

    private final Screen parent;
    private final int slot;
    private final String[] armorIds;
    private int piece;
    /** Materiau choisi avant le motif (pas encore envoye). */
    private String draftMaterial;
    private PodiumPlayer dummy;

    private int gridX;
    private int gridW;
    private int patY;
    private int matY;
    private final List<int[]> pieceRects = new ArrayList<>();
    private int[] allBtn;
    private int[] clearBtn;
    private int[] backBtn;

    public TrimScreen(Screen parent, int slot, int piece, String[] armorIds) {
        super(Component.literal("Trims d'armure"));
        this.parent = parent;
        this.slot = slot;
        this.piece = piece;
        this.armorIds = armorIds;
    }

    @Override
    protected void init() {
        ClientTrims.request();
        gridX = LEFT_W + 20;
        gridW = Math.max(CELL, width - gridX - PREVIEW_W - 20);
        patY = 46;
        pieceRects.clear();
        for (int i = 0; i < 4; i++) {
            pieceRects.add(new int[]{10, 40 + i * 32, LEFT_W, 28});
        }
        allBtn = new int[]{10, 40 + 4 * 32 + 6, LEFT_W, 18};
        clearBtn = new int[]{10, allBtn[1] + 22, LEFT_W, 18};
        backBtn = new int[]{width / 2 - 50, height - 26, 100, 20};
    }

    private int cols() {
        return Math.max(1, (gridW + GAP) / (CELL + GAP));
    }

    private int[] cell(int top, int i) {
        int c = cols();
        return new int[]{gridX + (i % c) * (CELL + GAP), top + (i / c) * (CELL + GAP), CELL, CELL};
    }

    private int rowsHeight(int n) {
        return ((n + cols() - 1) / cols()) * (CELL + GAP);
    }

    private static boolean in(int[] r, double mx, double my) {
        return r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private ItemStack armorStack(int i) {
        return ClientTrims.armor(i < armorIds.length ? armorIds[i] : null);
    }

    private Trims.Choice current() {
        return ClientTrims.choice(slot, Trims.PIECES[piece]);
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.drawCenteredString(font, "SKINS D'ARMURE · CLASSE " + (slot + 1), width / 2, 7, ACCENT);
        List<Component> tip = null;

        // pieces
        for (int i = 0; i < 4; i++) {
            int[] r = pieceRects.get(i);
            boolean sel = i == piece;
            boolean hov = in(r, mx, my);
            g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], sel ? 0xE0302814 : hov ? 0xE0262626 : 0xE0181818);
            border(g, r, sel ? ACCENT : 0xFF3A3A3A);
            ItemStack a = armorStack(i);
            if (!a.isEmpty()) {
                g.renderItem(ClientTrims.withTrim(a, ClientTrims.choice(slot, Trims.PIECES[i])), r[0] + 5, r[1] + 6);
            }
            Txt.draw(g, font, PIECE_NAMES[i], r[0] + 26, r[1] + 4, r[2] - 30, sel ? ACCENT : 0xFF999999, false);
            Trims.Choice c = ClientTrims.choice(slot, Trims.PIECES[i]);
            String line;
            int col = 0xFFDDDDDD;
            if (a.isEmpty()) {
                line = "aucune armure";
                col = 0xFF666666;
            } else if (!ClientTrims.trimmable(a)) {
                line = "pas de trim";
                col = 0xFF666666;
            } else if (c == null) {
                line = "aucun trim";
                col = 0xFF888888;
            } else {
                line = ClientTrims.patternName(c.pattern) + " · " + ClientTrims.materialName(c.material).getString();
                col = ClientTrims.materialColor(c.material);
            }
            Txt.draw(g, font, line, r[0] + 26, r[1] + 16, r[2] - 30, col, false);
        }
        button(g, allBtn, "Sur les 4 pièces", mx, my, current() != null);
        button(g, clearBtn, "Retirer le trim", mx, my, current() != null);

        ItemStack a = armorStack(piece);
        boolean trimmable = ClientTrims.trimmable(a);
        if (!ClientTrims.loaded()) {
            Txt.draw(g, font, "Chargement...", gridX, patY, gridW, 0xFF888888, false);
        } else if (!trimmable) {
            Txt.draw(g, font, a.isEmpty() ? "Aucune armure sur cette pièce dans ce loadout." : "Cette tenue n'accepte pas de trim.", gridX, patY, gridW, 0xFFAAAAAA, false);
            Txt.draw(g, font, "Les trims s'affichent sur les armures vanilla :", gridX, patY + 14, gridW, 0xFF777777, false);
            Txt.draw(g, font, "cuir, maille, fer, or, diamant, netherite.", gridX, patY + 26, gridW, 0xFF777777, false);
        } else {
            Trims.Choice cur = current();
            String curPattern = cur == null ? null : cur.pattern;
            String curMaterial = cur != null ? cur.material : draftMaterial;
            // motifs
            g.drawString(font, "MOTIF", gridX, patY - 11, 0xFF999999, false);
            List<S2CTrims.Row> pats = ClientTrims.rows(true);
            for (int i = 0; i <= pats.size(); i++) {
                int[] r = cell(patY, i);
                boolean hov = in(r, mx, my);
                if (i == 0) {
                    boolean sel = curPattern == null;
                    tile(g, r, sel, hov, true);
                    g.drawCenteredString(font, "∅", r[0] + CELL / 2, r[1] + 7, 0xFFBBBBBB);
                    if (hov) {
                        tip = List.of(Component.literal("Aucun trim"));
                    }
                    continue;
                }
                S2CTrims.Row row = pats.get(i - 1);
                boolean sel = row.id().equalsIgnoreCase(curPattern);
                tile(g, r, sel, hov, row.unlocked());
                g.renderItem(ClientTrims.patternIcon(row.id()), r[0] + 3, r[1] + 3);
                if (!row.unlocked()) {
                    g.fill(r[0] + 1, r[1] + 1, r[0] + CELL - 1, r[1] + CELL - 1, 0xA0000000);
                }
                if (hov) {
                    tip = row.unlocked() ? List.of(Component.literal("Motif " + row.label()))
                            : List.of(Component.literal("Motif " + row.label() + " (verrouillé)"),
                            Component.literal("À débloquer : " + row.source()).withStyle(s -> s.withColor(0xAAAAAA)));
                }
            }
            matY = patY + rowsHeight(pats.size() + 1) + 18;
            g.drawString(font, "MATÉRIAU", gridX, matY - 11, 0xFF999999, false);
            List<S2CTrims.Row> mats = ClientTrims.rows(false);
            for (int i = 0; i < mats.size(); i++) {
                int[] r = cell(matY, i);
                boolean hov = in(r, mx, my);
                S2CTrims.Row row = mats.get(i);
                boolean sel = row.id().equalsIgnoreCase(curMaterial);
                tile(g, r, sel, hov, row.unlocked());
                g.renderItem(ClientTrims.materialIcon(row.id()), r[0] + 3, r[1] + 3);
                if (!row.unlocked()) {
                    g.fill(r[0] + 1, r[1] + 1, r[0] + CELL - 1, r[1] + CELL - 1, 0xA0000000);
                }
                if (hov) {
                    Component name = ClientTrims.materialName(row.id());
                    tip = row.unlocked() ? List.of(name)
                            : List.of(name.copy().append(Component.literal(" (verrouillé)").withStyle(s -> s.withColor(0xAAAAAA))),
                            Component.literal("À débloquer : " + row.source()).withStyle(s -> s.withColor(0xAAAAAA)));
                }
            }
            if (cur == null && draftMaterial != null) {
                Txt.draw(g, font, "Choisis un motif pour appliquer ce matériau.", gridX, matY + rowsHeight(mats.size()) + 4, gridW, 0xFF888888, false);
            }
        }

        renderPreview(g, mx, my);
        button(g, backBtn, "RETOUR", mx, my, true);
        super.render(g, mx, my, partial);
        if (tip != null) {
            g.renderComponentTooltip(font, tip, mx, my);
        }
    }

    private void renderPreview(GuiGraphics g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (dummy == null || dummy.level() != mc.level) {
            GameProfile own = mc.player.getGameProfile();
            String value = "";
            String sig = "";
            for (Property p : own.getProperties().get("textures")) {
                value = p.getValue();
                sig = p.getSignature() == null ? "" : p.getSignature();
            }
            SkinCache.request(own.getId(), own.getName(), value, sig);
            dummy = new PodiumPlayer(mc.level, new GameProfile(own.getId(), own.getName()));
        }
        for (int i = 0; i < 4; i++) {
            dummy.setItemSlot(SLOTS[i], ClientTrims.withTrim(armorStack(i), ClientTrims.choice(slot, Trims.PIECES[i])));
        }
        int x0 = width - PREVIEW_W - 10;
        int cx = x0 + PREVIEW_W / 2;
        int feet = Math.min(height - 40, 40 + 175);
        g.fill(x0, 30, x0 + PREVIEW_W, feet + 8, 0x60000000);
        int scale = Math.max(30, Math.min(70, (feet - 40) / 2 - 10));
        InventoryScreen.renderEntityInInventoryFollowsMouse(g, cx, feet, scale, cx - mx, feet - scale * 1.6F - my, dummy);
    }

    private void tile(GuiGraphics g, int[] r, boolean sel, boolean hov, boolean unlocked) {
        g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], hov && unlocked ? 0xE0303030 : 0xE0181818);
        border(g, r, sel ? ACCENT : hov && unlocked ? 0xFF8A8A8A : 0xFF3A3A3A);
    }

    private void button(GuiGraphics g, int[] r, String label, int mx, int my, boolean active) {
        boolean hov = active && in(r, mx, my);
        g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], hov ? 0xE0303030 : 0xE0181818);
        border(g, r, active ? (hov ? ACCENT : 0x80FFAA00) : 0xFF333333);
        Txt.center(g, font, label, r[0] + r[2] / 2, r[1] + (r[3] - 8) / 2, r[2] - 6, active ? (hov ? 0xFFFFFFFF : ACCENT) : 0xFF555555);
    }

    private static void border(GuiGraphics g, int[] r, int c) {
        g.fill(r[0], r[1], r[0] + r[2], r[1] + 1, c);
        g.fill(r[0], r[1] + r[3] - 1, r[0] + r[2], r[1] + r[3], c);
        g.fill(r[0], r[1], r[0] + 1, r[1] + r[3], c);
        g.fill(r[0] + r[2] - 1, r[1], r[0] + r[2], r[1] + r[3], c);
    }

    // ------------------------------------------------------------------ clics

    private void send(String pieceKey, String pattern, String material) {
        FlNetwork.sendToServer(new C2STrims(slot, pieceKey, pattern, material));
    }

    private String firstMaterial() {
        for (S2CTrims.Row r : ClientTrims.rows(false)) {
            if (r.unlocked()) {
                return r.id();
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        if (in(backBtn, mx, my)) {
            onClose();
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (in(pieceRects.get(i), mx, my)) {
                piece = i;
                draftMaterial = null;
                return true;
            }
        }
        Trims.Choice cur = current();
        if (in(allBtn, mx, my) && cur != null) {
            send("*", cur.pattern, cur.material);
            return true;
        }
        if (in(clearBtn, mx, my) && cur != null) {
            send(Trims.PIECES[piece], "", "");
            return true;
        }
        if (!ClientTrims.loaded() || !ClientTrims.trimmable(armorStack(piece))) {
            return super.mouseClicked(mx, my, button);
        }
        List<S2CTrims.Row> pats = ClientTrims.rows(true);
        for (int i = 0; i <= pats.size(); i++) {
            if (!in(cell(patY, i), mx, my)) {
                continue;
            }
            if (i == 0) {
                send(Trims.PIECES[piece], "", "");
                return true;
            }
            S2CTrims.Row row = pats.get(i - 1);
            if (!row.unlocked()) {
                return true;
            }
            String mat = cur != null ? cur.material : draftMaterial != null ? draftMaterial : firstMaterial();
            if (mat != null) {
                send(Trims.PIECES[piece], row.id(), mat);
                draftMaterial = null;
            }
            return true;
        }
        List<S2CTrims.Row> mats = ClientTrims.rows(false);
        for (int i = 0; i < mats.size(); i++) {
            if (!in(cell(matY, i), mx, my)) {
                continue;
            }
            S2CTrims.Row row = mats.get(i);
            if (row.unlocked()) {
                if (cur != null) {
                    send(Trims.PIECES[piece], cur.pattern, row.id());
                } else {
                    draftMaterial = row.id();
                }
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
