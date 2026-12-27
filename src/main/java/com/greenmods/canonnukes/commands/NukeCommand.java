package com.greenmods.canonnukes.commands;

import com.greenmods.canonnukes.demo.DemoDetonator;
import com.greenmods.canonnukes.demo.JoinHandler;
import com.greenmods.canonnukes.world.explosion.NukeExplosion;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;

public class NukeCommand {

    /** Default blast radius of the {@code /nuke} command. */
    public static final float DEFAULT_RADIUS = 20F;

    /** Highest blast radius the command accepts. */
    public static final float MAX_RADIUS = 60F;

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("nuke")
                        .requires(source -> source.hasPermission(2))

                        .executes(context -> spawnNuke(context, DEFAULT_RADIUS))

                        .then(Commands.argument("radius", FloatArgumentType.floatArg(1.0F, MAX_RADIUS))
                                .executes(context -> spawnNuke(
                                        context,
                                        FloatArgumentType.getFloat(context, "radius")
                                ))
                        )

                        .then(Commands.literal("demo")
                                .executes(NukeCommand::spawnDemo))
                        // Demon Nuclear Shell is cut from the mod, so there is no kit to give
                        // .then(Commands.literal("kit")
                        //         .executes(NukeCommand::giveKit))
        );
    }

    /** Arms a demo shell at the position of the command source. */
    private static int spawnDemo(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();

        boolean armed = DemoDetonator.arm(level, source.getPosition(), source.getEntity());

        source.sendSuccess(
                () -> Component.translatable(armed
                                ? "commands.canonnukes.demo.armed"
                                : "commands.canonnukes.demo.already_armed")
                        .withStyle(armed ? ChatFormatting.GOLD : ChatFormatting.RED),
                true
        );

        return armed ? 1 : 0;
    }

    // Demon Nuclear Shell is cut from the mod, so there is no kit to give
    // /** Gives the demo kit (demo shells) to the player running the command. */
    // private static int giveKit(CommandContext<CommandSourceStack> context) {
    //     CommandSourceStack source = context.getSource();
    //     ServerPlayer player = source.getPlayer();
    //
    //     if (player == null) {
    //         source.sendFailure(Component.translatable("commands.canonnukes.kit.players_only"));
    //         return 0;
    //     }
    //
    //     boolean gave = JoinHandler.giveKit(player);
    //     source.sendSuccess(
    //             () -> Component.translatable(gave
    //                             ? "commands.canonnukes.kit.given"
    //                             : "commands.canonnukes.kit.already_have")
    //                     .withStyle(gave ? ChatFormatting.GOLD : ChatFormatting.YELLOW),
    //             false
    //     );
    //
    //     return gave ? 1 : 0;
    // }

    private static int spawnNuke(CommandContext<CommandSourceStack> context, float radius) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();

        NukeExplosion nuke = new NukeExplosion(
                level,
                source.getPlayer(),
                null,
                null,
                pos.x, pos.y, pos.z,
                radius,
                true,
                Explosion.BlockInteraction.DESTROY
        );

        nuke.explode();

        nuke.finalizeExplosion(true);

        source.sendSuccess(
                () -> Component.translatable("commands.canonnukes.nuke.success", Math.round(radius))
                        .withStyle(ChatFormatting.RED),
                true
        );

        return 1;
    }
}
