package com.chaincannon.entity;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.registry.ModEntities;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * The grappling hook and the chain behind it: one entity per chain (the chain links are drawn by its renderer, there are no link entities).
 * <p>
 * The server holds the truth: the state ({@link HookState}), the owner, the chain length and the block or entity the hook holds. The client
 * receives the state, owner, length, face and target through tracked data (sent only when they change) and the position through the normal
 * entity tracker, and interpolates between ticks. The entity type is never saved, so a restart or an unloaded chunk leaves no orphan.
 */
public class GrappleHookEntity extends Entity {
    private static final TrackedData<Byte> STATE = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.BYTE);
    private static final TrackedData<Integer> OWNER = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Float> LENGTH = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Integer> TARGET = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Byte> FACE = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.BYTE);
    /** The hand the chain comes out of (Hand ordinal): the one that fired it, moved along when the cannon changes hands. */
    private static final TrackedData<Byte> HAND = DataTracker.registerData(GrappleHookEntity.class, TrackedDataHandlerRegistry.BYTE);

    /** Reel-in speed of a retracting hook, blocks per tick, and how long it may take at most. */
    private static final double RETRACT_SPEED = 1.6;
    private static final int RETRACT_TICKS = 60;
    /** A flying hook gives up after this many ticks even if it is still within range. */
    public static final int MAX_FLIGHT_TICKS = 200;

    private int flightTicks;
    private int retractTicks;
    private int brokenTicks;

    // ---- client-side animation state
    private float prevLength;
    private float lengthNow;
    private float climbPhase;
    private float prevClimbPhase;
    private float climbRate;
    private int attachedAt = -1000;
    /** The owning client's own prediction of the length (NaN when the server value is used). */
    private double predictedLength = Double.NaN;
    private int indexedOwner = -1;

    public GrappleHookEntity(EntityType<? extends GrappleHookEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.ignoreCameraFrustum = true;              // the renderer culls by the span of the whole chain instead
    }

    public static GrappleHookEntity launch(ServerWorld world, ServerPlayerEntity owner, Hand hand, Vec3d from, Vec3d velocity) {
        GrappleHookEntity hook = new GrappleHookEntity(ModEntities.GRAPPLE_HOOK, world);
        hook.dataTracker.set(OWNER, owner.getId());
        hook.setHand(hand);
        hook.refreshPositionAndAngles(from.x, from.y, from.z, owner.getYaw(), owner.getPitch());
        hook.setVelocity(velocity);
        hook.dataTracker.set(LENGTH, (float) from.distanceTo(Rope.grip(owner)));
        return hook;
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(STATE, (byte) HookState.FLYING.ordinal());
        builder.add(OWNER, -1);
        builder.add(LENGTH, 0.0f);
        builder.add(TARGET, -1);
        builder.add(FACE, (byte) Direction.UP.getId());
        builder.add(HAND, (byte) Hand.MAIN_HAND.ordinal());
    }

    // ---------------------------------------------------------------- state

    public HookState getState() {
        return HookState.byId(this.dataTracker.get(STATE));
    }

    public void setState(HookState state) {
        this.dataTracker.set(STATE, (byte) state.ordinal());
    }

    public int getOwnerId() {
        return this.dataTracker.get(OWNER);
    }

    public @Nullable Entity getOwner() {
        return getWorld().getEntityById(getOwnerId());
    }

    /** The chain length the server allows (blocks). */
    public float getLength() {
        return this.dataTracker.get(LENGTH);
    }

    public void setLength(double length) {
        float value = (float) length;
        if (Math.abs(value - getLength()) > 1.0E-4f) {
            this.dataTracker.set(LENGTH, value);   // tracked data is only sent when it changes
        }
    }

    public boolean hasTargetEntity() {
        return this.dataTracker.get(TARGET) >= 0;
    }

    public @Nullable Entity getTargetEntity() {
        int id = this.dataTracker.get(TARGET);
        return id < 0 ? null : getWorld().getEntityById(id);
    }

    /** The face of the block the hook bit into (it points into the block, against this face). */
    public Direction getFace() {
        return Direction.byId(this.dataTracker.get(FACE));
    }

    /** The hand the chain is drawn from (if it still holds a cannon; see CannonHand.holding). */
    public Hand getHand() {
        return this.dataTracker.get(HAND) == Hand.OFF_HAND.ordinal() ? Hand.OFF_HAND : Hand.MAIN_HAND;
    }

    public void setHand(Hand hand) {
        this.dataTracker.set(HAND, (byte) hand.ordinal());
    }

    /** Server: bites into a block face at {@code at}. */
    public void attachToBlock(Vec3d at, Direction face) {
        setPosition(at.x, at.y, at.z);
        setVelocity(Vec3d.ZERO);
        this.dataTracker.set(FACE, (byte) face.getId());
        setState(HookState.ATTACHED);
    }

    /** Server: grabs an entity (only when the config allows it). */
    public void attachToEntity(Entity target) {
        this.dataTracker.set(TARGET, target.getId());
        Vec3d at = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
        setPosition(at.x, at.y, at.z);
        setVelocity(Vec3d.ZERO);
        setState(HookState.ATTACHED);
    }

    public void startRetracting() {
        this.dataTracker.set(TARGET, -1);
        this.retractTicks = 0;
        setState(HookState.RETRACTING);
    }

    public void snap() {
        this.dataTracker.set(TARGET, -1);
        this.brokenTicks = 0;
        setVelocity(Vec3d.ZERO);
        setState(HookState.BROKEN);
    }

    // ---------------------------------------------------------------- ticking

    @Override
    public void tick() {
        super.tick();
        if (getWorld().isClient) {
            clientTick();
            return;
        }
        ChainSession session = ChainManager.sessionOf(this);
        switch (getState()) {
            case FLYING -> {
                if (session == null) {
                    discard();                          // an orphan (its player left): never keep it
                } else {
                    fly(session);
                }
            }
            case ATTACHED -> {
                if (session == null) {
                    discard();
                } else if (hasTargetEntity()) {
                    Entity target = getTargetEntity();
                    if (target != null) {
                        Vec3d at = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
                        setPosition(at.x, at.y, at.z);
                    }
                }
            }
            case RETRACTING -> retract();
            case BROKEN -> {
                if (++this.brokenTicks > 3) {
                    discard();
                }
            }
        }
    }

    private void fly(ChainSession session) {
        CannonConfig config = CannonConfig.get();
        Vec3d pos = getPos();
        Vec3d velocity = getVelocity();
        Vec3d end = pos.add(velocity);
        BlockHitResult blockHit = getWorld().raycast(new RaycastContext(pos, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.ANY, this));
        Vec3d stop = blockHit.getType() == HitResult.Type.MISS ? end : blockHit.getPos();
        if (config.hookEntities && session.mode() == com.chaincannon.item.CannonMode.GRAPPLE) {
            EntityHitResult entityHit = ProjectileUtil.getEntityCollision(getWorld(), this, pos, stop,
                    getBoundingBox().stretch(velocity).expand(1.0), entity -> canGrab(entity, session));
            if (entityHit != null) {
                ChainManager.onHookHitEntity(session, entityHit.getEntity());
                return;
            }
        }
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            ChainManager.onHookHitBlock(session, blockHit);
            return;
        }
        setPosition(end.x, end.y, end.z);
        setVelocity(velocity.multiply(0.99).add(0.0, -config.hookGravity, 0.0));
        double reach = end.distanceTo(Rope.grip(session.player()));
        setLength(reach);
        // Out of range, out of time, or about to fly into an unloaded chunk: a miss. (A hook that stops ticking because its chunk no longer
        // ticks is ended by ChainManager's flight watchdog.)
        if (reach > session.maxLength() || ++this.flightTicks > MAX_FLIGHT_TICKS || !getWorld().isChunkLoaded(net.minecraft.util.math.BlockPos.ofFloored(end.add(velocity)))) {
            ChainManager.onHookMissed(session, false);
        }
    }

    private boolean canGrab(Entity entity, ChainSession session) {
        return entity instanceof LivingEntity living && living.isAlive() && entity != session.player() && entity.canHit() && !entity.isSpectator()
                && !(entity instanceof PlayerEntity player && player.isCreative());
    }

    /** Reels back to the owner's hands through anything in the way, then disappears (the hook item went back to the player already). */
    private void retract() {
        Entity owner = getOwner();
        if (owner == null || owner.getWorld() != getWorld() || ++this.retractTicks > RETRACT_TICKS) {
            discard();
            return;
        }
        Vec3d to = Rope.grip(owner).subtract(getPos());
        double d = to.length();
        if (d < RETRACT_SPEED + 0.5) {
            discard();
            return;
        }
        Vec3d step = to.multiply(RETRACT_SPEED / d);
        setVelocity(step);
        setPosition(getX() + step.x, getY() + step.y, getZ() + step.z);
        setLength(d);
    }

    private void clientTick() {
        int owner = getOwnerId();
        if (owner != this.indexedOwner) {
            if (this.indexedOwner >= 0) {
                HookIndex.remove(this, this.indexedOwner);
            }
            this.indexedOwner = owner;
        }
        if (owner >= 0) {
            HookIndex.put(this, owner);
        }
        this.prevLength = this.lengthNow;
        this.lengthNow = (float) getRenderLength();
        float moved = Math.abs(this.lengthNow - this.prevLength);
        if (this.age < 2 || moved > 2.0f) {
            moved = 0.0f;                               // first ticks or a snap to the server value: not climbing
            this.prevLength = this.lengthNow;
        }
        this.climbRate = this.climbRate * 0.6f + moved * 0.4f;
        this.prevClimbPhase = this.climbPhase;
        // One full hand-over-hand cycle (each arm reaches once) per block climbed.
        this.climbPhase += moved * (float) (Math.PI * 2.0);
    }

    @Override
    public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        if (STATE.equals(data) && getWorld().isClient) {
            if (getState() == HookState.ATTACHED) {
                this.attachedAt = this.age;
            }
            com.chaincannon.sound.ChainSounds.bridge().hookState(this, getState());   // impact, release and snap sounds
        }
    }

    @Override
    public void onRemoved() {
        super.onRemoved();
        if (getWorld().isClient && this.indexedOwner >= 0) {
            HookIndex.remove(this, this.indexedOwner);
        }
    }

    // ---------------------------------------------------------------- client animation getters

    /** The length to draw and to move by: the owner's prediction if it has one, else the server's value. */
    public double getRenderLength() {
        return Double.isNaN(this.predictedLength) ? getLength() : this.predictedLength;
    }

    public double getPredictedLength() {
        return this.predictedLength;
    }

    public void setPredictedLength(double length) {
        this.predictedLength = length;
    }

    public float getLerpedLength(float tickDelta) {
        return this.prevLength + (this.lengthNow - this.prevLength) * tickDelta;
    }

    public float getClimbPhase(float tickDelta) {
        return this.prevClimbPhase + (this.climbPhase - this.prevClimbPhase) * tickDelta;
    }

    /** Blocks climbed per tick, smoothed (0 while hanging still). */
    public float getClimbRate() {
        return this.climbRate;
    }

    /** True if this hook ever bit in (a retracting hook that never did was a miss). */
    public boolean wasAttached() {
        return this.attachedAt > -1000;
    }

    /** Ticks since the hook bit in (for the wobble of the chain after impact). */
    public float getTicksSinceAttach(float tickDelta) {
        return this.age - this.attachedAt + tickDelta;
    }

    // ---------------------------------------------------------------- an inert thing

    @Override
    public boolean damage(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean canHit() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 160.0 * 160.0;
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        // never saved (EntityType#disableSaving): nothing to read
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
    }
}
