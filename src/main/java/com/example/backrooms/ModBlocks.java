package com.example.backrooms;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.ArrayList;
import java.util.List;

public class ModBlocks {
    private static final List<Block> ALL = new ArrayList<>();

    public static final Block WALL_CLEAN = register("wallpaper_clean", 0, SoundType.WOOD, 1.5f);
    public static final Block[] WALL_WORN = { register("wallpaper_worn_1", 0, SoundType.WOOD, 1.5f), register("wallpaper_worn_2", 0, SoundType.WOOD, 1.5f), register("wallpaper_worn_3", 0, SoundType.WOOD, 1.5f), register("wallpaper_worn_4", 0, SoundType.WOOD, 1.5f) };
    public static final Block[] WALL_DAMAGED = { register("wallpaper_damaged_1", 0, SoundType.WOOD, 1.5f), register("wallpaper_damaged_2", 0, SoundType.WOOD, 1.5f), register("wallpaper_damaged_3", 0, SoundType.WOOD, 1.5f), register("wallpaper_damaged_4", 0, SoundType.WOOD, 1.5f) };

    public static final Block CARPET_CLEAN = register("carpet_clean", 0, SoundType.WOOL, 0.8f);
    public static final Block[] CARPET_WORN = { register("carpet_worn_1", 0, SoundType.WOOL, 0.8f), register("carpet_worn_2", 0, SoundType.WOOL, 0.8f), register("carpet_worn_3", 0, SoundType.WOOL, 0.8f) };
    public static final Block[] CARPET_DAMAGED = { register("carpet_ripped", 0, SoundType.WOOL, 0.8f), register("carpet_damaged_1", 0, SoundType.WOOL, 0.8f), register("carpet_damaged_2", 0, SoundType.WOOL, 0.8f), register("carpet_damaged_3", 0, SoundType.WOOL, 0.8f) };

    public static final Block LAMP_ON = register("lantern_on", 15, SoundType.GLASS, 0.5f);
    public static final Block LAMP_OFF = register("lantern_off", 0, SoundType.GLASS, 0.5f);
    public static final Block CEILING_TILE = register("ceiling_tile", 0, SoundType.STONE, 1.0f);

    private static Block register(String name, int light, SoundType sound, float strength) {
        Block block = new Block(BlockBehaviour.Properties.of()
                .strength(strength).sound(sound).lightLevel(state -> light)
                .emissiveRendering((state, level, pos) -> light > 0));
        Registry.register(BuiltInRegistries.BLOCK, Backrooms.id(name), block);
        Registry.register(BuiltInRegistries.ITEM, Backrooms.id(name), new BlockItem(block, new Item.Properties()));
        ALL.add(block);
        return block;
    }

    public static void init() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Backrooms.id("main"), FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.backrooms"))
                .icon(() -> new ItemStack(WALL_CLEAN))
                .displayItems((params, output) -> ALL.forEach(output::accept))
                .build());
    }
}
