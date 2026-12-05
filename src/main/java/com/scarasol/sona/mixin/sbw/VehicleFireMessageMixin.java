package com.scarasol.sona.mixin.sbw;


import com.atsuishio.superbwarfare.network.message.send.VehicleFireMessage;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.manager.SoundManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * @author Scarasol
 */
@Mixin(value = VehicleFireMessage.class, remap = false)
public abstract class VehicleFireMessageMixin {

    @Inject(
            method = "handler(Ljava/util/function/Supplier;)V",
            at = {
                    @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;vehicleShoot(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/UUID;Lnet/minecraft/world/phys/Vec3;)V"),
                    @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;vehicleShoot(Lnet/minecraft/world/entity/LivingEntity;Ljava/lang/String;Ljava/util/UUID;Lnet/minecraft/world/phys/Vec3;)V")
            }
    )
    private void onHandler(Supplier<NetworkEvent.Context> context, CallbackInfo ci) {
        if (CommonConfig.GUN_SOUND_ATTRACT.get()) {
            ServerPlayer player = context.get().getSender();
            if (player != null) {
                SoundManager.addSoundEffect(player, 40, CommonConfig.FIRE_EXPOSURE.get() - 1);
            }
        }
    }
}
