package com.scarasol.sona.entity;

import com.scarasol.sona.accessor.mixin.ILivingEntityAccessor;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.init.SonaEntities;
import com.scarasol.sona.init.SonaMobEffects;
import com.scarasol.sona.util.ServerRenderEmitter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.PlayMessages;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nullable;
import java.util.UUID;

public class SoundDecoy extends Mob {

    private int amplifier;
    private int life;

    private String soundEvent;
    @Nullable private UUID soundOwner;

    public void setSoundOwner(@Nullable UUID soundOwner) {
        this.soundOwner = soundOwner;
    }

    public SoundDecoy(EntityType<? extends Mob> entityType, Level level, int amplifier) {
        super(entityType, level);
        life = 20 * CommonConfig.DECOY_LIFE.get() * (amplifier + 1);
        this.amplifier = amplifier;
        this.setNoGravity(true);
        this.setNoAi(true);
    }

    public SoundDecoy(EntityType<SoundDecoy> entityType, Level level) {
        this(entityType, level, 0);
    }

    public SoundDecoy(PlayMessages.SpawnEntity spawnEntity, Level level) {
        this(SonaEntities.SOUND_DECOY.get(), level);
    }

    @Override
    public @NotNull Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    public String getSoundEvent() {
        return soundEvent;
    }

    public int getAmplifier() {
        return amplifier;
    }

    public void setSoundEvent(String soundEvent) {
        this.soundEvent = soundEvent;
    }

    @Override
    public SoundEvent getHurtSound(@NotNull DamageSource ds) {
        return null;
    }

    @Override
    public SoundEvent getDeathSound() {
        return null;
    }

    @Override
    public boolean causeFallDamage(float l, float d, @NotNull DamageSource source) {
        return false;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        return false;
    }

    @Override
    public SpawnGroupData finalizeSpawn(@NotNull ServerLevelAccessor world, @NotNull DifficultyInstance difficulty, @NotNull MobSpawnType reason, @Nullable SpawnGroupData livingdata, @Nullable CompoundTag tag) {
        this.addEffect(new MobEffectInstance(SonaMobEffects.EXPOSURE.get(), life, amplifier, false, false));
        if ((Object) this instanceof ILivingEntityAccessor accessor) {
            accessor.setExposureAmplifier(amplifier);
        }
        return super.finalizeSpawn(world, difficulty, reason, livingdata, tag);
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag compoundTag) {
        super.readAdditionalSaveData(compoundTag);
        soundOwner = compoundTag.hasUUID("SoundOwner") ? compoundTag.getUUID("SoundOwner") : null;
        if (compoundTag.contains("Life"))
            this.life = compoundTag.getInt("Life");
        if (compoundTag.contains("Amplifier"))
            this.amplifier = compoundTag.getInt("Amplifier");
        if ((Object) this instanceof ILivingEntityAccessor accessor) {
            accessor.setExposureAmplifier(this.amplifier);
        }
    }

    @Override
    public void addAdditionalSaveData(@NotNull CompoundTag compoundTag) {
        super.addAdditionalSaveData(compoundTag);
        if (soundOwner != null) compoundTag.putUUID("SoundOwner", soundOwner);
        compoundTag.putInt("Life", this.life);
        compoundTag.putInt("Amplifier", this.amplifier);
    }

    @Override
    public void baseTick() {
        super.baseTick();
        if ((Object) this instanceof ILivingEntityAccessor accessor) {
            accessor.setExposureAmplifier(this.amplifier);
        }
        if (!level().isClientSide() && CommonConfig.EXPOSURE_INDICATOR.get() && tickCount % 10 == 0) {
            ServerRenderEmitter.emitPositionIndicator(level(), position(), (amplifier + 1) * 16.0D, 14, getUUID(), amplifier, soundOwner);
        }
        if (life % 10 == 0 && !level().getEntitiesOfClass(SoundDecoy.class, getBoundingBox().inflate(8), soundDecoy -> soundDecoy.amplifier >= this.amplifier && soundDecoy != this).isEmpty()) {
            this.discard();
        }
        if (life-- <= 0) {
            this.discard();
        }
    }

    @Override
    public boolean canBreatheUnderwater() {
        return true;
    }

    @Override
    public boolean checkSpawnObstruction(LevelReader world) {
        return world.isUnobstructed(this);
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(@NotNull Entity entityIn) {
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    protected void checkFallDamage(double y, boolean onGroundIn, @NotNull BlockState state, @NotNull BlockPos pos) {
    }

    @Override
    public void setNoGravity(boolean ignored) {
        super.setNoGravity(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        AttributeSupplier.Builder builder = Mob.createMobAttributes();
        builder = builder.add(Attributes.MOVEMENT_SPEED, 0.0);
        builder = builder.add(Attributes.MAX_HEALTH, 4);
        builder = builder.add(Attributes.ARMOR, 0);
        builder = builder.add(Attributes.ATTACK_DAMAGE, 0);
        builder = builder.add(Attributes.FOLLOW_RANGE, 0);
        return builder;
    }


}
