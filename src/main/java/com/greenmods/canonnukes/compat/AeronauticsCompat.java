package com.greenmods.canonnukes.compat;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.Config;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * Optional integration with Create Aeronautics.
 *
 * <p>Aeronautics ships are Sable sub-levels simulated by the Sable physics engine, so the whole
 * integration goes through Sable's public API: every sub-level close enough to the blast has its
 * hull inside the fireball carved out and is thrown sideways with a controlled glide. The Sable
 * classes are only touched from {@link SableImpulse}, which is never loaded unless Sable is
 * installed.</p>
 */
public final class AeronauticsCompat {

    public static final String SABLE_MOD_ID = "sable";
    public static final String AERONAUTICS_MOD_ID = "aeronautics";

    private static boolean sableChecked;
    private static boolean sableLoaded;

    private AeronauticsCompat() {
    }

    public static boolean isAeronauticsLoaded() {
        return ModList.get().isLoaded(AERONAUTICS_MOD_ID);
    }

    public static boolean isSableLoaded() {
        if (!sableChecked) {
            sableLoaded = ModList.get().isLoaded(SABLE_MOD_ID);
            sableChecked = true;
        }
        return sableLoaded;
    }

    /**
     * Pushes every Sable ship / contraption near the blast away from it.
     *
     * @return the amount of ships that received an impulse
     */
    public static int pushShipsAway(ServerLevel level, double x, double y, double z, float radius) {
        if (!Config.PUSH_SHIPS.get() || !isSableLoaded()) {
            return 0;
        }

        try {
            return SableImpulse.pushShipsAway(level, x, y, z, radius, Config.SHIP_IMPULSE.get());
        } catch (Throwable t) {
            // A broken or incompatible Sable build must never break the explosion itself
            CanonNukes.LOGGER.warn("Sable ship impulse integration failed, the blast was not pushed to ships", t);
            return 0;
        }
    }

    /**
     * Called during common setup: registers our Sable ticket type before any world is read, so
     * tickets saved by an interrupted glide are recognised instead of logged as unknown.
     */
    public static void init() {
        if (!isSableLoaded()) {
            return;
        }

        try {
            SableImpulse.init();
        } catch (Throwable t) {
            CanonNukes.LOGGER.warn("Failed to register the Sable glide ticket type", t);
        }
    }

    /** Forgets all glides in progress, called when the server stops so nothing leaks between worlds. */
    public static void reset() {
        if (!isSableLoaded()) {
            return;
        }

        try {
            SableImpulse.reset();
        } catch (Throwable t) {
            CanonNukes.LOGGER.warn("Failed to reset Sable ship glides", t);
        }
    }

    /** Drops force-load tickets left over from a previous run so no ship stays loaded forever. */
    public static void cleanupStaleTickets(MinecraftServer server) {
        if (!isSableLoaded()) {
            return;
        }

        try {
            SableImpulse.cleanupStaleTickets(server);
        } catch (Throwable t) {
            CanonNukes.LOGGER.warn("Failed to clean up stale Sable ship tickets", t);
        }
    }
}
