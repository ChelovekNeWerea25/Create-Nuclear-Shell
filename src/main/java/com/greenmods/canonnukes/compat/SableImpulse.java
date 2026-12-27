package com.greenmods.canonnukes.compat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.util.TickScheduler;
import com.mojang.serialization.Codec;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicket;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelTicketInfo;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.EmbeddedPlotLevelAccessor;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Talks to the Sable physics engine. Only loaded when Sable is installed, see
 * {@link AeronauticsCompat}.
 *
 * <p>A blast does two things to a Sable ship: it tears the part of the hull that lies inside
 * the fireball out block by block, and it throws the ship sideways with a controlled glide.
 * Sable watches block removals inside a sub-level plot with its heat map and splits the ship
 * into separately simulated pieces on its own, so cutting the hull is enough to make the
 * construction physically fall apart.</p>
 */
final class SableImpulse {

    /** How far a ship next to the epicentre ends up from where the blast caught it, in blocks. */
    private static final double MAX_DISPLACEMENT = 500.0;

    /** Displacements below this are not worth a glide, the ship just stays put. */
    private static final double MIN_DISPLACEMENT = 1.5;

    /** Top horizontal glide speed, in blocks per second (Rapier works in m/s, 20 ticks = 1 s). */
    private static final double MAX_GLIDE_SPEED = 60.0;

    /** The glide slows down proportionally to the remaining distance with this gain, in 1/s. */
    private static final double GLIDE_GAIN = 2.0;

    /** The glide stops once this close to its target, in blocks. */
    private static final double STOP_DISTANCE = 0.5;

    /** Longest a single glide may stay under control, in ticks. */
    private static final int MAX_GLIDE_TICKS = 400;

    /** Glide ends when the ship makes no progress along its direction for this many ticks. */
    private static final int MAX_STUCK_TICKS = 12;

    /** Upward speed added while the ship is blocked by terrain, in blocks per second. */
    private static final double LIFT_SPEED = 8.0;

    /** Share of the angular velocity removed every glide tick, so hulls do not spin forever. */
    private static final double SPIN_DAMPING = 0.05;

    /** Blocks torn out of a ship per tick; the rest is carried over to the next tick. */
    private static final int CARVE_BATCH = 4096;

    /** A split fragment this close to where the ship was carries the glide on, in blocks. */
    private static final double REBIND_RADIUS = 24.0;

    /** How often one glide may follow a ship after Sable split it into new sub-levels. */
    private static final int MAX_REBINDS = 8;

    private static final List<Glide> GLIDES = new ArrayList<>();
    private static boolean tickerRunning;

    /**
     * Ticket type that keeps a gliding ship's chunks loaded, so the blast carries it all the way
     * to its landing point even after it leaves the area loaded around players.
     */
    private static final SubLevelLoadingTicketType<Unit> GLIDE_TICKET = SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(CanonNukes.MODID, "blast_glide"), Codec.unit(Unit.INSTANCE));

    private SableImpulse() {
    }

    /**
     * Loads this class during mod setup. Sable resolves saved tickets by name when it reads a
     * world, so {@link #GLIDE_TICKET} has to be created before any world is loaded.
     */
    static void init() {
    }

    /** Drops every active glide, used when the server shuts down. */
    static void reset() {
        for (Glide glide : GLIDES) {
            try {
                glide.release();
            } catch (Throwable ignored) {
                // the level is going away anyway
            }
        }
        GLIDES.clear();
        tickerRunning = false;
    }

    /**
     * Removes glide tickets left behind by a server that stopped while a blast was still carrying
     * ships. Tickets are saved with the world, so a leftover one would keep its ship loaded forever.
     *
     * <p>Sable only lets a ticket go through the loaded sub-level it belongs to, and that sub-level
     * is loaded asynchronously after a restart, so this is called every tick and does nothing once
     * the world is clean. It pauses while this server has a glide of its own running, because those
     * tickets are wanted.</p>
     */
    static void cleanupStaleTickets(MinecraftServer server) {
        if (!GLIDES.isEmpty()) {
            return;
        }

        for (ServerLevel level : server.getAllLevels()) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null || !hasGlideTicket(container)) {
                continue;
            }

            // Collect first: removing a ticket mutates the map we would be iterating
            List<ServerSubLevel> staleSubLevels = new ArrayList<>();
            List<SubLevelLoadingTicket<?>> staleTickets = new ArrayList<>();
            for (Map.Entry<ServerSubLevel, Set<SubLevelLoadingTicket<?>>> entry : container.collectForceLoadTickets().entrySet()) {
                for (SubLevelLoadingTicket<?> ticket : entry.getValue()) {
                    if (ticket.type() == GLIDE_TICKET) {
                        staleSubLevels.add(entry.getKey());
                        staleTickets.add(ticket);
                    }
                }
            }

            for (int i = 0; i < staleSubLevels.size(); i++) {
                removeGlideTicket(container, staleSubLevels.get(i), staleTickets.get(i));
            }
            CanonNukes.LOGGER.debug("Released {} stale Sable glide ticket(s) in {}", staleSubLevels.size(), level.dimension().location());
        }
    }

    private static boolean hasGlideTicket(ServerSubLevelContainer container) {
        for (SubLevelTicketInfo info : container.getAllTickets().values()) {
            for (SubLevelLoadingTicket<?> ticket : info.tickets()) {
                if (ticket.type() == GLIDE_TICKET) {
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static void removeGlideTicket(ServerSubLevelContainer container, ServerSubLevel subLevel, SubLevelLoadingTicket<?> ticket) {
        container.removeForceLoadTicket(subLevel, GLIDE_TICKET, (Unit) ticket.key());
    }

    static int pushShipsAway(ServerLevel level, double x, double y, double z, float radius, double strength) {
        if (strength <= 0.0) {
            return 0;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return 0;
        }

        double reach = Math.max(48.0, Math.min(radius * 3.0, 200.0));
        Vec3 blast = new Vec3(x, y, z);

        int pushed = 0;
        int carved = 0;

        // Copy: carving the hull can make Sable split the ship while we iterate
        List<ServerSubLevel> all = new ArrayList<>(container.getAllSubLevels());

        Set<UUID> ids = new HashSet<>();
        for (ServerSubLevel subLevel : all) {
            ids.add(subLevel.getUniqueId());
        }

        for (ServerSubLevel subLevel : all) {
            try {
                int hullBlocks = launchShip(level, subLevel, blast, radius, reach, strength, ids);

                if (hullBlocks >= 0) {
                    pushed++;
                    carved += hullBlocks;
                }
            } catch (Throwable t) {
                CanonNukes.LOGGER.warn("Failed to apply a blast to a Sable ship, skipping it", t);
            }
        }

        if (pushed > 0) {
            CanonNukes.LOGGER.info("Blast at ({}, {}, {}) with radius {} threw {} Sable ship(s) and tore out {} hull block(s)",
                    String.format("%.1f", x), String.format("%.1f", y), String.format("%.1f", z), radius, pushed, carved);
            ensureTicker(level);
        }

        return pushed;
    }

    /**
     * Tears the hull inside the fireball and starts a sideways glide away from the blast.
     *
     * @return the amount of hull blocks carved out, or -1 when the ship was not in range
     */
    private static int launchShip(ServerLevel level, ServerSubLevel subLevel, Vec3 blast,
                                   float radius, double reach, double strength, Set<UUID> allIds) {
        if (subLevel.isRemoved()) {
            return -1;
        }

        BoundingBox3dc bounds = subLevel.boundingBox();
        if (bounds == null) {
            return -1;
        }

        // Direction and distance are taken from the intact hull, before it is carved
        Vec3 point = nearestPoint(bounds, blast);
        double dist = point.distanceTo(blast);
        if (dist > reach) {
            return -1;
        }

        double dirX = point.x - blast.x;
        double dirZ = point.z - blast.z;
        double horizontalLength = Math.hypot(dirX, dirZ);
        if (horizontalLength < 1.0e-4) {
            double angle = level.random.nextDouble() * Math.PI * 2.0;
            dirX = Math.cos(angle);
            dirZ = Math.sin(angle);
        } else {
            dirX /= horizontalLength;
            dirZ /= horizontalLength;
        }

        int carvedBlocks = carveHull(level, subLevel, blast, radius);
        if (subLevel.isRemoved()) {
            return -1;
        }

        double falloff = 1.0 - dist / reach;
        double distance = MAX_DISPLACEMENT * falloff * strength;
        if (distance < MIN_DISPLACEMENT) {
            return -1;
        }

        RigidBodyHandle body = RigidBodyHandle.of(subLevel);
        if (body == null || !body.isValid()) {
            return -1;
        }

        double launchSpeed = Math.min(MAX_GLIDE_SPEED, distance * GLIDE_GAIN);

        Vector3d position = subLevel.logicalPose().position();
        Vector3d linear = body.getLinearVelocity(new Vector3d());

        // Replace the vertical velocity and the horizontal velocity along the push direction,
        // so the ship leaves sideways instead of being piled up into the sky.
        body.addLinearAndAngularVelocity(
                new Vector3d(dirX * launchSpeed - linear.x, -linear.y, dirZ * launchSpeed - linear.z),
                new Vector3d());

        // Other sub-levels present at blast time are not the fragments this ship may split into
        Set<UUID> otherIds = new HashSet<>(allIds);
        otherIds.remove(subLevel.getUniqueId());

        Glide glide = new Glide(level, subLevel.getUniqueId(), otherIds, dirX, dirZ, position, distance);
        glide.hold(subLevel);
        GLIDES.add(glide);
        return carvedBlocks;
    }

    /**
     * Removes every destructible block of the ship inside the blast sphere. The blocks are
     * removed in batches over the next ticks so a huge hull cannot stall a single tick.
     *
     * @return the amount of hull blocks torn out
     */
    private static int carveHull(ServerLevel level, ServerSubLevel subLevel, Vec3 blast, float radius) {
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return 0;
        }

        BoundingBox3ic box = plot.getBoundingBox();
        if (box == null) {
            return 0;
        }

        // logicalPose() maps the plot area (the region of the level that stores the plot's blocks)
        // to world coordinates, which is the same space plot.getBoundingBox() is in
        Vec3 plotBlast = subLevel.logicalPose().transformPositionInverse(blast);

        int minX = Math.max(box.minX(), Mth.floor(plotBlast.x - radius));
        int maxX = Math.min(box.maxX(), Mth.floor(plotBlast.x + radius));
        int minY = Math.max(box.minY(), Mth.floor(plotBlast.y - radius));
        int maxY = Math.min(box.maxY(), Mth.floor(plotBlast.y + radius));
        int minZ = Math.max(box.minZ(), Mth.floor(plotBlast.z - radius));
        int maxZ = Math.min(box.maxZ(), Mth.floor(plotBlast.z + radius));

        // The plot level accessor takes positions relative to the plot center and adds it back
        BlockPos center = plot.getCenterBlock();
        EmbeddedPlotLevelAccessor accessor = plot.getEmbeddedLevelAccessor();
        double radiusSq = radius * radius;

        List<BlockPos> targets = new ArrayList<>();

        for (int bx = minX; bx <= maxX; bx++) {
            double dx = (bx + 0.5) - plotBlast.x;

            for (int by = minY; by <= maxY; by++) {
                double dy = (by + 0.5) - plotBlast.y;
                double dxSq = dx * dx + dy * dy;

                for (int bz = minZ; bz <= maxZ; bz++) {
                    double dz = (bz + 0.5) - plotBlast.z;
                    double distSq = dxSq + dz * dz;

                    if (distSq > radiusSq) continue;

                    double dist = Math.sqrt(distSq);
                    double edgeFactor = dist / radius;
                    double noise = (level.random.nextDouble() - 0.5) * 0.35;

                    if (dist > radius * (1.0 + noise * edgeFactor)) continue;

                    BlockPos localPos = new BlockPos(bx - center.getX(), by - center.getY(), bz - center.getZ());
                    if (!isDestructible(accessor.getBlockState(localPos))) continue;

                    targets.add(localPos);
                }
            }
        }

        if (targets.isEmpty()) {
            return 0;
        }

        // The plot level accessor takes local positions and offsets them to the plot's chunk area
        removeBatch(level, accessor, targets, 0);
        return targets.size();
    }

    private static void removeBatch(ServerLevel level, EmbeddedPlotLevelAccessor accessor,
                                    List<BlockPos> targets, int start) {
        int end = Math.min(targets.size(), start + CARVE_BATCH);

        for (int i = start; i < end; i++) {
            accessor.setBlock(targets.get(i), Blocks.AIR.defaultBlockState(), 3, 0);
        }

        if (end < targets.size()) {
            TickScheduler.schedule(level.getServer(), 1, () -> removeBatch(level, accessor, targets, end));
        }
    }

    /** Blocks that survive a nuclear blast. */
    private static boolean isDestructible(BlockState state) {
        if (state.isAir()) return false;
        if (!state.getFluidState().isEmpty()) return false;

        return state.getBlock() != Blocks.BEDROCK
                && state.getBlock() != Blocks.BARRIER
                && state.getBlock() != Blocks.END_PORTAL_FRAME
                && state.getBlock() != Blocks.END_PORTAL
                && state.getBlock() != Blocks.NETHER_PORTAL
                && state.getBlock() != Blocks.LIGHT
                && state.getBlock() != Blocks.STRUCTURE_BLOCK
                && state.getBlock() != Blocks.JIGSAW
                && state.getBlock() != Blocks.COMMAND_BLOCK
                && state.getBlock() != Blocks.CHAIN_COMMAND_BLOCK
                && state.getBlock() != Blocks.REPEATING_COMMAND_BLOCK;
    }

    private static void ensureTicker(ServerLevel level) {
        if (tickerRunning) {
            return;
        }

        tickerRunning = true;
        TickScheduler.schedule(level.getServer(), 1, SableImpulse::tickGlides);
    }

    /**
     * Runs once per server tick while there is at least one glide: keeps every launched ship
     * moving towards its landing point and lets it go once it arrives or gets stuck.
     */
    private static void tickGlides() {
        tickerRunning = false;
        if (GLIDES.isEmpty()) {
            return;
        }

        Map<ServerLevel, Map<UUID, ServerSubLevel>> shipsByLevel = new HashMap<>();
        List<Glide> forks = new ArrayList<>();
        Iterator<Glide> iterator = GLIDES.iterator();
        ServerLevel anyLevel = null;

        while (iterator.hasNext()) {
            Glide glide = iterator.next();

            try {
                ServerSubLevel subLevel = findShip(shipsByLevel, glide);

                if (subLevel == null || subLevel.isRemoved()) {
                    // Sable split the ship: its pieces are new sub-levels and should keep flying
                    List<ServerSubLevel> fragments = glide.rebind();

                    if (fragments.isEmpty()) {
                        CanonNukes.LOGGER.debug("Sable ship {} glide dropped: {} after {} of {} blocks in {} ticks",
                                glide.subLevelId, subLevel == null ? "not in the container" : "removed",
                                String.format("%.1f", glide.lastProgress), String.format("%.1f", glide.distance), glide.age);
                        glide.release();
                        iterator.remove();
                        continue;
                    }

                    subLevel = fragments.get(0);
                    glide.hold(subLevel);
                    Map<UUID, ServerSubLevel> byId = shipsByLevel.computeIfAbsent(glide.level, l -> new HashMap<>());
                    byId.put(subLevel.getUniqueId(), subLevel);

                    for (int i = 1; i < fragments.size(); i++) {
                        ServerSubLevel fragment = fragments.get(i);
                        byId.put(fragment.getUniqueId(), fragment);
                        Glide fork = glide.fork(fragment);
                        fork.hold(fragment);
                        forks.add(fork);
                    }
                }

                RigidBodyHandle body = RigidBodyHandle.of(subLevel);
                if (body == null || !body.isValid()) {
                    CanonNukes.LOGGER.debug("Sable ship {} glide dropped: rigid body is gone after {} of {} blocks in {} ticks",
                            glide.subLevelId, String.format("%.1f", glide.lastProgress), String.format("%.1f", glide.distance), glide.age);
                    glide.release();
                    iterator.remove();
                    continue;
                }

                if (!glide.step(body, subLevel.logicalPose().position())) {
                    glide.release();
                    iterator.remove();
                } else {
                    anyLevel = glide.level;
                }
            } catch (Throwable t) {
                CanonNukes.LOGGER.warn("Failed to steer a blasted Sable ship, dropping it", t);
                try {
                    glide.release();
                } catch (Throwable ignored) {
                    // already failing, dropping the glide either way
                }
                iterator.remove();
            }
        }

        GLIDES.addAll(forks);

        if (!GLIDES.isEmpty() && anyLevel != null && anyLevel.getServer() != null) {
            tickerRunning = true;
            TickScheduler.schedule(anyLevel.getServer(), 1, SableImpulse::tickGlides);
        }
    }

    private static ServerSubLevel findShip(Map<ServerLevel, Map<UUID, ServerSubLevel>> cache, Glide glide) {
        ServerLevel level = glide.level;

        if (level.getServer() == null) {
            return null;
        }

        Map<UUID, ServerSubLevel> byId = cache.get(level);
        if (byId == null) {
            byId = new HashMap<>();
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null) {
                for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                    byId.put(subLevel.getUniqueId(), subLevel);
                }
            }
            cache.put(level, byId);
        }

        return byId.get(glide.subLevelId);
    }

    private static Vec3 nearestPoint(BoundingBox3dc bounds, Vec3 p) {
        return new Vec3(
                clamp(p.x, bounds.minX(), bounds.maxX()),
                clamp(p.y, bounds.minY(), bounds.maxY()),
                clamp(p.z, bounds.minZ(), bounds.maxZ())
        );
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    /** One ship travelling sideways away from a blast towards its landing point. */
    private static final class Glide {

        private final ServerLevel level;
        private UUID subLevelId;
        /** Sub-levels that are not this ship or a piece of it. */
        private final Set<UUID> foreign;
        private final double dirX;
        private final double dirZ;
        private final double startX;
        private final double startZ;
        private final double distance;

        private double lastX;
        private double lastY;
        private double lastZ;
        private int rebinds;
        private double lastProgress;
        private int stuckTicks;
        private int age;
        /** Sub-level that currently holds our force-load ticket, null when none. */
        private ServerSubLevel held;

        private Glide(ServerLevel level, UUID subLevelId, Set<UUID> foreign, double dirX, double dirZ,
                      Vector3dc start, double distance) {
            this.level = level;
            this.subLevelId = subLevelId;
            this.foreign = new HashSet<>(foreign);
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.startX = start.x();
            this.startZ = start.z();
            this.lastX = start.x();
            this.lastY = start.y();
            this.lastZ = start.z();
            this.distance = distance;
        }

        /** A glide for another piece of the same ship, sharing the target and the direction. */
        private Glide fork(ServerSubLevel fragment) {
            Glide fork = new Glide(this.level, fragment.getUniqueId(), this.foreign, this.dirX, this.dirZ,
                    new Vector3d(this.startX, this.lastY, this.startZ), this.distance);
            fork.lastX = this.lastX;
            fork.lastY = this.lastY;
            fork.lastZ = this.lastZ;
            fork.lastProgress = this.lastProgress;
            fork.age = this.age;
            fork.rebinds = this.rebinds;
            fork.foreign.add(this.subLevelId);
            return fork;
        }

        /** Keeps the ship's chunks loaded for the flight, even beyond the chunks loaded around players. */
        private void hold(ServerSubLevel piece) {
            if (this.held == piece) {
                return;
            }

            release();

            ServerSubLevelContainer container = SubLevelContainer.getContainer(this.level);
            if (container != null) {
                container.addForceLoadTicket(piece, GLIDE_TICKET, Unit.INSTANCE);
                this.held = piece;
            }
        }

        /** Drops the force-load ticket so the ship unloads normally once it is out of sight. */
        private void release() {
            if (this.held == null) {
                return;
            }

            ServerSubLevelContainer container = SubLevelContainer.getContainer(this.level);
            if (container != null) {
                container.removeForceLoadTicket(this.held, GLIDE_TICKET, Unit.INSTANCE);
            }
            this.held = null;
        }

        /**
         * Sable splits a ship into separate sub-levels when the hull comes apart, one per piece,
         * and removes the original one. Looks for pieces near the last known position of the ship
         * so that the blast keeps carrying them along.
         *
         * @return the pieces that continue the flight; the first one carries this glide
         */
        private List<ServerSubLevel> rebind() {
            List<ServerSubLevel> found = new ArrayList<>();
            if (this.rebinds >= MAX_REBINDS) {
                return found;
            }

            ServerSubLevelContainer container = SubLevelContainer.getContainer(this.level);
            if (container == null) {
                return found;
            }

            double radiusSqr = REBIND_RADIUS * REBIND_RADIUS;
            for (ServerSubLevel candidate : container.getAllSubLevels()) {
                if (candidate.isRemoved() || this.foreign.contains(candidate.getUniqueId())) {
                    continue;
                }

                Vector3dc p = candidate.logicalPose().position();
                double dx = p.x() - this.lastX;
                double dy = p.y() - this.lastY;
                double dz = p.z() - this.lastZ;
                if (dx * dx + dy * dy + dz * dz <= radiusSqr) {
                    found.add(candidate);
                }
            }

            if (found.isEmpty()) {
                return found;
            }

            UUID previous = this.subLevelId;
            this.foreign.add(previous);
            this.subLevelId = found.get(0).getUniqueId();
            this.rebinds++;
            CanonNukes.LOGGER.debug("Sable ship {} split into {} piece(s); the blast glide goes on with {}",
                    previous, found.size(), this.subLevelId);
            return found;
        }

        /** @return whether the glide is still active */
        private boolean step(RigidBodyHandle body, Vector3dc position) {
            this.age++;
            this.lastX = position.x();
            this.lastY = position.y();
            this.lastZ = position.z();

            double progress = (position.x() - this.startX) * this.dirX + (position.z() - this.startZ) * this.dirZ;
            double remaining = this.distance - progress;

            if (remaining <= STOP_DISTANCE || this.age >= MAX_GLIDE_TICKS) {
                brake(body);

                CanonNukes.LOGGER.debug("Sable ship {} finished its blast glide: {} of {} blocks in {} ticks",
                        this.subLevelId, String.format("%.1f", progress), String.format("%.1f", this.distance), this.age);
                return false;
            }

            // Sideways speed: full speed while far away, easing off over the last blocks
            double speed = Math.min(MAX_GLIDE_SPEED, remaining * GLIDE_GAIN);

            Vector3d linear = body.getLinearVelocity(new Vector3d());
            Vector3d angular = body.getAngularVelocity(new Vector3d());

            // Zero the vertical speed too: the hull keeps the altitude the blast caught it at,
            // so it flies over the ground instead of grinding along it. When terrain blocks the
            // way it climbs a little to get over it.
            double lift = this.stuckTicks > 0 ? LIFT_SPEED : 0.0;
            body.addLinearAndAngularVelocity(
                    new Vector3d(this.dirX * speed - linear.x, lift - linear.y, this.dirZ * speed - linear.z),
                    new Vector3d(-angular.x * SPIN_DAMPING, -angular.y * SPIN_DAMPING, -angular.z * SPIN_DAMPING));

            if (progress > this.lastProgress + 0.02) {
                this.lastProgress = progress;
                this.stuckTicks = 0;
            } else if (++this.stuckTicks > MAX_STUCK_TICKS) {
                // Blocked by terrain or another ship: hand it back to the physics engine
                CanonNukes.LOGGER.debug("Sable ship {} stopped its blast glide: {} of {} blocks in {} ticks (blocked)",
                        this.subLevelId, String.format("%.1f", progress), String.format("%.1f", this.distance), this.age);
                return false;
            }

            return true;
        }

        /** Stops the sideways motion so the hull settles where it landed. */
        private void brake(RigidBodyHandle body) {
            Vector3d linear = body.getLinearVelocity(new Vector3d());
            Vector3d angular = body.getAngularVelocity(new Vector3d());

            body.addLinearAndAngularVelocity(
                    new Vector3d(-linear.x, 0.0, -linear.z),
                    new Vector3d(-angular.x * SPIN_DAMPING, -angular.y * SPIN_DAMPING, -angular.z * SPIN_DAMPING));
        }
    }
}
