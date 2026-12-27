package com.greenmods.canonnukes.client;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.network.ShakePayload;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Registers the handlers of the packets this mod sends to clients. Kept in a client-only class so
 * the dedicated server never loads client code.
 */
@EventBusSubscriber(modid = CanonNukes.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientPayloadRegistration {

    private ClientPayloadRegistration() {
    }

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(ShakePayload.TYPE, ShakePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> ClientShakeHandler.shake(payload.intensity(), payload.duration())));
    }
}
