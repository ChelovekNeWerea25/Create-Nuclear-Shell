package com.greenmods.canonnukes.item;

import com.greenmods.canonnukes.CanonNukes;

import com.simibubi.create.foundation.data.CreateRegistrate;

import com.tterrag.registrate.util.entry.ItemEntry;

import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public class ModItems {
    private static final CreateRegistrate REGISTRATE = CanonNukes.REGISTRATE;

    /** Icon of the creative tab of this mod, it is not meant to be used in survival. */
    public static final ItemEntry<Item> NUKE_ICON = REGISTRATE
            .item("nuke_icon", Item::new)
            .removeTab(CreativeModeTabs.SEARCH)
            .register();

    // Demon Nuclear Shell is cut from the mod for now; keep the code around in case it comes back.
    // /** Shell that can be activated with a right-click anywhere, used for the blast demo. */
    // public static final ItemEntry<DemoNukeShellItem> DEMO_NUKE_SHELL = REGISTRATE
    //         .item("demo_nuke_shell", DemoNukeShellItem::new)
    //         .removeTab(CreativeModeTabs.SEARCH)
    //         .register();

    public static void register() {
    }
}
