package com.scarasol.sona.stealth;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.init.SonaMobEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.EnumSet;
import java.util.UUID;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public class CamouflageDetectionTests {
    @GameTest(template = "rot_empty", timeoutTicks = 120)
    public static void enhancedCamouflageDelaysAcquisition(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        BlockPos origin = test.absolutePos(BlockPos.ZERO).above(15);
        Zombie zombie = EntityType.ZOMBIE.create(level);
        zombie.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
        zombie.setYHeadRot(0);
        zombie.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(16);
        FakePlayer player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CamoDetectionTest"));
        player.setPos(zombie.getX(), zombie.getY(), zombie.getZ() - 6);
        TargetingConditions condition = TargetingConditions.forCombat().range(16);

        withSettings(true, false, () -> {
            test.assertTrue(!CamouflageDetection.warningsEnabled(player) && condition.test(zombie, player),
                    "Zero score should hide warnings and leave first acquisition unchanged");
            player.addEffect(new MobEffectInstance(SonaMobEffects.CAMOUFLAGE.get(), 400));
            player.addEffect(new MobEffectInstance(SonaMobEffects.EXPOSURE.get(), 400));
            test.assertTrue(!CamouflageDetection.warningsEnabled(player) && condition.test(zombie, player),
                    "Exposure should hide warnings and bypass the delay");
            player.removeEffect(SonaMobEffects.EXPOSURE.get());
            test.assertTrue(CamouflageDetection.warningsEnabled(player), "Camouflage should enable warnings");
            zombie.setYHeadRot(180);
            test.assertTrue(condition.test(zombie, player), "Frontal detection should remain immediate");
            zombie.setYHeadRot(0);
            test.assertTrue(!condition.test(zombie, player)
                            && CamouflageDetection.warningProgress(zombie, player) == DetectionWarning.NOTICING,
                    "The blind-spot warning should start empty and acquisition should be blocked");
        });
        test.assertTrue(CamouflageDetection.isInView(0, Math.sin(Math.toRadians(74)), Math.cos(Math.toRadians(74)))
                        && !CamouflageDetection.isInView(0, Math.sin(Math.toRadians(76)), Math.cos(Math.toRadians(76))),
                "The horizontal field of view should span 150 degrees");

        test.runAfterDelay(30, () -> withSettings(true, false, () -> {
            int progress = CamouflageDetection.warningProgress(zombie, player);
            test.assertTrue(progress == DetectionWarning.NOTICING + DetectionWarning.MAX_NOTICING_PROGRESS / 2
                            && !condition.test(zombie, player),
                    "At 1.5 seconds the warning should be half full and acquisition still blocked");
            BlockPos wall = origin.north(3).above();
            level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            zombie.getSensing().tick();
            CamouflageDetection.tick(player);
            test.assertTrue(CamouflageDetection.warningProgress(zombie, player) == -1, "The wall should hide the warning");
            level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            zombie.getSensing().tick();
            test.assertTrue(!condition.test(zombie, player)
                            && CamouflageDetection.warningProgress(zombie, player) == DetectionWarning.NOTICING,
                    "Regaining line of sight should start a fresh delay");
        }));
        test.runAfterDelay(89, () -> withSettings(true, false, () -> {
            test.assertTrue(!condition.test(zombie, player), "The delay should still block detection on tick 59");
            double previousSeconds = CommonConfig.BLIND_SPOT_DETECTION_SECONDS.get();
            try {
                CommonConfig.BLIND_SPOT_DETECTION_SECONDS.set(2.5);
                test.assertTrue(condition.test(zombie, player), "Configured notice time should control acquisition");
            } finally {
                CommonConfig.BLIND_SPOT_DETECTION_SECONDS.set(previousSeconds);
            }
        }));
        test.runAfterDelay(90, () -> {
            withSettings(true, false, () -> {
                test.assertTrue(condition.test(zombie, player) && zombie.getTarget() == null,
                        "A full delay should allow the AI to target the player");
                zombie.setTarget(player);
                test.assertTrue(condition.test(zombie, player) && zombie.getTarget() == player,
                        "An actual target lock should bypass the acquisition delay");
                player.addEffect(new MobEffectInstance(SonaMobEffects.EXPOSURE.get(), 400));
            });
            withSettings(true, true, () -> test.assertTrue(CamouflageDetection.warningsEnabled(player),
                    "Always-on warnings should remain available under Exposure"));
            test.succeed();
        });
    }

    @GameTest(template = "rot_empty", timeoutTicks = 200)
    public static void competingTargetsRespectGoalPriority(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        BlockPos origin = test.absolutePos(BlockPos.ZERO).above(15);
        Zombie zombie = EntityType.ZOMBIE.create(level);
        Cow otherTarget = EntityType.COW.create(level);
        Cow replacement = EntityType.COW.create(level);
        zombie.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
        zombie.setYRot(0);
        zombie.setYHeadRot(0);
        zombie.setNoGravity(true);
        zombie.setPersistenceRequired();
        zombie.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(16);
        zombie.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        otherTarget.setPos(zombie.getX(), zombie.getY(), zombie.getZ() + 4);
        replacement.setPos(zombie.getX() + 2, zombie.getY(), zombie.getZ() + 4);
        test.assertTrue(level.addFreshEntity(zombie), "Could not spawn the observer");
        zombie.goalSelector.removeAllGoals(goal -> true);
        zombie.targetSelector.removeAllGoals(goal -> true);

        FakePlayer player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CamoPriorityTest"));
        player.setPos(zombie.getX(), zombie.getY(), zombie.getZ() - 6);
        player.addEffect(new MobEffectInstance(SonaMobEffects.CAMOUFLAGE.get(), 400));
        TargetingConditions conditions = TargetingConditions.forCombat().range(16);
        GoalSelector selector = new GoalSelector(level::getProfiler);
        Goal otherGoal = new Goal() {
            @Override
            public boolean canUse() {
                return true;
            }

            @Override
            public void start() {
                zombie.setTarget(otherTarget);
            }
        };
        otherGoal.setFlags(EnumSet.of(Goal.Flag.TARGET));
        Goal playerGoal = new Goal() {
            @Override
            public boolean canUse() {
                return conditions.test(zombie, player);
            }

            @Override
            public void start() {
                zombie.setTarget(player);
            }
        };
        playerGoal.setFlags(EnumSet.of(Goal.Flag.TARGET));
        selector.addGoal(1, otherGoal);
        selector.addGoal(2, playerGoal);
        withSettings(true, false, () -> {
            selector.tick();
            test.assertTrue(zombie.getTarget() == otherTarget
                            && markerState(player, zombie) == DetectionWarning.MAX_PROGRESS,
                    "A higher-priority target should leave a full yellow warning");
        });

        test.runAfterDelay(65, () -> withSettings(true, false, () -> {
            selector.tick();
            test.assertTrue(zombie.getTarget() == otherTarget
                            && markerState(player, zombie) == DetectionWarning.MAX_PROGRESS,
                    "An unavailable player goal must not accumulate notice time");

            selector.removeGoal(otherGoal);
            selector.removeGoal(playerGoal);
            selector.addGoal(3, otherGoal);
            selector.tick();
            selector.addGoal(2, playerGoal);
            selector.tick();
            test.assertTrue(zombie.getTarget() == otherTarget
                            && markerState(player, zombie) == DetectionWarning.NOTICING,
                    "An actual higher-priority player acquisition attempt should start the delay");
        }));
        test.runAfterDelay(95, () -> withSettings(true, false, () -> {
            selector.tick();
            test.assertTrue(zombie.getTarget() == otherTarget
                            && markerState(player, zombie) == DetectionWarning.NOTICING + DetectionWarning.MAX_NOTICING_PROGRESS / 2,
                    "The lower-priority target must remain selected during notice");

            zombie.setTarget(replacement);
            CamouflageDetection.tick(player);
            test.assertTrue(markerState(player, zombie) == DetectionWarning.MAX_PROGRESS,
                    "An intervening target change must discard the old notice");
            selector.tick();
            test.assertTrue(zombie.getTarget() == replacement
                            && markerState(player, zombie) == DetectionWarning.NOTICING,
                    "A new acquisition attempt must start a fresh delay");
        }));
        test.runAfterDelay(155, () -> withSettings(true, false, () -> {
            selector.tick();
            test.assertTrue(zombie.getTarget() == player
                            && markerState(player, zombie) == DetectionWarning.LOCKED,
                    "A completed notice should allow the original goal selector to switch targets");
            CamouflageDetection.tick(player);
            test.assertTrue(CamouflageDetection.warningProgress(zombie, player) == -1,
                    "A real target lock should clear pending notice");
            zombie.discard();
            test.succeed();
        }));
    }

    private static int markerState(FakePlayer player, Zombie zombie) {
        return DetectionWarning.collect(player).stream()
                .filter(marker -> marker.entityId() == zombie.getId())
                .mapToInt(DetectionWarning.Marker::state)
                .findFirst().orElse(-1);
    }

    private static void withSettings(boolean enhanced, boolean alwaysWarn, Runnable check) {
        boolean previousEnhanced = CommonConfig.ENHANCED_CAMOUFLAGE.get();
        boolean previousAlwaysWarn = CommonConfig.ALWAYS_SHOW_DETECTION_WARNING.get();
        double previousSeconds = CommonConfig.BLIND_SPOT_DETECTION_SECONDS.get();
        CommonConfig.ENHANCED_CAMOUFLAGE.set(enhanced);
        CommonConfig.ALWAYS_SHOW_DETECTION_WARNING.set(alwaysWarn);
        CommonConfig.BLIND_SPOT_DETECTION_SECONDS.set(3.0);
        try {
            check.run();
        } finally {
            CommonConfig.ENHANCED_CAMOUFLAGE.set(previousEnhanced);
            CommonConfig.ALWAYS_SHOW_DETECTION_WARNING.set(previousAlwaysWarn);
            CommonConfig.BLIND_SPOT_DETECTION_SECONDS.set(previousSeconds);
        }
    }
}
