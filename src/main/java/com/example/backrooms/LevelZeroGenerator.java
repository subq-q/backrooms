package com.example.backrooms;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class LevelZeroGenerator extends ChunkGenerator {
    public static final MapCodec<LevelZeroGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource))
                    .apply(instance, LevelZeroGenerator::new));

    public static final int FLOOR_Y = 64;
    private static final int CEILING_Y = FLOOR_Y + 5; // 4 блока воздуха между полом и потолком

    // ---- Настройки поворота плинтусов Aesthetic Edges (0..3 шага по 90 градусов) ----
    private static final int STRAIGHT_ROT = 0;
    private static final int INNER_ROT = 0;
    private static final int OUTER_ROT = 0;

    private static final int REGION = 48; // размер зоны; кратен 3, 6, 8 и 12

    // типы зон
    private static final int NORMAL = 0, CORRIDORS = 1, TIGHT = 2, HALL = 3, ROOMS = 4;
    private static final int[] CELL = {6, 6, 3, 8, 12}; // размер клетки лабиринта в зоне

    public LevelZeroGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Случайность зависит только от зерна мира и координат, поэтому чанки всегда стыкуются. */
    private static RandomSource random(RandomState state, String salt, int x, int z) {
        return state.getOrCreateRandomFactory(Backrooms.id(salt)).at(x, 0, z);
    }

    // ------------------------------------------------------------------ зоны

    private static int zone(RandomState state, int x, int z) {
        int v = random(state, "zone", Math.floorDiv(x, REGION), Math.floorDiv(z, REGION)).nextInt(100);
        if (v < 45) return NORMAL;
        if (v < 60) return CORRIDORS;
        if (v < 75) return TIGHT;
        if (v < 85) return HALL;
        return ROOMS;
    }

    /** Степень повреждений 0..1 для области 24x24 (у стен и пола независимо). */
    private static float damage(RandomState state, String salt, int x, int z) {
        RandomSource r = random(state, salt, Math.floorDiv(x, 24), Math.floorDiv(z, 24));
        float v = r.nextFloat();
        if (v < 0.10f) return 1.0f;                 // совсем убитый участок
        if (v < 0.35f) return 0.5f + r.nextFloat() * 0.3f;
        return r.nextFloat() * 0.25f;
    }

    private static Block pick(RandomSource r, Block clean, Block[] worn, Block[] damaged, float d) {
        float f = r.nextFloat();
        float pDamaged = d * d * 0.75f;
        float pWorn = 0.06f + d * 0.5f;
        if (f < pDamaged) return damaged[r.nextInt(damaged.length)];
        if (f < pDamaged + pWorn) return worn[r.nextInt(worn.length)];
        return clean;
    }

    // ------------------------------------------------------------------ стены

    private record Walls(boolean west, boolean north, int westDoor, int northDoor) {}

    /** west: стена на x = граница клетки (идёт вдоль z); north: стена на z = граница клетки (идёт вдоль x). */
    private static Walls walls(RandomState state, int zone, int cx, int cz) {
        int cell = CELL[zone];
        RandomSource r = random(state, "maze" + zone, cx, cz);
        switch (zone) {
            case CORRIDORS: {
                boolean alongX = random(state, "axis", Math.floorDiv(cx * cell, REGION),
                        Math.floorDiv(cz * cell, REGION)).nextBoolean();
                boolean side = r.nextFloat() < 0.93f;   // длинные стены вдоль коридора
                boolean cross = r.nextFloat() < 0.03f;  // редкая поперечная стена с проёмом
                int door = 1 + r.nextInt(3);
                return alongX ? new Walls(cross, side, cross ? door : -1, -1)
                              : new Walls(side, cross, -1, cross ? door : -1);
            }
            case ROOMS: {
                boolean west = r.nextFloat() > 0.2f, north = r.nextFloat() > 0.2f;
                return new Walls(west, north, 1 + r.nextInt(cell - 3), 1 + r.nextInt(cell - 3));
            }
            default: { // NORMAL и TIGHT: двоичное дерево, у каждой клетки есть выход на запад или север
                boolean openWest = r.nextBoolean();
                boolean west = !openWest && r.nextFloat() > 0.25f;
                boolean north = openWest && r.nextFloat() > 0.25f;
                int westDoor = -1, northDoor = -1;
                if (zone == NORMAL) {
                    if (openWest && r.nextFloat() < 0.3f) { west = true; westDoor = 1 + r.nextInt(3); }
                    if (!openWest && r.nextFloat() < 0.3f) { north = true; northDoor = 1 + r.nextInt(3); }
                }
                return new Walls(west, north, westDoor, northDoor);
            }
        }
    }

    private static boolean solid(boolean wall, int door, int pos) {
        return wall && (door < 0 || (pos != door && pos != door + 1)); // проём шириной 2
    }

    private static boolean isWall(RandomState state, int x, int z) {
        // Вдоль границ зон часть стен убираем, чтобы зоны не оказывались запертыми
        int bx = Math.floorMod(x, REGION), bz = Math.floorMod(z, REGION);
        if (bx < 2 || bx >= REGION - 2 || bz < 2 || bz >= REGION - 2) {
            if (random(state, "edge", Math.floorDiv(x, 8), Math.floorDiv(z, 8)).nextFloat() < 0.6f) return false;
        }
        int zone = zone(state, x, z);
        int cell = CELL[zone];
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        int lx = Math.floorMod(x, cell), lz = Math.floorMod(z, cell);

        if (zone == HALL) { // зал с колоннами 2x2
            return lx < 2 && lz < 2 && random(state, "pillar", cx, cz).nextFloat() < 0.85f;
        }
        if (lx != 0 && lz != 0) return false;
        Walls here = walls(state, zone, cx, cz);
        if (lx == 0 && lz == 0) { // угловой столб
            return here.west() || here.north()
                    || walls(state, zone, cx - 1, cz).north() || walls(state, zone, cx, cz - 1).west();
        }
        return lx == 0 ? solid(here.west(), here.westDoor(), lz) : solid(here.north(), here.northDoor(), lx);
    }

    // ------------------------------------------------------------------ плинтусы

    private static final Map<String, Block> BOARDS = new ConcurrentHashMap<>();

    private static Direction rotate(Direction d, int steps) {
        for (int i = 0; i < steps; i++) d = d.getClockWise();
        return d;
    }

    private static BlockState board(String path, Direction facing) {
        Block block = BOARDS.computeIfAbsent(path, p ->
                BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("aestheticedges", p)));
        if (block == Blocks.AIR) return null;
        BlockState s = block.defaultBlockState();
        for (Property<?> p : block.defaultBlockState().getProperties()) {
            if (p.getName().equals("facing") && p.getValueClass() == Direction.class) {
                @SuppressWarnings("unchecked") Property<Direction> dp = (Property<Direction>) p;
                if (dp.getPossibleValues().contains(facing)) s = s.setValue(dp, facing);
            }
        }
        return s;
    }

    private static final Direction[] QUADRANT = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    /** Квадрант, где находится стена относительно клетки: 0 = северо-восток, 1 = юго-восток, 2 = юго-запад, 3 = северо-запад. */
    private static int quadrant(boolean east, boolean south) {
        return east ? (south ? 1 : 0) : (south ? 2 : 3);
    }

    private static BlockState baseboard(RandomState state, int x, int z) {
        boolean n = isWall(state, x, z - 1), s = isWall(state, x, z + 1);
        boolean w = isWall(state, x - 1, z), e = isWall(state, x + 1, z);
        int count = (n ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0) + (e ? 1 : 0);

        if (count == 1) { // прямая стена
            Direction wall = n ? Direction.NORTH : s ? Direction.SOUTH : w ? Direction.WEST : Direction.EAST;
            return board("baseboard_oak", rotate(wall.getOpposite(), STRAIGHT_ROT));
        }
        if (count == 2 && (n || s) && (w || e)) { // внутренний угол
            return board("baseboard_inner_oak", rotate(QUADRANT[quadrant(e, s)], INNER_ROT));
        }
        if (count == 0) { // внешний угол: стена только по диагонали
            boolean ne = isWall(state, x + 1, z - 1), se = isWall(state, x + 1, z + 1);
            boolean sw = isWall(state, x - 1, z + 1), nw = isWall(state, x - 1, z - 1);
            int diagonals = (ne ? 1 : 0) + (se ? 1 : 0) + (sw ? 1 : 0) + (nw ? 1 : 0);
            if (diagonals == 1) {
                return board("baseboard_outer_oak", rotate(QUADRANT[quadrant(ne || se, se || sw)], OUTER_ROT));
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ колонка блоков

    private BlockState[] column(RandomState state, int x, int z) {
        BlockState[] col = new BlockState[CEILING_Y + 2];
        Arrays.fill(col, Blocks.AIR.defaultBlockState());
        RandomSource r = random(state, "decor", x, z);
        boolean wall = isWall(state, x, z);

        col[FLOOR_Y - 1] = Blocks.BEDROCK.defaultBlockState();
        float floorDamage = damage(state, "floordmg", x, z);
        col[FLOOR_Y] = pick(r, ModBlocks.CARPET_CLEAN, ModBlocks.CARPET_WORN, ModBlocks.CARPET_DAMAGED, floorDamage)
                .defaultBlockState();

        if (wall) {
            float wallDamage = damage(state, "walldmg", x, z);
            for (int y = FLOOR_Y + 1; y < CEILING_Y; y++) {
                col[y] = pick(r, ModBlocks.WALL_CLEAN, ModBlocks.WALL_WORN, ModBlocks.WALL_DAMAGED, wallDamage)
                        .defaultBlockState();
            }
        } else {
            BlockState board = baseboard(state, x, z);
            if (board != null) col[FLOOR_Y + 1] = board;
        }

        // потолок: панели 2x2 раз в 6 блоков, в тёмных зонах большинство не работает
        col[CEILING_Y] = ModBlocks.CEILING_TILE.defaultBlockState();
        int lx = Math.floorMod(x, 6), lz = Math.floorMod(z, 6);
        if ((lx == 2 || lx == 3) && (lz == 2 || lz == 3)) {
            float v = random(state, "dark", Math.floorDiv(x, 40), Math.floorDiv(z, 40)).nextFloat();
            float off = v < 0.12f ? 0.97f : v < 0.30f ? 0.35f : 0.03f;
            boolean broken = random(state, "lamp", Math.floorDiv(x, 6), Math.floorDiv(z, 6)).nextFloat() < off;
            col[CEILING_Y] = (broken ? ModBlocks.LAMP_OFF : ModBlocks.LAMP_ON).defaultBlockState();
        }
        col[CEILING_Y + 1] = Blocks.BEDROCK.defaultBlockState();
        return col;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState state,
                                                        StructureManager structures, ChunkAccess chunk) {
        Heightmap ocean = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                BlockState[] col = column(state, chunk.getPos().getMinBlockX() + dx, chunk.getPos().getMinBlockZ() + dz);
                for (int y = 0; y < col.length; y++) {
                    if (col[y].isAir()) continue;
                    chunk.setBlockState(pos.set(dx, y, dz), col[y], false);
                    ocean.update(dx, y, dz, col[y]);
                    surface.update(dx, y, dz, col[y]);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState state) {
        return CEILING_Y + 2;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState state) {
        return new NoiseColumn(0, column(state, x, z));
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState state, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState state, ChunkAccess chunk) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {}

    @Override
    public int getGenDepth() { return 128; }

    @Override
    public int getSeaLevel() { return 0; }

    @Override
    public int getMinY() { return 0; }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState state, BlockPos pos) {}
}
