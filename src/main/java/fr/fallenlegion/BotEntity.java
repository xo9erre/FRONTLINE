package fr.fallenlegion;

import com.codmatchmaking.game.Team;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Bot soldat des parties TDM / FFA : modele de joueur, arme TaCZ, pilote par Bots.think a chaque tick.
 * Jamais sauvegarde avec le monde ; supprime en fin de partie.
 */
public class BotEntity extends PathfinderMob {
    public static final String TAG = "fl_bot";

    /** Etat de pilotage (serveur uniquement). */
    Team team;
    LivingEntity target;
    boolean targetVisible;
    int reaction;
    int reactionGoal;
    int burst;
    int pause;
    int strafeTicks;
    float strafeDir = 1f;
    int thinkTicks;
    Vec3 goal;
    int drawRetry;
    /** Mode Infecte : bot du cote des infectes (epee, rapide) ; sinon survivant arme. */
    boolean infected;
    /** Fantome du parcours : traverse par les balles et les joueurs (synchronise avec le client). */
    private static final EntityDataAccessor<Boolean> GHOST = SynchedEntityData.defineId(BotEntity.class, EntityDataSerializers.BOOLEAN);

    public BotEntity(EntityType<? extends BotEntity> type, Level level) {
        super(type, level);
        setCustomNameVisible(false);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanPassDoors(true);
        }
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(GHOST, false);
    }

    public boolean isGhost() {
        return entityData.get(GHOST);
    }

    void setGhost(boolean g) {
        entityData.set(GHOST, g);
    }

    /** Cibles et fantome ne poussent personne (la poussee du joueur local se calcule cote client). */
    @Override
    protected void pushEntities() {
        if (!isGhost() && !isNoAi()) {
            super.pushEntities();
        }
    }

    @Override
    protected void doPush(Entity other) {
        if (!isGhost() && !isNoAi()) {
            super.doPush(other);
        }
    }

    @Override
    public void push(Entity other) {
        if (!isGhost() && !isNoAi()) {
            super.push(other);
        }
    }

    public static AttributeSupplier.Builder attributes() {
        return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.FOLLOW_RANGE, 64).add(Attributes.ATTACK_DAMAGE, 3);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        Bots.think(this);
    }

    @Override
    public boolean isPickable() {
        return !isGhost() && super.isPickable();
    }

    @Override
    public boolean canBeCollidedWith() {
        return !isGhost() && super.canBeCollidedWith();
    }

    @Override
    public boolean isPushable() {
        return !isGhost() && !isNoAi() && super.isPushable();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double d) {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }
}
