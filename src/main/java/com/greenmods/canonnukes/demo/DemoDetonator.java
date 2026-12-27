package com.greenmods.canonnukes.demo;

import com.greenmods.canonnukes.Config;
import com.greenmods.canonnukes.util.TickScheduler;
import com.greenmods.canonnukes.world.explosion.NukeExplosion;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

/**
 * The demo nuclear shell: right-click it anywhere and after a short, visible countdown a full
 * nuclear blast goes off at the aimed spot. No cannon and no fuse item needed, which makes it
 * easy to show off the explosion.
 */
public final class DemoDetonator {

    /** Only one demo shell can be armed at a time. */
    private static boolean armed;
    private static int armedUntilTick;

    /** How often the arming beam and the marker ring are refreshed, in ticks. */
    private static final int MARKER_INTERVAL = 3;

    private DemoDetonator() {
    }

    public static boolean isArmed(ServerLevel level) {
        return armed && level.getServer().getTickCount() < armedUntilTick;
    }

    public static void reset() {
        armed = false;
        armedUntilTick = 0;
    }

    /**
     * Arms a demo shell that detonates at the given position after the configured fuse.
     *
     * @return {@code false} when another demo shell is already counting down
     */
    public static boolean arm(ServerLevel level, Vec3 target, @Nullable Entity source) {
        if (isArmed(level)) {
            if (source instanceof ServerPlayer player) {
                player.displayClientMessage(
                        Component.translatable("message.canonnukes.demo_shell.already_armed")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            return false;
        }

        int fuse = Math.max(20, Config.DEMO_FUSE_TICKS.get());
        float radius = Config.DEMO_BLAST_RADIUS.get().floatValue();

        armed = true;
        armedUntilTick = level.getServer().getTickCount() + fuse;

        announce(level, Component.translatable("message.canonnukes.demo_shell.armed",
                        String.format("%.0f %.0f %.0f", target.x, target.y, target.z),
                        String.format("%.1f", fuse / 20.0F))
                .withStyle(ChatFormatting.GOLD));

        level.playSound(null, target.x, target.y, target.z,
                SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 4.0F, 0.8F);

        // Rising marker beam and a ping that gets faster and higher towards the detonation
        for (int elapsed = 0; elapsed < fuse; elapsed += MARKER_INTERVAL) {
            final int remaining = fuse - elapsed;
            final boolean ping = elapsed % 10 < MARKER_INTERVAL;

            TickScheduler.schedule(level.getServer(), elapsed + 1, () -> {
                spawnMarker(level, target, radius);

                if (ping) {
                    float progress = 1.0F - remaining / (float) fuse;
                    level.playSound(null, target.x, target.y, target.z,
                            SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS,
                            4.0F, 0.7F + progress * 1.3F);
                }
            });
        }

        TickScheduler.schedule(level.getServer(), fuse, () -> detonate(level, target, source, radius));
        return true;
    }

    private static void spawnMarker(ServerLevel level, Vec3 target, float radius) {
        // Thin vertical beacon so the spot is visible from far away
        for (ServerPlayer player : level.players()) {
            level.sendParticles(player, ParticleTypes.END_ROD, true,
                    target.x, target.y + 24.0, target.z, 36, 0.04, 24.0, 0.04, 0.0);
        }

        // Ring on the ground showing the danger zone, it pulses with every marker tick
        int points = Math.max(16, Math.min(64, Math.round(radius)));
        for (int i = 0; i < points; i++) {
            double angle = (i / (double) points) * Math.PI * 2.0;
            double px = target.x + Math.cos(angle) * radius;
            double pz = target.z + Math.sin(angle) * radius;
            int groundY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.floor(px), (int) Math.floor(pz));
            double py = Math.max(groundY + 0.3, target.y + 0.3);

            for (ServerPlayer player : level.players()) {
                level.sendParticles(player, ParticleTypes.SOUL_FIRE_FLAME, true, px, py, pz, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }
    }

    private static void detonate(ServerLevel level, Vec3 target, @Nullable Entity source, float radius) {
        armed = false;

        announce(level, Component.translatable("message.canonnukes.demo_shell.detonated")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));

        NukeExplosion nuke = new NukeExplosion(
                level,
                source,
                null,
                null,
                target.x, target.y, target.z,
                radius,
                true,
                Explosion.BlockInteraction.DESTROY
        );

        nuke.explode();
        nuke.finalizeExplosion(true);
    }

    private static void announce(ServerLevel level, Component message) {
        for (ServerPlayer player : level.players()) {
            player.displayClientMessage(message, false);
        }
    }
}
