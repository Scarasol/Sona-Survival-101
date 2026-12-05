package com.scarasol.sona.event;

import com.scarasol.sona.network.DetectionWarningPacket;
import com.scarasol.sona.network.NetworkHandler;
import com.scarasol.sona.stealth.DetectionWarning;
import com.scarasol.sona.util.CamouflageScore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

@Mod.EventBusSubscriber
public class DetectionWarningEvents {
    private static final Map<ServerPlayer, DetectionWarningPacket> LAST_WARNINGS = new WeakHashMap<>();

    @SubscribeEvent
    public static void updateWarnings(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || (player.tickCount + player.getId()) % 4 != 0) return;
        var markers = player.isSpectator() || player.isCreative() || !player.isAlive()
                ? List.<DetectionWarning.Marker>of()
                : DetectionWarning.collect(player, mob -> canAcquire(mob, player),
                mob -> CamouflageScore.detectionRange(mob, player));
        var packet = new DetectionWarningPacket(player.level().dimension().location(), markers);
        var previous = LAST_WARNINGS.put(player, packet);
        if (!packet.equals(previous)) NetworkHandler.PACKET_HANDLER.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private static boolean canAcquire(Mob mob, ServerPlayer player) {
        return mob instanceof Enemy && !(mob instanceof NeutralMob) && !mob.isNoAi()
                && (mob.getTarget() == null || !mob.getTarget().isAlive())
                && mob.canAttack(player) && mob.canAttackType(player.getType()) && !mob.isAlliedTo(player)
                && !SonaEventHooks.shouldCheckNeutrality(mob, player)
                && CamouflageScore.canAcquire(mob, player);
    }
}
