package com.greenmods.canonnukes.world.explosion;

import java.util.ArrayList;
import java.util.List;

import com.greenmods.canonnukes.Config;
import com.greenmods.canonnukes.compat.AeronauticsCompat;
import com.greenmods.canonnukes.network.ShakePayload;
import com.greenmods.canonnukes.util.TickScheduler;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import org.jetbrains.annotations.Nullable;

public class NukeExplosion extends Explosion {

    /**
     * Upper limit for the radius of the destroyed area. Keeps the amount of affected blocks
     * (and therefore the tick time) within reasonable bounds, even for huge blast radii.
     */
    public static final float MAX_DESTRUCTION_RADIUS = 64F;

    /** Upper limit for the radius in which entities are damaged. */
    public static final float MAX_EFFECT_RADIUS = 160F;

    private final Level level;
    private final double x;
    private final double y;
    private final double z;
    private final float radius;
    private final boolean fire;
    private final DamageSource damageSource;

    private final List<BlockPos> sortedBlocks = new ArrayList<>();

    public NukeExplosion(Level level,
                         @Nullable Entity source,
                         @Nullable DamageSource damageSource,
                         @Nullable ExplosionDamageCalculator damageCalculator,
                         double x, double y, double z,
                         float radius,
                         boolean fire,
                         BlockInteraction blockInteraction) {
        super(level,
                source,
                damageSource,
                damageCalculator,
                x, y, z,
                radius,
                fire,
                blockInteraction,
                ParticleTypes.EXPLOSION,
                ParticleTypes.EXPLOSION_EMITTER,
                SoundEvents.GENERIC_EXPLODE);

        this.level = level;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.fire = fire;
        this.damageSource = damageSource != null
                ? damageSource
                : Explosion.getDefaultDamageSource(level, source);
    }

    public NukeExplosion(Level level,
                         @Nullable Entity source,
                         double x, double y, double z,
                         float radius,
                         boolean fire,
                         BlockInteraction blockInteraction) {
        this(level, source, null, null, x, y, z, radius, fire, blockInteraction);
    }

    @Override
    public void explode() {
        collectDestroyedBlocks();
        damageEntities();
    }

    /**
     * Gathers every block that is going to be destroyed and sorts it by distance, so the crater
     * can be dug from the centre outwards.
     */
    private void collectDestroyedBlocks() {
        if (!this.interactsWithBlocks() || !Config.DESTROY_BLOCKS.get()) {
            return;
        }

        float destructionRadius = Math.min(this.radius, MAX_DESTRUCTION_RADIUS);
        int r = Math.round(destructionRadius);
        float radiusSq = destructionRadius * destructionRadius;
        BlockPos center = BlockPos.containing(this.x, this.y, this.z);

        List<BlockPos> blocks = new ArrayList<>();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    double distSq = dx * dx + dy * dy + dz * dz;

                    if (distSq > radiusSq) continue;

                    double dist = Math.sqrt(distSq);
                    double edgeFactor = dist / destructionRadius;

                    double noise = (this.level.random.nextDouble() - 0.5) * 0.35;
                    double effectiveRadius = destructionRadius * (1.0 + noise * edgeFactor);

                    if (dist > effectiveRadius) continue;

                    BlockPos pos = center.offset(dx, dy, dz);
                    if (!this.level.isInWorldBounds(pos)) continue;

                    if (!isDestructible(this.level.getBlockState(pos))) continue;

                    blocks.add(pos);
                }
            }
        }

        blocks.sort((a, b) -> {
            double da = a.distToCenterSqr(this.x, this.y, this.z);
            double db = b.distToCenterSqr(this.x, this.y, this.z);
            return Double.compare(da, db);
        });

        this.sortedBlocks.addAll(blocks);
        this.getToBlow().addAll(blocks);
    }

    /**
     * Blocks that should survive a nuclear blast.
     */
    private static boolean isDestructible(BlockState state) {
        if (state.isAir()) return false;
        if (!state.getFluidState().isEmpty()) return false;

        Block block = state.getBlock();

        return block != Blocks.BEDROCK
                && block != Blocks.BARRIER
                && block != Blocks.END_PORTAL_FRAME
                && block != Blocks.END_PORTAL
                && block != Blocks.NETHER_PORTAL
                && block != Blocks.LIGHT;
    }

    /**
     * Damages, throws and irradiates every entity within the blast.
     */
    private void damageEntities() {
        float effectRadius = Math.min(this.radius * 2.5F, MAX_EFFECT_RADIUS);
        float effectRadiusSq = effectRadius * effectRadius;

        AABB box = new AABB(
                this.x - effectRadius, this.y - effectRadius, this.z - effectRadius,
                this.x + effectRadius, this.y + effectRadius, this.z + effectRadius
        );

        List<Entity> entities = this.level.getEntities(this.getDirectSourceEntity(), box);
        Vec3 centerVec = new Vec3(this.x, this.y, this.z);
        double damageMultiplier = Config.DAMAGE_MULTIPLIER.get();
        int radiationDuration = Config.RADIATION.get() ? Config.RADIATION_DURATION.get() : 0;

        for (Entity entity : entities) {
            if (entity.ignoreExplosion(this)) continue;

            double distSq = entity.distanceToSqr(centerVec);
            if (distSq > effectRadiusSq) continue;

            double dist = Math.sqrt(distSq);
            if (dist < 0.001) dist = 0.001;

            double dirX = (entity.getX() - this.x) / dist;
            double dirY = (entity.getEyeY() - this.y) / dist;
            double dirZ = (entity.getZ() - this.z) / dist;

            double factor = Math.max(0.0, 1.0 - (dist / effectRadius));

            float damage = (float) ((factor * factor * 180.0F + 25.0F) * damageMultiplier);
            entity.hurt(this.damageSource, damage);

            double pushForce = factor * 6.8D;
            Vec3 impulse = new Vec3(
                    dirX * pushForce,
                    (dirY * pushForce) + 1.2D,
                    dirZ * pushForce
            );
            entity.setDeltaMovement(entity.getDeltaMovement().add(impulse));

            if (entity instanceof Player player) {
                if (!player.isSpectator() && (!player.isCreative() || !player.getAbilities().flying)) {
                    this.getHitPlayers().put(player, impulse);
                }
            }

            if (entity instanceof LivingEntity living && radiationDuration > 0) {
                living.addEffect(new MobEffectInstance(MobEffects.WITHER, radiationDuration, 5));
                living.addEffect(new MobEffectInstance(MobEffects.POISON, radiationDuration / 2, 2));
                living.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, radiationDuration * 3 / 8, 0));
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, radiationDuration / 2, 3));
                living.addEffect(new MobEffectInstance(MobEffects.CONFUSION, radiationDuration * 5 / 16, 1));

                if (this.fire) {
                    living.setRemainingFireTicks((int) (factor * 20 + 5) * 20);
                }
            }
        }
    }

    @Override
    public void finalizeExplosion(boolean spawnParticles) {
        if (!(this.level instanceof ServerLevel serverLevel)) return;

        serverLevel.playSound(null, this.x, this.y, this.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 18.0F, 0.42F);
        serverLevel.playSound(null, this.x, this.y, this.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 13.0F, 0.7F);
        serverLevel.playSound(null, this.x, this.y, this.z,
                SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 15.0F, 0.32F);
        serverLevel.playSound(null, this.x, this.y, this.z,
                SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 9.0F, 0.38F);

        if (Config.MUSHROOM_CLOUD.get()) {
            spawnMushroomCloud(serverLevel);
        }

        spawnShockwave(serverLevel);
        progressiveBlockRemoval(serverLevel);

        if (Config.SCREEN_SHAKE.get()) {
            shakeScreen(serverLevel);
        }

        // Create Aeronautics ships are Sable sub-levels, they get pushed away from the blast
        AeronauticsCompat.pushShipsAway(serverLevel, this.x, this.y, this.z, this.radius);
    }

    /**
     * Expanding shockwave: a bright flash, then rings of dust and sparks racing outwards over
     * the ground, together with a low rolling boom that travels with the front.
     */
    private void spawnShockwave(ServerLevel level) {
        final double cx = this.x;
        final double cy = this.y;
        final double cz = this.z;
        final float r = this.radius;

        level.playSound(null, cx, cy, cz, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 24.0F, 0.3F);
        level.playSound(null, cx, cy, cz, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 12.0F, 0.35F);
        sendCloudParticles(level, ParticleTypes.FLASH, cx, cy + 1.0, cz, 6, 0, 0, 0, 0);

        final int rings = 10;
        final int interval = 2;
        final double maxRadius = Math.max(26.0, r * 3.4);

        for (int ring = 0; ring < rings; ring++) {
            final int currentRing = ring;

            TickScheduler.schedule(level.getServer(), ring * interval + 1, () -> {
                double progress = (currentRing + 1) / (double) rings;
                double ringRadius = maxRadius * progress;
                int points = (int) Math.min(110, Math.max(24, ringRadius * 1.1));
                double offset = currentRing * 0.13;

                for (int i = 0; i < points; i++) {
                    double angle = (i / (double) points) * Math.PI * 2.0 + offset;
                    double px = cx + Math.cos(angle) * ringRadius;
                    double pz = cz + Math.sin(angle) * ringRadius;
                    int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            (int) Math.floor(px), (int) Math.floor(pz));
                    double py = Math.max(groundY + 0.25, cy + 0.25);

                    sendCloudParticles(level, ParticleTypes.CLOUD, px, py, pz, 3, 0.35, 0.12, 0.35, 0.012);

                    if (currentRing <= 5) {
                        sendCloudParticles(level, ParticleTypes.SOUL_FIRE_FLAME, px, py + 0.2, pz, 1, 0.04, 0.04, 0.04, 0.0);
                    } else if (currentRing % 2 == 0) {
                        sendCloudParticles(level, ParticleTypes.POOF, px, py, pz, 1, 0.3, 0.1, 0.3, 0.01);
                    }
                }

                // low rolling boom travelling with the front of the shockwave
                if (currentRing % 2 == 1) {
                    level.playSound(null, cx, cy + 1.0, cz, SoundEvents.GENERIC_EXPLODE.value(),
                            SoundSource.BLOCKS, 6.0F + 10.0F * (1.0F - (float) progress), 0.45F + 0.25F * (float) progress);
                }
            });
        }
    }

    /**
     * Shakes the screen of every player that is close enough to the blast. The camera wobble is
     * computed on the client from a {@link ShakePayload}, the server only adds a single knockback
     * shove away from the blast.
     */
    private void shakeScreen(ServerLevel serverLevel) {
        float shakeRadius = this.radius * 4.5F;

        for (ServerPlayer player : serverLevel.players()) {
            double distSq = player.distanceToSqr(this.x, this.y, this.z);
            if (distSq >= shakeRadius * shakeRadius) continue;

            float intensity = (float) (1.0 - Math.sqrt(distSq) / shakeRadius);
            float strength = Math.min(1.0F, 0.35F + intensity);
            int duration = Math.round(16 + 28 * intensity);

            PacketDistributor.sendToPlayer(player, new ShakePayload(strength, duration));

            final float force = intensity;
            TickScheduler.schedule(serverLevel.getServer(), 1, () -> {
                if (!player.isAlive() || player.isSpectator()) return;

                Vec3 away = player.position().subtract(this.x, this.y, this.z);
                if (away.lengthSqr() < 1.0e-4) {
                    away = new Vec3(0.0, 1.0, 0.0);
                }
                Vec3 push = away.normalize().scale(force * 1.6).add(0.0, force * 0.6, 0.0);

                player.setDeltaMovement(player.getDeltaMovement().add(push));
                player.hurtMarked = true;
            });
        }
    }

    /**
     * Removes the collected blocks as fast as the per-tick time budget allows. The budget keeps
     * every tick short (no lag spikes from a big blast), while the blocks being sorted by
     * distance makes the crater still grow from the centre outwards.
     */
    private void progressiveBlockRemoval(ServerLevel level) {
        if (sortedBlocks.isEmpty()) return;

        long budgetNanos = (long) (Config.CRATER_MILLIS_PER_TICK.get() * 1_000_000.0D);
        // The detonation tick already has particles, sound and ship impulses to do
        TickScheduler.schedule(level.getServer(), 1, () -> digCraterStep(level, 0, budgetNanos));
    }

    private void digCraterStep(ServerLevel level, int start, long budgetNanos) {
        int total = sortedBlocks.size();
        long deadline = System.nanoTime() + budgetNanos;
        int i = start;

        while (i < total) {
            BlockPos pos = sortedBlocks.get(i);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            if (this.fire && level.random.nextInt(7) == 0) {
                if (level.getBlockState(pos.below()).isSolidRender(level, pos.below())) {
                    level.setBlockAndUpdate(pos, Blocks.FIRE.defaultBlockState());
                }
            }

            i++;

            // Check the clock every 16 blocks: nanoTime is cheap, but not free
            if ((i & 0xF) == 0 && i < total && System.nanoTime() >= deadline) {
                break;
            }
        }

        if (i < total) {
            final int next = i;
            TickScheduler.schedule(level.getServer(), 1, () -> digCraterStep(level, next, budgetNanos));
        }
    }

    /**
     * Sends particles to every player, no matter how far away they are. The mushroom cloud is
     * over a hundred blocks high, with the default range it would only be visible for the
     * players that are right next to the crater.
     */
    private static void sendCloudParticles(ServerLevel level, ParticleOptions type,
                                           double x, double y, double z, int count,
                                           double xDist, double yDist, double zDist, double speed) {
        for (ServerPlayer player : level.players()) {
            level.sendParticles(player, type, true, x, y, z, count, xDist, yDist, zDist, speed);
        }
    }

    private void spawnMushroomCloud(ServerLevel level) {
        final double cx = this.x;
        final double cy = this.y;
        final double cz = this.z;
        final float r = this.radius;

        final double stemHeight = Math.max(28, r * 3.8);
        final double capRadius  = Math.max(13, r * 2.2);
        final double fireballR  = Math.max(7, r * 1.0);

        level.sendParticles(ParticleTypes.FLASH, cx, cy + 1.8, cz, 12, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy + 2.5, cz,
                22, fireballR * 0.6, fireballR * 0.4, fireballR * 0.6, 0);

        level.sendParticles(ParticleTypes.FLAME, cx, cy + 2.2, cz,
                (int) (450 + r * 30), fireballR, fireballR * 0.75, fireballR, 0.42);

        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy + 2.8, cz,
                (int) (160 + r * 12), fireballR * 0.75, fireballR * 0.45, fireballR * 0.75, 0.18);

        level.sendParticles(ParticleTypes.END_ROD, cx, cy + 3.5, cz,
                (int) (160 + r * 16), fireballR * 1.1, fireballR * 0.65, fireballR * 1.1, 0.28);

        TickScheduler.schedule(level.getServer(), 3, () -> {
            // the stem: a rising column of smoke, every ring is a bit higher and a bit wider
            for (int ring = 1; ring <= 9; ring++) {
                double ringHeight = cy + (stemHeight / 9.0) * ring;
                double ringRadius = fireballR * (0.45 + ring * 0.13);
                int points = 64 + ring * 18;

                for (int i = 0; i < points; i++) {
                    double angle = (i / (double) points) * Math.PI * 2.0;
                    double px = cx + Math.cos(angle) * ringRadius;
                    double pz = cz + Math.sin(angle) * ringRadius;

                    sendCloudParticles(level, ParticleTypes.CLOUD, px, ringHeight, pz, 5, 0.55, 0.4, 0.55, 0.015);
                    sendCloudParticles(level, ParticleTypes.SMOKE, px, ringHeight - 0.3, pz, 4, 0.4, 0.25, 0.4, 0.015);

                    if (ring % 2 == 0) {
                        sendCloudParticles(level, ParticleTypes.LARGE_SMOKE, px, ringHeight + 0.2, pz, 3, 0.45, 0.3, 0.45, 0.015);
                    }
                    if (ring % 3 == 0) {
                        sendCloudParticles(level, ParticleTypes.POOF, px, ringHeight - 0.2, pz, 2, 0.35, 0.2, 0.35, 0.015);
                    }
                }
            }

            level.sendParticles(ParticleTypes.POOF, cx, cy + 1.2, cz, 90, r * 0.9, 2.0, r * 0.9, 0.1);
            level.sendParticles(ParticleTypes.CLOUD, cx, cy + 1.5, cz, 70, r * 0.7, 1.8, r * 0.7, 0.08);
        });

        TickScheduler.schedule(level.getServer(), 9, () -> {
            int steps = (int) (stemHeight / 1.15);

            for (int i = 0; i < steps; i++) {
                double h = i * 1.15;
                double width = 2.1 + i * 0.13;

                sendCloudParticles(level, ParticleTypes.LARGE_SMOKE,
                        cx, cy + h, cz, 28, width, 0.55, width, 0.016);

                sendCloudParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                        cx, cy + h, cz, 18, width * 0.65, 0.4, width * 0.65, 0.012);

                if (i % 2 == 0) {
                    sendCloudParticles(level, ParticleTypes.END_ROD,
                            cx, cy + h, cz, 5, width * 0.35, 0.25, width * 0.35, 0.04);
                }
            }
        });
        TickScheduler.schedule(level.getServer(), 22, () -> {
            double capY = cy + stemHeight;

            sendCloudParticles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    cx, capY, cz, (int) (190 + r * 20), capRadius, 4.5, capRadius, 0.028);

            sendCloudParticles(level, ParticleTypes.CLOUD,
                    cx, capY + 1.2, cz, (int) (120 + r * 14), capRadius * 1.0, 3.5, capRadius * 1.0, 0.022);

            sendCloudParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                    cx, capY, cz, (int) (90 + r * 10), capRadius * 0.5, 2.8, capRadius * 0.5, 0.02);

            int ringPoints = (int) (70 + r * 5);
            for (int i = 0; i < ringPoints; i++) {
                double angle = (i / (double) ringPoints) * Math.PI * 2.0;
                double rx = Math.cos(angle) * capRadius * 0.95;
                double rz = Math.sin(angle) * capRadius * 0.95;

                sendCloudParticles(level, ParticleTypes.CLOUD,
                        cx + rx, capY + 2.5, cz + rz, 10, 2.3, 1.6, 2.3, 0.02);

                sendCloudParticles(level, ParticleTypes.END_ROD,
                        cx + rx, capY + 2.8, cz + rz, 4, 1.4, 1.0, 1.4, 0.05);
            }

            level.sendParticles(ParticleTypes.END_ROD, cx, capY + 2.2, cz, 70, 4.0, 2.5, 4.0, 0.1);
            level.sendParticles(ParticleTypes.FLASH, cx, capY + 1.8, cz, 4, 0, 0, 0, 0);
        });

        TickScheduler.schedule(level.getServer(), 45, () -> {
            double capY = cy + stemHeight;

            sendCloudParticles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    cx, capY - 6, cz, (int) (220 + r * 18), capRadius * 1.7, 6.5, capRadius * 1.7, 0.035);

            sendCloudParticles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    cx, cy + 3, cz, (int) (140 + r * 14), r * 1.6, 4.0, r * 1.6, 0.03);

            sendCloudParticles(level, ParticleTypes.END_ROD,
                    cx, capY + 1, cz, 90, capRadius * 1.0, 5.5, capRadius * 1.0, 0.05);

            sendCloudParticles(level, ParticleTypes.ASH,
                    cx, cy + 5, cz, 100, r * 1.4, 5.0, r * 1.4, 0.025);
        });
    }
}
