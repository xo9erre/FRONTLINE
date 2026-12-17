package fr.fallenlegion;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

/**
 * PNJ du lobby : un joueur factice immobile (skin d'un joueur), invulnerable, qui regarde les joueurs.
 * Role :
 *  - menu : caisses, loadouts, stats, ranked, parrainage, noel, jouer -> clic droit ouvre le menu ;
 *    "cmd:<commande>" -> clic droit lance la commande (en tant que joueur) ;
 *  - top1 / top2 / top3 : statue du joueur a cette place du classement ranked (skin, nom, arme du podium),
 *    mise a jour toute seule ;
 *  - deco : decoratif.
 * Pose : /fl pnj add <role> [nom], skin : /fl pnj skin <joueur> (le plus proche, 5 blocs).
 */
public class NpcEntity extends PathfinderMob {
    public static final List<String> ROLES = List.of("caisses", "loadouts", "stats", "ranked", "parrainage", "noel", "jouer",
            "top1", "top2", "top3", "deco");
    private static final Map<String, String> LABELS = Map.of(
            "caisses", "Caisses", "loadouts", "Loadouts", "stats", "Stats", "ranked", "Ranked",
            "parrainage", "Parrainage", "noel", "Calendrier de Noël", "jouer", "Jouer", "deco", "");

    private static final EntityDataAccessor<String> ROLE = SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_ID = SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_NAME = SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_VALUE = SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_SIG = SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);

    public NpcEntity(EntityType<? extends NpcEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setInvulnerable(true);
        setCustomNameVisible(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(ROLE, "deco");
        entityData.define(SKIN_ID, "");
        entityData.define(SKIN_NAME, "");
        entityData.define(SKIN_VALUE, "");
        entityData.define(SKIN_SIG, "");
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 10F, 1F));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    // ------------------------------------------------------------------ donnees

    public String role() {
        return entityData.get(ROLE);
    }

    public UUID skinId() {
        try {
            return UUID.fromString(entityData.get(SKIN_ID));
        } catch (IllegalArgumentException e) {
            return UUID.nameUUIDFromBytes(("npc:" + getStringUUID()).getBytes());
        }
    }

    public String skinName() {
        return entityData.get(SKIN_NAME);
    }

    public String skinValue() {
        return entityData.get(SKIN_VALUE);
    }

    public String skinSignature() {
        return entityData.get(SKIN_SIG);
    }

    public void setRole(String role, String name) {
        String r = role.toLowerCase(Locale.ROOT);
        entityData.set(ROLE, r);
        String label = name != null && !name.isBlank() ? name : LABELS.getOrDefault(r, r.startsWith("cmd:") ? "" : r);
        if (r.startsWith("top")) {
            refreshTop();
        } else if (label.isEmpty()) {
            setCustomName(null);
            setCustomNameVisible(false);
        } else {
            MutableComponent c = Component.literal(label).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
            if (!r.equals("deco")) {
                c.append(Component.literal("  clic droit").withStyle(ChatFormatting.GRAY));
            }
            setCustomName(c);
            setCustomNameVisible(true);
        }
    }

    public void setSkin(UUID id, String name, String value, String signature) {
        entityData.set(SKIN_ID, id == null ? "" : id.toString());
        entityData.set(SKIN_NAME, name == null ? "" : name);
        entityData.set(SKIN_VALUE, value == null ? "" : value);
        entityData.set(SKIN_SIG, signature == null ? "" : signature);
    }

    /** Skin d'un joueur connu du serveur (en ligne, ou deja venu : skin releve a sa connexion). */
    public boolean setSkinFrom(String playerName) {
        ServerPlayer online = getServer() == null ? null : getServer().getPlayerList().getPlayerByName(playerName);
        if (online != null) {
            String v = "";
            String s = "";
            for (com.mojang.authlib.properties.Property p : online.getGameProfile().getProperties().get("textures")) {
                v = p.getValue();
                s = p.getSignature() == null ? "" : p.getSignature();
            }
            setSkin(online.getUUID(), online.getGameProfile().getName(), v, s);
            return true;
        }
        for (Map.Entry<String, StatsStore.PlayerStats> e : StatsStore.all().entrySet()) {
            StatsStore.PlayerStats p = e.getValue();
            if (p.name != null && p.name.equalsIgnoreCase(playerName)) {
                setSkin(UUID.fromString(e.getKey()), p.name, p.skinValue, p.skinSignature);
                return true;
            }
        }
        return false;
    }

    /** Statue du classement : joueur a cette place, avec l'arme du podium. */
    private void refreshTop() {
        int place;
        try {
            place = Integer.parseInt(role().substring(3));
        } catch (RuntimeException e) {
            return;
        }
        List<Map.Entry<String, StatsStore.PlayerStats>> board = StatsStore.leaderboard();
        BrConfig cfg = BrConfig.get();
        MutableComponent name = Component.literal("#" + place + " ").withStyle(place == 1 ? ChatFormatting.GOLD
                : place == 2 ? ChatFormatting.WHITE : ChatFormatting.RED, ChatFormatting.BOLD);
        if (place >= 1 && place <= board.size()) {
            Map.Entry<String, StatsStore.PlayerStats> e = board.get(place - 1);
            StatsStore.PlayerStats p = e.getValue();
            UUID id = UUID.fromString(e.getKey());
            if (!id.toString().equals(entityData.get(SKIN_ID)) || !String.valueOf(p.skinValue).equals(skinValue())) {
                setSkin(id, p.name, p.skinValue, p.skinSignature);
            }
            int ri = Ranks.held(p);
            name.append(Component.literal(p.name).withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("  " + cfg.rankName(ri) + " · " + p.points + " pts").withStyle(ChatFormatting.GRAY));
        } else {
            name.append(Component.literal("place libre").withStyle(ChatFormatting.GRAY));
        }
        setCustomName(name);
        setCustomNameVisible(true);
        String weapon = place >= 1 && place <= cfg.podiumWeapons.size() ? cfg.podiumWeapons.get(place - 1) : null;
        if (weapon != null && !weapon.isEmpty() && getMainHandItem().isEmpty()) {
            try {
                setItemSlot(EquipmentSlot.MAINHAND, com.codmatchmaking.loadout.TaczLoadoutBuilder.buildGunStack(weapon, null));
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && tickCount % 600 == 5 && role().startsWith("top")) {
            refreshTop();
        }
    }

    // ------------------------------------------------------------------ interaction

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        String r = role();
        if (r.equals("deco") || r.startsWith("top")) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.NpcClient.interact(r));
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    // ------------------------------------------------------------------ immobile et invulnerable

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && super.hurt(source, amount);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity e) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public boolean removeWhenFarAway(double d) {
        return false;
    }

    @Override
    public boolean canBeLeashed(Player p) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource s, int looting, boolean hit) {
    }

    @Override
    public ItemStack getPickResult() {
        return ItemStack.EMPTY;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("FlRole", role());
        tag.putString("FlSkinId", entityData.get(SKIN_ID));
        tag.putString("FlSkinName", skinName());
        tag.putString("FlSkinValue", skinValue());
        tag.putString("FlSkinSig", skinSignature());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(ROLE, tag.getString("FlRole").isEmpty() ? "deco" : tag.getString("FlRole"));
        entityData.set(SKIN_ID, tag.getString("FlSkinId"));
        entityData.set(SKIN_NAME, tag.getString("FlSkinName"));
        entityData.set(SKIN_VALUE, tag.getString("FlSkinValue"));
        entityData.set(SKIN_SIG, tag.getString("FlSkinSig"));
        setInvulnerable(true);
    }
}
