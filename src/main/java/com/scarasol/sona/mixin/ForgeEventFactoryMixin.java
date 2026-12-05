package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ForgeEventFactory.class, remap = false)
public abstract class ForgeEventFactoryMixin {
    @WrapOperation(method = {"onPlayerPreTick", "onPlayerPostTick"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z"))
    private static boolean sona$observeListener(IEventBus bus, Event event, Operation<Boolean> original) {
        if (!(event instanceof TickEvent.PlayerTickEvent tick) || !(tick.player instanceof ServerPlayer player)) {
            return original.call(bus, event);
        }
        return bus.post(event, (listener, dispatched) ->
                RotTransactions.runAutomation(player, () -> listener.invoke(dispatched)));
    }
}
