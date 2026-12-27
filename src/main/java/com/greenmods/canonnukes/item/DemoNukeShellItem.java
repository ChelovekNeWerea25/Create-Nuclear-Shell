package com.greenmods.canonnukes.item;

import com.greenmods.canonnukes.demo.DemoDetonator;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Demo nuclear shell.
 *
 * <p>It is not a cannon projectile: use it (right-click) while looking at the ground or into the
 * distance and a nuclear blast goes off at that spot after a short countdown. This makes the
 * explosion easy to activate during a demo without having to build and load a cannon first.</p>
 */
public class DemoNukeShellItem extends Item {

    /** How far the shell can be aimed at a block, in blocks. */
    private static final double MAX_AIM_DISTANCE = 120.0D;

    /** Distance of the blast when used while looking at the sky, in blocks. */
    private static final double SKY_AIM_DISTANCE = 40.0D;

    public DemoNukeShellItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (!(level instanceof ServerLevel serverLevel)) {
            // The client only plays the swing animation, the server does the real work
            return InteractionResultHolder.success(stack);
        }

        if (!DemoDetonator.arm(serverLevel, findTarget(level, player), player)) {
            return InteractionResultHolder.pass(stack);
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
        return InteractionResultHolder.consume(stack);
    }

    private static Vec3 findTarget(Level level, Player player) {
        Vec3 from = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 to = from.add(look.scale(MAX_AIM_DISTANCE));

        BlockHitResult hit = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));

        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getLocation();
        }

        // Looking at the sky: detonate in front of the player
        return from.add(look.scale(SKY_AIM_DISTANCE));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
