package com.scarasol.sona.mixin;

import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = NetworkEvent.Context.class, remap = false)
public abstract class NetworkContextMixin {
    @Shadow public abstract ServerPlayer getSender();

    @ModifyVariable(method = "enqueueWork", at = @At("HEAD"), argsOnly = true)
    private Runnable sona$observeTask(Runnable task) {
        return () -> {
            ServerPlayer sender = getSender();
            if (sender == null) task.run();
            else RotTransactions.runMenu(sender, sender.containerMenu, task);
        };
    }
}
