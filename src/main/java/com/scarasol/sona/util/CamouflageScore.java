package com.scarasol.sona.util;

import com.scarasol.sona.init.SonaMobEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;

public final class CamouflageScore {
    private static final Map<ResourceLocation, ToDoubleFunction<LivingEntity>> PROVIDERS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ToDoubleBiFunction<Mob, LivingEntity>> CONTEXTUAL_PROVIDERS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, BiPredicate<Mob, LivingEntity>> ACQUISITION_FILTERS = new ConcurrentHashMap<>();

    private CamouflageScore() {}

    public static void register(ResourceLocation id, ToDoubleFunction<LivingEntity> provider) {
        PROVIDERS.put(id, provider);
    }

    public static void registerForMob(ResourceLocation id, ToDoubleBiFunction<Mob, LivingEntity> provider) {
        CONTEXTUAL_PROVIDERS.put(id, provider);
    }

    public static void registerAcquisitionFilter(ResourceLocation id, BiPredicate<Mob, LivingEntity> filter) {
        ACQUISITION_FILTERS.put(id, filter);
    }

    public static boolean canAcquire(Mob mob, LivingEntity target) {
        return ACQUISITION_FILTERS.values().stream().allMatch(filter -> filter.test(mob, target));
    }

    public static double getEntityScore(LivingEntity entity) {
        double score = 0;
        for (var provider : PROVIDERS.values()) {
            double value = provider.applyAsDouble(entity);
            if (Double.isFinite(value)) score = Math.max(score, value);
        }
        return score;
    }

    public static double getEntityScore(Mob observer, LivingEntity target) {
        double score = getEntityScore(target);
        for (ToDoubleBiFunction<Mob, LivingEntity> provider : CONTEXTUAL_PROVIDERS.values()) {
            double value = provider.applyAsDouble(observer, target);
            if (Double.isFinite(value)) score = Math.max(score, value);
        }
        return score;
    }

    public static double getEffectiveScore(LivingEntity entity) {
        MobEffectInstance effect = entity.getEffect(SonaMobEffects.CAMOUFLAGE.get());
        double potionScore = effect == null ? 0 : 28.0 * (effect.getAmplifier() + 1.0);
        return Math.max(getEntityScore(entity), potionScore);
    }

    public static double getEffectiveScore(Mob observer, LivingEntity target) {
        MobEffectInstance effect = target.getEffect(SonaMobEffects.CAMOUFLAGE.get());
        double potionScore = effect == null ? 0 : 28.0 * (effect.getAmplifier() + 1.0);
        return Math.max(getEntityScore(observer, target), potionScore);
    }

    public static double rangeMultiplier(double score) {
        return Math.pow(2, -Math.max(0, score) / 28.0);
    }

    public static double camouflageRange(Mob mob, LivingEntity target) {
        return mob.getAttributeValue(Attributes.FOLLOW_RANGE) * rangeMultiplier(getEffectiveScore(mob, target));
    }

    public static double detectionRange(Mob mob, LivingEntity target) {
        double range = camouflageRange(mob, target);
        var exposure = target.getEffect(SonaMobEffects.EXPOSURE.get());
        if (exposure != null) {
            range = Math.max(range, mob.getAttributeValue(Attributes.FOLLOW_RANGE) * 0.3 * (exposure.getAmplifier() + 1));
        }
        return range;
    }
}
