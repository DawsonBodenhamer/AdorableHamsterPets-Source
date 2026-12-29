package net.dawson.adorablehamsterpets.entity.custom;

import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.dawson.adorablehamsterpets.advancement.criterion.ModCriteria;
import net.dawson.adorablehamsterpets.config.ConfigDataCache;
import net.dawson.adorablehamsterpets.config.Configs;
import net.dawson.adorablehamsterpets.entity.ModEntities;
import net.dawson.adorablehamsterpets.flute.AcornMusicDiscRewardPolicy;
import net.dawson.adorablehamsterpets.flute.FlutePerformanceManager;
import net.dawson.adorablehamsterpets.item.ModItems;
import net.dawson.adorablehamsterpets.sound.ModSounds;
import net.dawson.adorablehamsterpets.util.HamsterNbtUtil;
import net.dawson.adorablehamsterpets.util.HamsterState;
import net.dawson.adorablehamsterpets.util.HamsterTransfers;
import net.dawson.adorablehamsterpets.util.HamsterPhysicsUtil;
import net.dawson.adorablehamsterpets.util.ParticleEffectsUtil;
import net.dawson.adorablehamsterpets.util.TreeHeistUtil;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.ThrownEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * A standard thrown entity wrapper for hamsters.
 * Acts as a compatibility layer for any mods that interact with projectiles.
 */
public class HamsterProjectileEntity extends ThrownEntity {

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Constants and Static Utilities
     * ────────────────────────────────────────────────────────────────────────────*/

    public static final TrackedData<NbtCompound> HAMSTER_DATA = DataTracker.registerData(HamsterProjectileEntity.class, TrackedDataHandlerRegistry.NBT_COMPOUND);
    private NbtCompound transfer = new NbtCompound();
    private boolean pendingRelease;
    private int retryTicks;

    public boolean carriesTransfer(UUID move) {
        return transfer.containsUuid("Move") && move.equals(transfer.getUuid("Move"));
    }

    public void setTransfer(NbtCompound data) {
        transfer = data.copy();
    }

    private HamsterEntity restorePassenger(ServerWorld world, PlayerEntity owner) {
        HamsterEntity hamster = HamsterNbtUtil.createFromNbt(world, owner, getHamsterData());
        if (hamster == null || world.getEntity(hamster.getUuid()) != null) return null;
        if (transfer.isEmpty()) return hamster;
        if (!transfer.containsUuid("Owner")) return null;
        if (owner == null) hamster.setOwnerUuid(transfer.getUuid("Owner"));
        return HamsterTransfers.restore(transfer, hamster, hamster.getOwnerUuid()) ? hamster : null;
    }

    private void deferRelease() {
        if (transfer.isEmpty() && HamsterState.fromNbt(getHamsterData().copy()).isEmpty()) {
            discard();
            return;
        }
        pendingRelease = true;
        setVelocity(Vec3d.ZERO);
        setNoGravity(true);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Instance Fields
     * ────────────────────────────────────────────────────────────────────────────*/

    private boolean hasPlayedIncomingSound = false;

    public HamsterEntity clientDummyHamster;

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Constructors
     * ────────────────────────────────────────────────────────────────────────────*/

    public HamsterProjectileEntity(EntityType<? extends ThrownEntity> entityType, World world) {
        super(entityType, world);
    }

    public HamsterProjectileEntity(World world, LivingEntity owner) {
        super(ModEntities.HAMSTER_PROJECTILE.get(), owner, world);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Lifecycle Hooks
     * ────────────────────────────────────────────────────────────────────────────*/

    @Override
    public void tick() {
        if (pendingRelease && getWorld() instanceof ServerWorld world) {
            if (retryTicks++ % 20 == 0) {
                HamsterEntity pet = restorePassenger(world, getOwner() instanceof PlayerEntity player ? player : null);
                if (pet != null) {
                    pet.setPosition(getPos());
                    if (HamsterTransfers.spawn(world, pet)) discard();
                }
            }
            return;
        }
        // --- Custom Collision Check ---
        // Used for non-solid heistable blocks (e.g. Dynamic Trees mod)
        if (!this.getWorld().isClient()) {
            BlockHitResult bhr = TreeHeistUtil.checkNonSolidCollision(this);

            if (bhr != null) {
                this.onCollision(bhr);
                return; // Stop tick, entity is discarded in onCollision
            }
        }

        super.tick();

        // Simulate trajectory to play warning sound
        if (!this.getWorld().isClient() && !this.hasPlayedIncomingSound && this.age > 1) {
            HamsterPhysicsUtil.simulateTrajectoryAndCheckSound(this);
        }

        // --- Particle Trail Logic ---
        if (!this.getWorld().isClient()) {
            boolean isBuffed = false;
            NbtCompound nbt = this.getHamsterData();
            if (!nbt.isEmpty() && nbt.contains("greenBeanBuffData")) {
                NbtCompound buffData = nbt.getCompound("greenBeanBuffData");
                isBuffed = buffData.getLong("greenBeanBuffDuration") > this.getWorld().getTime();
            }

            int particleDelay = isBuffed ? 3 : 5;

            if (this.age > particleDelay) {
                Vec3d currentVelocity = this.getVelocity();
                double offsetMultiplier = 1.5;
                double spawnX = this.prevX - (currentVelocity.x * offsetMultiplier);
                double spawnY = this.prevY + (this.getHeight() / 2.0) - (currentVelocity.y * offsetMultiplier);
                double spawnZ = this.prevZ - (currentVelocity.z * offsetMultiplier);

                ParticleEffectsUtil.spawnParticles(
                        this.getWorld(),
                        new Vec3d(spawnX, spawnY, spawnZ),
                        // CLOUD instead of GUST on 1.20.1
                        ParticleTypes.CLOUD,
                        1,
                        new Vec3d(0.1, 0.1, 0.1),
                        0.0
                );
            }
        }

        // Failsafe
        if (!this.getWorld().isClient() && this.getHamsterData().isEmpty()) {
            this.discard();
        }
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Public API Methods
     * ────────────────────────────────────────────────────────────────────────────*/

    public void setHamsterData(NbtCompound nbt) {
        this.dataTracker.set(HAMSTER_DATA, nbt);
    }

    public NbtCompound getHamsterData() {
        return this.dataTracker.get(HAMSTER_DATA);
    }

    public void setHasPlayedIncomingSound(boolean val) {
        this.hasPlayedIncomingSound = val;
    }

    public boolean hasPlayedIncomingSound() {
        return this.hasPlayedIncomingSound;
    }

    public boolean isHitTargetValid(Entity entity) {
        return this.canHit(entity);
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.put("HamsterData", this.getHamsterData());
        if (!transfer.isEmpty()) nbt.put("AHPTransfer", transfer.copy());
        if (pendingRelease) nbt.putBoolean("AHPPendingRelease", true);
        nbt.putBoolean("HasPlayedIncomingSound", this.hasPlayedIncomingSound);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        transfer = HamsterTransfers.readRecord(nbt, "AHPTransfer");
        pendingRelease = nbt.getBoolean("AHPPendingRelease");
        if (nbt.contains("HamsterData", 10)) { // 10 = Compound
            this.setHamsterData(nbt.getCompound("HamsterData"));
        }
        this.hasPlayedIncomingSound = nbt.getBoolean("HasPlayedIncomingSound");
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Overrides
     * ────────────────────────────────────────────────────────────────────────────*/

    @Override
    protected void initDataTracker() {
        this.dataTracker.startTracking(HAMSTER_DATA, new NbtCompound());
    }

    @Override
    protected float getGravity() {
        return (float) Math.abs(AdorableHamsterPets.MAIN_CONFIG.hamsterThrowGravity.get()); // 1.20.1: getGravity expects float
    }

    @Override
    protected boolean canHit(Entity entity) {
        if (entity == this) {
            return false;
        }

        if (entity instanceof ArmorStandEntity) {
            return !entity.isSpectator();
        }

        Entity owner = this.getOwner();
        if (owner != null) {
            if (!Configs.AHP_MAIN.yeetFriendlyFire) {
                return false;
            }
        }

        return super.canHit(entity);
    }

    @Override
    protected void onEntityHit(EntityHitResult entityHitResult) {
        super.onEntityHit(entityHitResult);
        if (this.getWorld().isClient()) return;

        Entity hitEntity = entityHitResult.getEntity();
        NbtCompound hamsterNbt = this.getHamsterData();

        // Safety check
        PlayerEntity ownerPlayer = this.getOwner() instanceof PlayerEntity p ? p : null;

        if (!hamsterNbt.isEmpty()) {
            HamsterEntity hamster = restorePassenger((ServerWorld) getWorld(), ownerPlayer);
            if (hamster == null) {
                deferRelease();
                return;
            }
            boolean playEffects = false;
            SoundEvent impactSound = SoundEvents.ENTITY_GENERIC_SMALL_FALL; // Fallback

            // Create DamageSource where thrown hamster is attacker
            DamageSource damageSource = hamster.getDamageSources().mobAttack(hamster);

            if (hitEntity instanceof ArmorStandEntity) {
                playEffects = true;
                impactSound = ModSounds.getDynamicEntitySound(hitEntity, false, damageSource);
            } else if (hitEntity instanceof LivingEntity livingHit && this.getOwner() != null) {

                float damageAmount = HamsterPhysicsUtil.calculateThrowDamage(hamster, hamster.getArmorStack());
                boolean damaged = livingHit.damage(damageSource, damageAmount); // Hamster is damage source

                if (damaged) {
                    boolean isDeath = livingHit.isDead() || livingHit.getHealth() <= 0.0f;
                    impactSound = ModSounds.getDynamicEntitySound(hitEntity, isDeath, damageSource);

                    // Music Disc Drop Logic
                    // Charged creeper deaths drop Cheese unless every ritual condition passes
                    if (isDeath && livingHit instanceof CreeperEntity creeper) {
                        UUID throwerUuid = ownerPlayer == null ? null : ownerPlayer.getUuid();
                        UUID qualifiedRescuerUuid = hamster.getFluteProgressState().getQualifiedRescuerUuid();
                        boolean calmedByNormalRiff = FlutePerformanceManager.isAffectedByNormalRiff(creeper);
                        AcornMusicDiscRewardPolicy.Outcome rewardOutcome;

                        synchronized (hamster.getFluteProgressState()) {
                            rewardOutcome = AcornMusicDiscRewardPolicy.evaluate(
                                    true,
                                    creeper.shouldRenderOverlay(),
                                    calmedByNormalRiff,
                                    throwerUuid,
                                    qualifiedRescuerUuid,
                                    hamster.getFluteProgressState().hasAvailableRewardFor(throwerUuid));
                            if (rewardOutcome == AcornMusicDiscRewardPolicy.Outcome.ACORN_DISC
                                    && !hamster.getFluteProgressState().consumeReward(throwerUuid)) {
                                // Preserve ordinary charged-creeper drop if consumption loses race
                                rewardOutcome = AcornMusicDiscRewardPolicy.Outcome.CHEESE_DISC;
                            }
                        }

                        if (rewardOutcome == AcornMusicDiscRewardPolicy.Outcome.ACORN_DISC) {
                            ItemScatterer.spawn(
                                    this.getWorld(),
                                    creeper.getX(),
                                    creeper.getY(),
                                    creeper.getZ(),
                                    new ItemStack(ModItems.MUSIC_DISC_ACORN.get()));
                            if (ownerPlayer instanceof ServerPlayerEntity thrower) {
                                ModCriteria.ACORN_MUSIC_DISC.trigger(thrower);
                            }
                        } else if (rewardOutcome == AcornMusicDiscRewardPolicy.Outcome.CHEESE_DISC) {
                            ItemScatterer.spawn(
                                    this.getWorld(),
                                    creeper.getX(),
                                    creeper.getY(),
                                    creeper.getZ(),
                                    new ItemStack(ModItems.MUSIC_DISC_CHEESE.get()));
                        }
                    }

                    // Apply damage
                    livingHit.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 20, 0, false, false, false));

                    // Calculate knockback direction based on velocity
                    Vec3d currentVel = this.getVelocity();
                    double knockbackStrength = 0.5;

                    // Apply knockback
                    livingHit.takeKnockback(knockbackStrength, -currentVel.x, -currentVel.z);
                    playEffects = true;
                }
            } else {
                playEffects = true;
                impactSound = ModSounds.getDynamicEntitySound(hitEntity, false, damageSource);
            }

            if (playEffects) {
                // Temporarily give unspawned hamster the projectile's position so SFX works
                hamster.setPosition(this.getPos());
                // Feedback
                HamsterPhysicsUtil.broadcastImpactSound(hamster, impactSound, 1.0f);
                HamsterPhysicsUtil.broadcastImpactSound(hamster, ModSounds.HAMSTER_IMPACT.get(), 1.0f);
                ParticleEffectsUtil.spawnParticles(this.getWorld(), new Vec3d(this.getX(), this.getY() + this.getHeight() / 2.0, this.getZ()), ParticleTypes.POOF, 50, new Vec3d(0.4, 0.4, 0.4), 0.1);
            }

            Vec3d impactPos = this.getPos();

            // Pass null for face & state since impacting an entity
            HamsterPhysicsUtil.finalizeImpact(hamster, this.getVelocity(), impactPos, null, null);
            if (((ServerWorld) getWorld()).getEntity(hamster.getUuid()) != hamster) {
                deferRelease();
                return;
            }
        }
        this.discard();
    }

    @Override
    protected void onBlockHit(BlockHitResult blockHitResult) {
        super.onBlockHit(blockHitResult);
        if (this.getWorld().isClient()) return;

        NbtCompound hamsterNbt = this.getHamsterData();
        PlayerEntity ownerPlayer = this.getOwner() instanceof PlayerEntity p ? p : null;

        if (!hamsterNbt.isEmpty()) {
            HamsterEntity hamster = restorePassenger((ServerWorld) getWorld(), ownerPlayer);
            if (hamster == null) {
                deferRelease();
                return;
            }
            BlockPos hitPos = blockHitResult.getBlockPos();
            BlockState hitState = this.getWorld().getBlockState(hitPos);

            if (TreeHeistUtil.isValidHeistStartBlock(hitState)) {
                // 1. Scan first to identify the tree anchor
                TreeHeistUtil.TreeScanResult scanResult = TreeHeistUtil.scanForTree(this.getWorld(), hitPos);

                // 2. Check occupancy
                if (HamsterTreeSearcherEntity.isBlockOccupied(this.getWorld(), scanResult.treeId())) {
                    // Tree is busy
                    if (ownerPlayer != null) {
                        ownerPlayer.sendMessage(Text.translatable("message.adorablehamsterpets.tree_heist_occupied").formatted(Formatting.RED), true);
                    }
                    fallbackBlockHit(blockHitResult, hamster);
                } else {
                    // Tree is free. Start Heist
                    hamster.triggerLeafPopEffects(hitPos, true);
                    HamsterTreeSearcherEntity searcher = ModEntities.HAMSTER_TREE_SEARCHER.get().create(this.getWorld());
                    if (searcher != null) {
                        NbtCompound fullNbt = new NbtCompound();
                        hamster.writeNbt(fullNbt); // Use writeNbt to capture full entity state (Owner, Attributes, etc.)
                        // Pass already-calculated scan result
                        searcher.initializeSearch(hitPos, scanResult, fullNbt);
                        if (searcher.spawnOrConfirmRelease()) {
                            discard();
                            return;
                        }
                    }
                }
            } else {
                fallbackBlockHit(blockHitResult, hamster);
            }
            if (((ServerWorld) getWorld()).getEntity(hamster.getUuid()) != hamster) {
                deferRelease();
                return;
            }
        }
        this.discard();
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Private Helpers
     * ────────────────────────────────────────────────────────────────────────────*/

    private void fallbackBlockHit(BlockHitResult blockHitResult, HamsterEntity hamster) {
        // --- Standard Block Collision Handling ---
        Vec3d impactPos = this.getPos();
        BlockState hitState = this.getWorld().getBlockState(blockHitResult.getBlockPos());

        // Temporarily position so SFX works
        hamster.setPosition(impactPos);

        // Feedback
        SoundEvent impactSound = ModSounds.getDynamicBlockSound(hitState);
        HamsterPhysicsUtil.broadcastImpactSound(hamster, impactSound, 1.2f); // Dynamic block sound based on surface
        HamsterPhysicsUtil.broadcastImpactSound(hamster, SoundEvents.ENTITY_GENERIC_SMALL_FALL, 1.2f); // Armor sound if applicable

        HamsterPhysicsUtil.finalizeImpact(hamster, this.getVelocity(), impactPos, blockHitResult.getSide(), hitState);
    }
}
