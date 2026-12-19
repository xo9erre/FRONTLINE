package fr.fallenlegion;

import com.codmatchmaking.game.Team;
import net.minecraft.world.damagesource.DamageSource;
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
    /** Fantome du parcours : traverse par les balles. */
    boolean ghost;

    public BotEntity(EntityType<? extends BotEntity> type, Level level) {
        super(type, level);
        setCustomNameVisible(false);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanPassDoors(true);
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
        return !ghost && super.isPickable();
    }

    @Override
    public boolean canBeCollidedWith() {
        return !ghost && super.canBeCollidedWith();
    }

    @Override
    public boolean isPushable() {
        return !ghost && !isNoAi() && super.isPushable();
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
