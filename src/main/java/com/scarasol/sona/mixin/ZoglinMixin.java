package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.init.SonaMobEffects;
import com.scarasol.sona.util.CamouflageScore;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.hoglin.HoglinBase;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Zoglin.class)
public abstract class ZoglinMixin extends Monster implements Enemy, HoglinBase {
    protected ZoglinMixin(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
    }

    @WrapOperation(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/damagesource/DamageSource;getEntity()Lnet/minecraft/world/entity/Entity;"))
    private Entity warpLastHurtMob(DamageSource instance, Operation<Entity> operation) {
        if (instance.getEntity() instanceof LivingEntity livingEntity && instance.isIndirect()) {
            double score = CamouflageScore.getEffectiveScore((Zoglin) (Object) this, livingEntity);
            if (score > 0) {
                double distance = this.position().distanceTo(livingEntity.position());
                if (livingEntity.hasEffect(SonaMobEffects.EXPOSURE.get())) {
                    double exposureRange = this.getAttributeValue(Attributes.FOLLOW_RANGE) * 0.3 * (livingEntity.getEffect(SonaMobEffects.EXPOSURE.get()).getAmplifier() + 1);
                    if (exposureRange > distance)
                        return operation.call(instance);
                }
                double range = this.getAttributeValue(Attributes.FOLLOW_RANGE) * CamouflageScore.rangeMultiplier(score);
                if (distance > range) {
                    return null;
                }
            }

        }
        return operation.call(instance);
    }
}
