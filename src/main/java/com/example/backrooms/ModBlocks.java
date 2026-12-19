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
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.ArrayList;
import java.util.List;

public class ModBlocks {
    private static final List<Block> ALL = new ArrayList<>();

    public static final Block WALL_CLEAN = register("wallpaper_clean", 0, SoundType.WOOD, 1.5f);
    public static final Block CARPET_CLEAN = register("carpet_clean", 0, SoundType.WOOL, 0.8f);
    public static final Block LAMP_ON = lamp("lantern_on", 15);
    public static final Block LAMP_OFF = register("lantern_off", 0, SoundType.GLASS, 0.5f);
    public static final Block CEILING_TILE = register("ceiling_tile", 0, SoundType.STONE, 1.0f);
    public static final Block WALL_PALE = register("wallpaper_pale", 0, SoundType.WOOD, 1.5f);
    public static final Block WALL_RED = register("wallpaper_red", 0, SoundType.WOOD, 1.5f);
    /** Глубокий ковёр арок, липкий ковёр у красных комнат, красный ковёр внутри: замедляют ходьбу. */
    public static final Block CARPET_DEEP = carpet("carpet_deep", 0.65f);
    public static final Block CARPET_STICKY = carpet("carpet_sticky", 0.6f);
    public static final Block CARPET_RED = carpet("carpet_red", 0.5f);
    public static final Block LAMP_RED = lamp("lantern_red", 12);
    public static final Block CEILING_RED = register("ceiling_red", 0, SoundType.STONE, 1.0f);
    public static final Block CARPET_PLUSH = carpet("carpet_plush", 1.0f);
    public static final Block CEILING_ARCH = register("ceiling_arch", 0, SoundType.STONE, 1.0f);
    public static final Block WALL_MANILA = register("wallpaper_manila", 0, SoundType.WOOD, 1.5f);
    public static final Block FLOOR_MANILA = register("floor_manila", 0, SoundType.WOOD, 1.0f);
    public static final Block CEILING_MANILA = register("ceiling_manila", 0, SoundType.STONE, 1.0f);
    /** Мерцающая стена: проходима, ведёт на Уровень 1 (и обратно). */
    public static final Block FLICKER_WALL = registerBlock("flicker_wall", new FlickerWallBlock(
            BlockBehaviour.Properties.of().noCollission().noOcclusion().strength(-1.0f, 3600000.0f).sound(SoundType.WOOL)));
    /** Дверь Манильной комнаты: неразрушимая, два блока (UPPER). */
    public static final Block MANILA_DOOR = registerBlockOnly("manila_door", new ManilaDoorBlock(
            BlockBehaviour.Properties.of().strength(-1.0f, 3600000.0f).sound(SoundType.WOOD)));
    /** Потолок внутри зоны темноты; DEPTH 1..4 = глубина внутри зоны. Клиент по нему плавно затемняет экран. */
    public static final Block CEILING_DARK = registerBlock("ceiling_dark", new DarkCeilingBlock(
            BlockBehaviour.Properties.of().strength(1.0f).sound(SoundType.STONE)));
    public static final Block PIT_WALL = register("pit_wall", 0, SoundType.WOOL, 1.0f);
    public static final Block ARCH_SILL = registerBlock("arch_trim_slab",
            new SlabBlock(BlockBehaviour.Properties.ofFullCopy(WALL_PALE)));
    public static final Block FLUID_LAYER = registerBlock("fluid_layer", new FluidLayerBlock(BlockBehaviour.Properties.of()
            .noCollission().noOcclusion().strength(0.1f).sound(SoundType.WET_GRASS), 5));
    /** Вдвое ниже обычного слоя: плавный переход на краю лужи. */
    public static final Block FLUID_THIN = registerBlock("fluid_layer_thin", new FluidLayerBlock(BlockBehaviour.Properties.of()
            .noCollission().noOcclusion().strength(0.1f).sound(SoundType.WET_GRASS), 2.5));
    /** Плинтусы: ряд 0 жёлтый, 1 бледный, 2 красный; столбец 0 прямой, 1 внутренний угол, 2 внешний угол. */
    public static final Block[][] BASEBOARD = new Block[4][3];
    static {
        String[] styles = {"yellow", "pale", "red", "manila"};
        String[] kinds = {"straight", "inner", "outer"};
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 3; j++) {
                BASEBOARD[i][j] = registerBlock("baseboard_" + styles[i] + "_" + kinds[j], new BaseboardBlock(
                        BlockBehaviour.Properties.of().strength(0.5f).sound(SoundType.WOOD).noOcclusion(), j));
            }
        }
    }
    /** Круглая арка: плитки с вырезом по окружности (TILE 0..5), FACING задаёт сторону. */
    public static final Block ARCH_TILE = registerBlock("arch_tile",
            new ArchTileBlock(BlockBehaviour.Properties.ofFullCopy(WALL_PALE).noOcclusion()));
    /** Ковёр, пропитанный жидкостью: 0 соль, 1 солоноватая, 2 миндальная, 3 боль, 4 формалин, 5 ДНК-взвесь. */
    public static final Block[] STAIN = new Block[6];
    static {
        String[] names = {"salt", "brackish", "almond", "pain", "formalin", "dna"};
        for (int i = 0; i < 6; i++) {
            STAIN[i] = registerBlock("carpet_" + names[i], new StainedCarpetBlock(
                    BlockBehaviour.Properties.of().strength(0.8f).sound(ModSounds.WET_CARPET).speedFactor(0.88f), i));
        }
    }
    /** Бутылки в тупиках (без своего предмета-блока): ломаются и дают предмет. */
    public static final Block BOTTLE_ALMOND = registerBlockOnly("bottle_almond", new BottleBlock(
            BlockBehaviour.Properties.of().instabreak().noOcclusion().sound(ModSounds.BOTTLE_PICK)));
    public static final Block BOTTLE_PAIN = registerBlockOnly("bottle_liquid_pain", new BottleBlock(
            BlockBehaviour.Properties.of().instabreak().noOcclusion().sound(ModSounds.BOTTLE_SHATTER)));
    public static final Item ALMOND_WATER = Registry.register(BuiltInRegistries.ITEM, Backrooms.id("almond_water"),
            new DrinkItem(new Item.Properties().stacksTo(8), 0));
    public static final Item LIQUID_PAIN = Registry.register(BuiltInRegistries.ITEM, Backrooms.id("liquid_pain"),
            new DrinkItem(new Item.Properties().stacksTo(8), 1));

    /** Износ стен: тонкие панели на стене, 3 стадии. */
    public static final Block[] WALL_DECAY = { wallDecay("wall_decay_1"), wallDecay("wall_decay_2"), wallDecay("wall_decay_3") };
    /** Износ ковра: полные блоки, 3 стадии. */
    public static final Block[] CARPET_DECAY = { floorDecay("carpet_decay_1"), floorDecay("carpet_decay_2"), floorDecay("carpet_decay_3") };

    private static Block register(String name, int light, SoundType sound, float strength) {
        return registerBlock(name, new Block(BlockBehaviour.Properties.of()
                .strength(strength).sound(sound).lightLevel(state -> light)
                .emissiveRendering((state, level, pos) -> light > 0)));
    }

    private static Block lamp(String name, int defaultLevel) {
        return registerBlock(name, new LampBlock(BlockBehaviour.Properties.of()
                .strength(0.5f).sound(SoundType.GLASS)
                .lightLevel(state -> state.getValue(LampBlock.LEVEL))
                .emissiveRendering((state, level, pos) -> true), defaultLevel));
    }

    private static Block carpet(String name, float speed) {
        return registerBlock(name, new Block(BlockBehaviour.Properties.of()
                .strength(0.8f).sound(SoundType.WOOL).speedFactor(speed)));
    }

    private static Block wallDecay(String name) {
        return registerBlock(name, new WallDecalBlock(BlockBehaviour.Properties.of()
                .noCollission().noOcclusion().strength(0.1f).sound(SoundType.WOOL)));
    }

    private static Block floorDecay(String name) {
        return registerBlock(name, new FloorDecayBlock(BlockBehaviour.Properties.of()
                .strength(0.8f).sound(SoundType.WOOL)));
    }

    private static Block registerBlockOnly(String name, Block block) {
        Registry.register(BuiltInRegistries.BLOCK, Backrooms.id(name), block);
        return block;
    }

    private static Block registerBlock(String name, Block block) {
        Registry.register(BuiltInRegistries.BLOCK, Backrooms.id(name), block);
        Registry.register(BuiltInRegistries.ITEM, Backrooms.id(name), new BlockItem(block, new Item.Properties()));
        ALL.add(block);
        return block;
    }

    public static void init() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Backrooms.id("main"), FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.backrooms"))
                .icon(() -> new ItemStack(WALL_CLEAN))
                .displayItems((params, output) -> {
                    ALL.forEach(output::accept);
                    output.accept(ALMOND_WATER);
                    output.accept(LIQUID_PAIN);
                })
                .build());
    }
}
