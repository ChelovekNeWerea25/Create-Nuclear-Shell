package com.greenmods.canonnukes;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Configuration of the nuclear shell.
 *
 * <p>The values are read directly from the {@link ModConfigSpec}, NeoForge keeps them in sync
 * between the client and the server, so the same values are used on both sides.</p>
 */
public class Config {

    /** Blast radius of a detonating nuclear shell, in blocks. */
    public static final ModConfigSpec.DoubleValue BLAST_RADIUS;

    /** Multiplier for the damage the blast deals to entities. */
    public static final ModConfigSpec.DoubleValue DAMAGE_MULTIPLIER;

    /** Whether the blast destroys blocks and digs a crater. */
    public static final ModConfigSpec.BooleanValue DESTROY_BLOCKS;

    /** Time budget spent digging the crater per server tick, in milliseconds. */
    public static final ModConfigSpec.DoubleValue CRATER_MILLIS_PER_TICK;

    /** Whether the blast irradiates entities. */
    public static final ModConfigSpec.BooleanValue RADIATION;

    /** Duration of the radiation effect in ticks (20 ticks = 1 second). */
    public static final ModConfigSpec.IntValue RADIATION_DURATION;

    /** Whether the blast shakes the screen of nearby players. */
    public static final ModConfigSpec.BooleanValue SCREEN_SHAKE;

    /** Whether the mushroom cloud is rendered. */
    public static final ModConfigSpec.BooleanValue MUSHROOM_CLOUD;

    /** Fuse of the demo nuclear shell (the right-click one), in ticks. */
    public static final ModConfigSpec.IntValue DEMO_FUSE_TICKS;

    /** Blast radius of the demo nuclear shell, in blocks. */
    public static final ModConfigSpec.DoubleValue DEMO_BLAST_RADIUS;

    /** Whether the demo kit (demo shell) is given on singleplayer login. */
    public static final ModConfigSpec.BooleanValue DEMO_KIT_ON_JOIN;

    /** Whether a blast pushes ships and contraptions simulated by Sable (Create Aeronautics). */
    public static final ModConfigSpec.BooleanValue PUSH_SHIPS;

    /** Multiplier for how far a blast hurls Sable ships (1.0 = up to 500 blocks at point blank). */
    public static final ModConfigSpec.DoubleValue SHIP_IMPULSE;

    public static final ModConfigSpec SPEC;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Nuclear shell explosion").push("explosion");

        BLAST_RADIUS = builder
                .comment("Blast radius of the nuclear shell in blocks")
                .defineInRange("blastRadius", 35.0D, 1.0D, 128.0D);

        DAMAGE_MULTIPLIER = builder
                .comment("Multiplier for the damage dealt to entities by the blast")
                .defineInRange("damageMultiplier", 1.0D, 0.0D, 10.0D);

        DESTROY_BLOCKS = builder
                .comment("Whether the blast destroys blocks and digs a crater")
                .define("destroyBlocks", true);

        CRATER_MILLIS_PER_TICK = builder
                .comment("Milliseconds per server tick spent on digging the crater, higher values dig faster but risk lag spikes")
                .defineInRange("craterMillisPerTick", 10.0D, 1.0D, 40.0D);

        builder.pop();

        builder.comment("Nuclear shell effects").push("effects");

        RADIATION = builder
                .comment("Whether the blast irradiates entities")
                .define("radiation", true);

        RADIATION_DURATION = builder
                .comment("Duration of the radiation effect in ticks, 20 ticks are one second")
                .defineInRange("radiationDuration", 800, 0, 20000);

        SCREEN_SHAKE = builder
                .comment("Whether the blast shakes the screen of nearby players")
                .define("screenShake", true);

        MUSHROOM_CLOUD = builder
                .comment("Whether the mushroom cloud and the shockwave are rendered")
                .define("mushroomCloud", true);

        builder.pop();

        builder.comment("Demo nuclear shell (right-click activation)").push("demo");

        DEMO_FUSE_TICKS = builder
                .comment("Fuse of the demo nuclear shell in ticks, 20 ticks are one second")
                .defineInRange("fuseTicks", 60, 20, 600);

        DEMO_BLAST_RADIUS = builder
                .comment("Blast radius of the demo nuclear shell in blocks")
                .defineInRange("blastRadius", 22.0D, 1.0D, 64.0D);

        DEMO_KIT_ON_JOIN = builder
                .comment("Give the demo shell when joining a singleplayer world")
                .define("kitOnJoin", true);

        builder.pop();

        builder.comment("Sable / Create Aeronautics ship integration").push("aeronautics");

        PUSH_SHIPS = builder
                .comment("Whether a nuclear blast pushes ships and airships simulated by Sable (Create Aeronautics)")
                .define("pushShips", true);

        SHIP_IMPULSE = builder
                .comment("Multiplier for how far a blast throws Sable ships sideways, scaled by distance from the epicentre (1.0 = up to 500 blocks at point blank)")
                .defineInRange("shipImpulse", 1.0D, 0.0D, 10.0D);

        builder.pop();

        SPEC = builder.build();
    }

    private Config() {
    }
}
