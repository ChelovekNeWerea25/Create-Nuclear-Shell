package com.greenmods.canonnukes.util;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.compat.AeronauticsCompat;
import com.greenmods.canonnukes.demo.DemoDetonator;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = CanonNukes.MODID)
public class TickHandler {

    private TickHandler() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        TickScheduler.runPendingTasks(event.getServer());
        // No-op unless a glide ticket from an interrupted session is still saved in the world
        AeronauticsCompat.cleanupStaleTickets(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TickScheduler.clear();
        DemoDetonator.reset();
        AeronauticsCompat.reset();
    }
}
