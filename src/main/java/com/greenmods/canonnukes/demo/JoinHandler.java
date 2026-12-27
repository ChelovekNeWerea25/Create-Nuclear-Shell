package com.greenmods.canonnukes.demo;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.Config;
import com.greenmods.canonnukes.item.ModItems;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Hands the demo kit to a player who joins the world, so the blast demo can be started right
 * away by right-clicking the Demo Nuclear Shell.
 */
@EventBusSubscriber(modid = CanonNukes.MODID)
public final class JoinHandler {

    private static final int DEMO_SHELLS = 16;

    private JoinHandler() {
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        // Demon Nuclear Shell is cut from the mod, so the demo kit is not handed out on join.
        // if (!Config.DEMO_KIT_ON_JOIN.get()) return;
        // if (!(event.getEntity() instanceof ServerPlayer player)) return;
        //
        // giveKit(player);
    }

    /** Adds the demo items the player does not carry yet. Returns {@code true} if anything was given. */
    public static boolean giveKit(ServerPlayer player) {
        // Demon Nuclear Shell is cut from the mod.
        // boolean gaveShells = giveIfMissing(player, ModItems.DEMO_NUKE_SHELL.get(), DEMO_SHELLS);
        //
        // if (gaveShells) {
        //     player.displayClientMessage(
        //             Component.translatable("message.canonnukes.demo_kit").withStyle(ChatFormatting.GOLD),
        //             false);
        // }
        //
        // return gaveShells;
        return false;
    }

    // private static boolean giveIfMissing(ServerPlayer player, Item item, int count) {
    //     if (player.getInventory().countItem(item) > 0) {
    //         return false;
    //     }
    //     player.getInventory().placeItemBackInInventory(new ItemStack(item, count), false);
    //     return true;
    // }
}
