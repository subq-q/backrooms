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
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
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
    private static final int CEILING_Y = FLOOR_Y + 5;
    /** Запас колонки под рельеф Absurd_Relief: пол вниз до 11, потолок вверх до 14 блоков. */
    private static final int RELIEF_DOWN = 11, RELIEF_UP = 14, TOP = CEILING_Y + 2 + RELIEF_UP;
     // 4 блока воздуха между полом и потолком

    // ---- Настройки поворота плинтусов Aesthetic Edges (0..3 шага по 90 градусов) ----
    public static volatile int straightRot = 2;
    public static volatile int innerRot = 0;
    public static volatile int outerRot = 0;
    // карнизы curbstone в арках: повороты подбираются командой /backrooms rot curbstraight|curbinner|curbouter, curbswap 1 меняет inner/outer местами
    public static volatile int curbStraightRot = 2;
    public static volatile int curbInnerRot = 0;
    public static volatile int curbOuterRot = 0;
    public static volatile boolean curbSwap = false;

    private static final int REGION = 48; // размер зоны; кратен 3, 6, 8 и 12

    // типы зон
    private static final int NORMAL = 0, CORRIDORS = 1, TIGHT = 2, HALL = 3, ROOMS = 4, NARROW = 5;
    private static final int[] CELL = {6, 6, 3, 8, 12, 4}; // размер клетки лабиринта в зоне
    private static final int NONE = -10;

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
        if (v < 28) return NORMAL;
        if (v < 38) return CORRIDORS;
        if (v < 63) return TIGHT;     // проходы по 2 блока
        if (v < 70) return HALL;
        if (v < 80) return ROOMS;
        return NARROW;                // проходы по 3 блока
    }

    /**
     * Круглое пятно: 0 вне пятна и до 1 в центре. Центры лежат в клетках cell x cell,
     * радиус не больше cell, поэтому достаточно проверить 9 соседних клеток.
     */
    private static float blob(RandomState state, String salt, int cell, float presence,
                              int rMin, int rMax, int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        float best = -1f;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx, gz = cz + dz;
                RandomSource r = random(state, salt, gx, gz);
                if (r.nextFloat() >= presence) continue;
                int centerX = gx * cell + r.nextInt(cell), centerZ = gz * cell + r.nextInt(cell);
                int radius = rMin + r.nextInt(rMax - rMin + 1);
                double dist = Math.sqrt((double) (x - centerX) * (x - centerX) + (double) (z - centerZ) * (z - centerZ));
                best = Math.max(best, (float) (1.0 - dist / radius));
            }
        }
        return best;
    }

    /** Стадия износа 0..3 по значению пятна: 0 = чисто, 3 = центр зоны. */
    private static int stageOf(float f) {
        return f > 0.62f ? 3 : f > 0.30f ? 2 : f > 0.02f ? 1 : 0;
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
                boolean cross = r.nextFloat() < 0.08f;  // редкая поперечная стена с проёмом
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

    /** Двери кольцевой стены зала: [запад1, запад2, север1, север2, восток1, восток2, юг1, юг2], NONE = нет. */
    private static int[] hallDoors(RandomState state, int rx, int rz) {
        RandomSource r = random(state, "halldoor", rx, rz);
        float[] chance = {0.6f, 0.6f, 0.35f, 0.35f};
        int[] doors = new int[8];
        boolean any = false;
        for (int i = 0; i < 4; i++) {
            boolean has = r.nextFloat() < chance[i];
            doors[2 * i] = has ? 2 + r.nextInt(42) : NONE;
            doors[2 * i + 1] = has && r.nextFloat() < 0.25f ? 2 + r.nextInt(42) : NONE;
            any |= has;
        }
        if (!any) doors[0] = 2 + r.nextInt(42);
        return doors;
    }

    /** Зал обнесён стеной по границе зоны с 1-2 дверями шириной 2; двери соседних залов почти никогда не совпадают. */
    private static boolean hallWall(RandomState state, int x, int z, int bx, int bz) {
        boolean west = bx == 0, east = bx == REGION - 1, north = bz == 0, south = bz == REGION - 1;
        if ((west || east) && (north || south)) return true; // углы
        if (west || east || north || south) {
            int[] d = hallDoors(state, Math.floorDiv(x, REGION), Math.floorDiv(z, REGION));
            int i = west ? 0 : north ? 2 : east ? 4 : 6;
            int pos = (west || east) ? bz : bx;
            return !(pos == d[i] || pos == d[i] + 1 || pos == d[i + 1] || pos == d[i + 1] + 1);
        }
        // колонны 2x2, у стены оставляем свободную дорожку
        int cx = Math.floorDiv(x, 8), cz = Math.floorDiv(z, 8);
        int lx = Math.floorMod(x, 8), lz = Math.floorMod(z, 8);
        return bx >= 3 && bx < REGION - 3 && bz >= 3 && bz < REGION - 3
                && lx < 2 && lz < 2 && random(state, "pillar", cx, cz).nextFloat() < 0.85f;
    }

    private static boolean isWall(RandomState state, int x, int z) {
        int ms = manilaState(state, x, z);
        if (ms != 0) return ms == 1;
        // огромные поля колонн: решётка колонн 3x3 с шагом 9, лабиринта внутри нет
        if (area(state, x, z) == AREA_PILLAR) return fieldWall(state, x, z, false);
        int ar = area(state, x, z);
        if (ar == AREA_CROSS) return fieldWall(state, x, z, true);
        if (ar == AREA_VAST) return vastWall(state, x, z);
        if (ar == AREA_HOLE) return false;   // зал с ямами: стен нет
        int zone = zone(state, x, z);
        // залы с колоннами не заходят на особые области
        if (zone == HALL && ar != AREA_NONE && ar != AREA_BLACK) zone = NORMAL;
        int bx = Math.floorMod(x, REGION), bz = Math.floorMod(z, REGION);
        if (zone == HALL) return hallWall(state, x, z, bx, bz);

        // У границ зон изредка убираем стены, чтобы зоны не оказывались запертыми
        if (bx < 2 || bx >= REGION - 2 || bz < 2 || bz >= REGION - 2) {
            if (random(state, "edge", Math.floorDiv(x, 8), Math.floorDiv(z, 8)).nextFloat() < 0.25f) return false;
        }
        int cell = CELL[zone];
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        int lx = Math.floorMod(x, cell), lz = Math.floorMod(z, cell);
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

    /** Плинтусы нашего мода: стиль 0 = жёлтые обои, 1 = красные, 2 = бледные (арки). */
    private static BlockState baseboard(RandomState state, int x, int z, int style) {
        int row = style == 1 ? 2 : style == 2 ? 1 : 0;   // ряд в ModBlocks.BASEBOARD: 0 жёлтый, 1 бледный, 2 красный
        boolean n = isWall(state, x, z - 1), s = isWall(state, x, z + 1);
        boolean w = isWall(state, x - 1, z), e = isWall(state, x + 1, z);
        int count = (n ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0) + (e ? 1 : 0);

        if (count == 1) { // прямая стена: FACING = сторона, где стена
            Direction wall = n ? Direction.NORTH : s ? Direction.SOUTH : w ? Direction.WEST : Direction.EAST;
            return ModBlocks.BASEBOARD[row][0].defaultBlockState().setValue(BaseboardBlock.FACING, wall);
        }
        if (count == 2 && (n || s) && (w || e)) { // внутренний угол: FACING = NORTH для угла СВ, EAST для ЮВ, SOUTH для ЮЗ, WEST для СЗ
            Direction f = n ? (e ? Direction.NORTH : Direction.WEST) : (e ? Direction.EAST : Direction.SOUTH);
            return ModBlocks.BASEBOARD[row][1].defaultBlockState().setValue(BaseboardBlock.FACING, f);
        }
        if (count == 0) { // внешний угол: стена только по диагонали
            boolean ne = isWall(state, x + 1, z - 1), se = isWall(state, x + 1, z + 1);
            boolean sw = isWall(state, x - 1, z + 1), nw = isWall(state, x - 1, z - 1);
            int diagonals = (ne ? 1 : 0) + (se ? 1 : 0) + (sw ? 1 : 0) + (nw ? 1 : 0);
            if (diagonals == 1) {
                Direction f = ne ? Direction.NORTH : se ? Direction.EAST : sw ? Direction.SOUTH : Direction.WEST;
                return ModBlocks.BASEBOARD[row][2].defaultBlockState().setValue(BaseboardBlock.FACING, f);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ колонка блоков

    // ------------------------------------------------------------------ износ пола и стен

    private static final Direction[] HORIZONTALS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    /** Как blob(), но ещё возвращает вариант текстуры, общий для всей зоны: {значение, вариант 0..4}. */
    private static float[] blobV(RandomState state, String salt, int cell, float presence,
                                 int rMin, int rMax, int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        float best = -1f; int bestV = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx, gz = cz + dz;
                RandomSource r = random(state, salt, gx, gz);
                if (r.nextFloat() >= presence) continue;
                int centerX = gx * cell + r.nextInt(cell), centerZ = gz * cell + r.nextInt(cell);
                int radius = rMin + r.nextInt(rMax - rMin + 1);
                int variant = r.nextInt(5);
                double dist = Math.sqrt((double) (x - centerX) * (x - centerX) + (double) (z - centerZ) * (z - centerZ));
                float v = (float) (1.0 - dist / radius);
                if (v > best) { best = v; bestV = variant; }
            }
        }
        return new float[]{best, bestV};
    }

    /** Зона заражения: редкие большие пятна (реже зон темноты). Износ существует только внутри. Возвращает 0..1. */
    private static float infection(RandomState state, int x, int z) {
        float inf = blob(state, "infect", 128, 0.18f, 16, 36, x, z);
        if (inf <= 0f) return 0f;
        if (redLevel(state, x, z) > 0 || archZone(state, x, z)) return 0f;   // в красных комнатах и арках износа нет
        return Math.min(1f, 0.35f + inf * 1.5f);
    }

    /** Износ пола: стадия * 8 + вариант; 0 = чисто. Вариант случаен для каждого блока. */
    private static int floorInfo(RandomState state, int x, int z) {
        float inf = infection(state, x, z);
        if (inf <= 0f) return 0;
        float[] b = blobV(state, "floordecay", 24, 0.55f, 3, 8, x, z);
        if (b[0] < -0.3f) return 0;
        float f = (b[0] + (random(state, "fjit", x, z).nextFloat() - 0.5f) * 0.12f) * inf;
        int st = stageOf(f);
        return st == 0 ? 0 : st * 8 + random(state, "fvar", x, z).nextInt(5);
    }

    /** Край затухает, если сосед изношен слабее или это другая текстура той же стадии. */
    private static boolean fades(int mine, int other) {
        int ms = mine >> 3, os = other >> 3;
        return os < ms;
    }

    private static BlockState floorBlock(RandomState state, int x, int z) {
        int info = floorInfo(state, x, z);
        if (info == 0) return ModBlocks.CARPET_CLEAN.defaultBlockState();
        return ModBlocks.CARPET_DECAY[(info >> 3) - 1].defaultBlockState()
                .setValue(FloorDecayBlock.VARIANT, info & 7)
                .setValue(FloorDecayBlock.NORTH, fades(info, floorInfo(state, x, z - 1)))
                .setValue(FloorDecayBlock.SOUTH, fades(info, floorInfo(state, x, z + 1)))
                .setValue(FloorDecayBlock.WEST, fades(info, floorInfo(state, x - 1, z)))
                .setValue(FloorDecayBlock.EAST, fades(info, floorInfo(state, x + 1, z)));
    }

    /** Пятно износа на одной стороне стены: {значение, вариант}. Вдоль стены радиус 5..14, по высоте 2..3.5. */
    private static float[] wallField(RandomState state, Direction face, int u, int perp, int y) {
        int cell = 30;
        int cu = Math.floorDiv(u, cell);
        int line = perp * 4 + face.get2DDataValue();
        float best = -1f; int bestV = 0;
        for (int d = -1; d <= 1; d++) {
            RandomSource r = random(state, "walldecay", cu + d, line);
            if (r.nextFloat() >= 0.45f) continue;
            int centerU = (cu + d) * cell + r.nextInt(cell);
            float radU = 5 + r.nextInt(10);
            float centerY = FLOOR_Y + 2.5f + r.nextFloat() * 1.5f;
            float radY = 2.0f + r.nextFloat() * 1.5f;
            int variant = r.nextInt(5);
            double du = (u - centerU) / radU, dy = (y - centerY) / radY;
            float v = (float) (1.0 - Math.sqrt(du * du + dy * dy));
            if (v > best) { best = v; bestV = variant; }
        }
        return new float[]{best, bestV};
    }

    private static Direction firstWallDir(RandomState state, int x, int z) {
        for (Direction d : HORIZONTALS) {
            if (isWall(state, x + d.getStepX(), z + d.getStepZ())) return d;
        }
        return null;
    }

    private static boolean lampSpot(int x, int z) {
        int lx = Math.floorMod(x, 6), lz = Math.floorMod(z, 6);
        return (lx == 2 || lx == 3) && (lz == 2 || lz == 3);
    }

    /** Зона полной темноты, тёмные участки и случайные перегоревшие лампы. */
    private static boolean lampBroken(RandomState state, int x, int z) {
        int lampX = Math.floorDiv(x, 6) * 6 + 3, lampZ = Math.floorDiv(z, 6) * 6 + 3;
        float black = area(state, lampX, lampZ) == AREA_BLACK ? blob(state, "blackout", 80, 0.20f, 10, 28, lampX, lampZ) : -1f;
        float v = random(state, "dark", Math.floorDiv(x, 40), Math.floorDiv(z, 40)).nextFloat();
        float off = black > 0.12f ? 1.0f : black > 0 ? 0.7f : v < 0.25f ? 0.35f : 0.03f;
        return random(state, "lamp", Math.floorDiv(x, 6), Math.floorDiv(z, 6)).nextFloat() < off;
    }

    /** Расстояние до края ближайшего пятна (отрицательное внутри); 999, если пятен рядом нет. Те же случайные числа, что в blob(). */
    private static double edgeDist(RandomState state, String salt, int cell, float presence,
                                   int rMin, int rMax, int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        double best = 999;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx, gz = cz + dz;
                RandomSource r = random(state, salt, gx, gz);
                if (r.nextFloat() >= presence) continue;
                int centerX = gx * cell + r.nextInt(cell), centerZ = gz * cell + r.nextInt(cell);
                int radius = rMin + r.nextInt(rMax - rMin + 1);
                double dist = Math.sqrt((double) (x - centerX) * (x - centerX) + (double) (z - centerZ) * (z - centerZ));
                best = Math.min(best, dist - radius);
            }
        }
        return best;
    }

    /** Свет лампы: всегда 15 (плавное затухание у зон темноты убрано; в самих зонах лампы просто не горят). */
    private static int lampLevel(RandomState state, int x, int z) {
        return 15;
    }

    private static boolean hasLightBlock(RandomState state, int x, int z) {
        return lampSpot(x, z) && !lampBroken(state, x, z);
    }

    /** Износ панели на стене в (x,y,z), обращённой к face: стадия * 8 + вариант; 0 = панели нет. */
    private static int wallDecalInfo(RandomState state, int x, int y, int z, Direction face) {
        if (y < FLOOR_Y + 2 || y > CEILING_Y - 1) return 0;   // нижний ряд занят плинтусом
        if (isWall(state, x, z)) return 0;
        if (firstWallDir(state, x, z) != face.getOpposite()) return 0;
        if (y == CEILING_Y - 1 && hasLightBlock(state, x, z)) return 0; // там блок света
        boolean alongX = face == Direction.NORTH || face == Direction.SOUTH;
        float inf = infection(state, x, z);
        if (inf <= 0f) return 0;
        float[] b = wallField(state, face, alongX ? x : z, alongX ? z : x, y);
        if (b[0] < -0.3f) return 0;
        float f = (b[0] + (random(state, "wjit", x + y * 7919, z).nextFloat() - 0.5f) * 0.12f) * inf;
        int st = stageOf(f);
        return st == 0 ? 0 : st * 8 + random(state, "wvar", x + y * 7919, z).nextInt(5);
    }

    private static BlockState wallDecal(RandomState state, int x, int y, int z, Direction face) {
        int info = wallDecalInfo(state, x, y, z, face);
        if (info == 0) return null;
        Direction left = face.getClockWise(), right = face.getCounterClockWise();
        return ModBlocks.WALL_DECAY[(info >> 3) - 1].defaultBlockState()
                .setValue(WallDecalBlock.FACING, face)
                .setValue(WallDecalBlock.VARIANT, info & 7)
                .setValue(WallDecalBlock.TOP, fades(info, wallDecalInfo(state, x, y + 1, z, face)))
                .setValue(WallDecalBlock.BOTTOM, fades(info, wallDecalInfo(state, x, y - 1, z, face)))
                .setValue(WallDecalBlock.LEFT, fades(info, wallDecalInfo(state, x + left.getStepX(), y, z + left.getStepZ(), face)))
                .setValue(WallDecalBlock.RIGHT, fades(info, wallDecalInfo(state, x + right.getStepX(), y, z + right.getStepZ(), face)));
    }

    // ------------------------------------------------------------------ колонка блоков

    // ------------------------------------------------------------------ фаза 1: особые места

    /** Поля колонн: редкие огромные залы с решёткой колонн. */
    private static float pillarField(RandomState state, int x, int z) {
        return blob(state, "pillarfield", 192, 0.12f, 34, 64, x, z);
    }

    private static float archField(RandomState state, int x, int z) {
        return blob(state, "arch", 96, 0.10f, 26, 46, x, z);
    }

    /** Арочные зоны: бледные стены с арочными окнами и глубоким ковром. */
    private static boolean archZone(RandomState state, int x, int z) {
        return area(state, x, z) == AREA_ARCH;
    }

    /** Красная комната: центр и радиус ядра. */
    public record Red(int cx, int cz, int r) {}

    /** Ближайшая красная комната, у которой точка попадает в ядро или в кольцо предупреждения (14 блоков). */
    public static Red redRoomAt(RandomState state, int x, int z) {
        int cell = 160;
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        Red best = null; double bestK = 2;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx, gz = cz + dz;
                RandomSource r = random(state, "redroom", gx, gz);
                if (r.nextFloat() >= 0.04f) continue;
                int centerX = gx * cell + r.nextInt(cell), centerZ = gz * cell + r.nextInt(cell);
                int radius = 28 + r.nextInt(17);
                double dist = Math.sqrt((double) (x - centerX) * (x - centerX) + (double) (z - centerZ) * (z - centerZ));
                double k = dist / (radius + 20);
                if (k <= 1 && k < bestK) { bestK = k; best = new Red(centerX, centerZ, radius); }
            }
        }
        return best;
    }

    private static boolean matches(RandomState state, String type, int x, int z) {
        switch (type) {
            case "manila": return manilaRoomAt(state, x, z) != null;
            case "arch": return area(state, x, z) == AREA_ARCH && archField(state, x, z) > 0.25f;
            case "pillars": return area(state, x, z) == AREA_PILLAR && pillarField(state, x, z) > 0.3f;
            case "holes": return area(state, x, z) == AREA_HOLE && holeField(state, x, z) > 0.3f;
            case "vast": return blob(state, "vast", 160, 0.04f, 50, 90, x, z) > 0.3f && area(state, x, z) == AREA_VAST;
            case "absurd": return blob(state, "absurd", 160, 0.0067f, 24, 42, x, z) > 0.3f && area(state, x, z) == AREA_ABSURD;
            case "cross": return blob(state, "crossfield", 192, 0.113f, 40, 70, x, z) > 0.3f && area(state, x, z) == AREA_CROSS;
            case "red": {
                Red red = redRoomAt(state, x, z);
                return red != null && Math.hypot(x - red.cx(), z - red.cz()) < red.r() * 0.7;
            }
            default: return false;
        }
    }

    /** Ближайшее место заданного типа по квадратным кольцам вокруг точки, или null. */
    public static int[] locate(RandomState state, String type, int px, int pz, int maxR) {
        if (type.equals("flicker") || type.equals("exit")) return locateFlicker(state, px, pz, maxR);
        for (int r = 0; r <= maxR; r += 8) {
            for (int d = -r; d <= r; d += 8) {
                if (matches(state, type, px + d, pz - r)) return new int[]{px + d, pz - r};
                if (r > 0) {
                    if (matches(state, type, px + d, pz + r)) return new int[]{px + d, pz + r};
                    if (d != -r && d != r) {
                        if (matches(state, type, px - r, pz + d)) return new int[]{px - r, pz + d};
                        if (matches(state, type, px + r, pz + d)) return new int[]{px + r, pz + d};
                    }
                }
            }
        }
        return null;
    }

    /** 0 = нет, 1 = кольцо предупреждения (липкий ковёр, облезающие обои), 2 = ядро красной комнаты. */
    private static int redLevelRaw(RandomState state, int x, int z) {
        Red red = redRoomAt(state, x, z);
        if (red == null) return 0;
        double dist = Math.sqrt((double) (x - red.cx()) * (x - red.cx()) + (double) (z - red.cz()) * (z - red.cz()));
        return dist <= red.r() ? 2 : 1;
    }

    private static int redLevel(RandomState state, int x, int z) {
        int a = area(state, x, z);
        return a == AREA_RED_CORE ? 2 : a == AREA_RED_HALO ? 1 : 0;
    }

    // ---- непересекающиеся области: красная > vast > absurd > арка > колонны > кресты > ямы > темнота, между ними зазор 8 блоков
    private static final int AREA_NONE = 0, AREA_RED_HALO = 1, AREA_RED_CORE = 2, AREA_ARCH = 3,
            AREA_PILLAR = 4, AREA_HOLE = 5, AREA_BLACK = 6, AREA_VAST = 7, AREA_ABSURD = 8, AREA_CROSS = 9;
    private static final double MARGIN = 8;

    private static final class AreaCache {
        RandomState state;
        final int[] xs = new int[8192], zs = new int[8192], vals = new int[8192];
        final boolean[] has = new boolean[8192];
    }

    private static final ThreadLocal<AreaCache> AREA_CACHE = ThreadLocal.withInitial(AreaCache::new);

    /** Какая особая область в точке (с кэшем, так как вызывается очень часто). */
    private static int area(RandomState state, int x, int z) {
        AreaCache c = AREA_CACHE.get();
        if (c.state != state) {
            Arrays.fill(c.has, false);
            c.state = state;
        }
        int i = ((x * 73856093) ^ (z * 19349663)) & 8191;
        if (c.has[i] && c.xs[i] == x && c.zs[i] == z) return c.vals[i];
        int v = computeArea(state, x, z);
        c.has[i] = true;
        c.xs[i] = x;
        c.zs[i] = z;
        c.vals[i] = v;
        return v;
    }

    private static int computeArea(RandomState state, int x, int z) {
        int red = redLevelRaw(state, x, z);
        if (red > 0) return red == 2 ? AREA_RED_CORE : AREA_RED_HALO;
        if (edgeDist(state, "redroom", 160, 0.04f, 28, 44, x, z) - 20 < MARGIN) return AREA_NONE;
        double d = edgeDist(state, "vast", 160, 0.04f, 50, 90, x, z);
        if (d < 0) return AREA_VAST;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "absurd", 160, 0.0067f, 24, 42, x, z);
        if (d < 0) return AREA_ABSURD;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "arch", 96, 0.10f, 26, 46, x, z);
        if (d < 0) return AREA_ARCH;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "pillarfield", 192, 0.12f, 34, 64, x, z);
        if (d < 0) return AREA_PILLAR;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "crossfield", 192, 0.113f, 40, 70, x, z);
        if (d < 0) return AREA_CROSS;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "holes", 96, 0.147f, 10, 20, x, z);
        if (d < 0) return AREA_HOLE;
        if (d < MARGIN) return AREA_NONE;
        d = edgeDist(state, "blackout", 80, 0.20f, 10, 28, x, z);
        return d < 0 ? AREA_BLACK : AREA_NONE;
    }

    /** Ближайшее пятно: {центр x, центр z, радиус, ячейка x, ячейка z, вариант}; те же случайные числа, что в edgeDist/blobV. */
    private static int[] blobAt(RandomState state, String salt, int cell, float presence,
                                int rMin, int rMax, int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        int[] best = null;
        double bestD = 1e9;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx, gz = cz + dz;
                RandomSource r = random(state, salt, gx, gz);
                if (r.nextFloat() >= presence) continue;
                int centerX = gx * cell + r.nextInt(cell), centerZ = gz * cell + r.nextInt(cell);
                int radius = rMin + r.nextInt(rMax - rMin + 1);
                int variant = r.nextInt(5);
                double d = Math.sqrt((double) (x - centerX) * (x - centerX) + (double) (z - centerZ) * (z - centerZ)) - radius;
                if (d < bestD) { bestD = d; best = new int[]{centerX, centerZ, radius, gx, gz, variant}; }
            }
        }
        return best;
    }

    /** Вход в стену вокруг области: 2-3 прохода шириной около 5 блоков. */
    private static boolean gate(RandomState state, String salt, int[] b, int x, int z) {
        RandomSource rr = random(state, salt + "gate", b[3], b[4]);
        double a0 = rr.nextFloat() * Math.PI * 2;
        int n = 2 + rr.nextInt(2);
        double ang = Math.atan2(z - b[1], x - b[0]);
        for (int i = 0; i < n; i++) {
            double a = a0 + i * Math.PI * 2 / n + (rr.nextFloat() - 0.5) * 0.6;
            double diff = Math.abs(Math.IEEEremainder(ang - a, Math.PI * 2));
            if (diff * b[2] <= 2.5) return true;
        }
        return false;
    }

    /**
     * Поле колонн или крестов. По краю кольцо стены толщиной 2 с 2-3 входами, внутри свободная дорожка, дальше решётка.
     * Вариант 0..1 из 5 (40%) = мелкая решётка: колонны 2x2 с шагом 7 или кресты из 5 блоков с шагом 7.
     */
    private static boolean fieldWall(RandomState state, int x, int z, boolean cross) {
        String salt = cross ? "crossfield" : "pillarfield";
        int[] b = cross ? blobAt(state, salt, 192, 0.113f, 40, 70, x, z) : blobAt(state, salt, 192, 0.12f, 34, 64, x, z);
        if (b == null) return false;
        double d = Math.hypot(x - b[0], z - b[1]) - b[2];
        if (d >= -2) return !gate(state, salt, b, x, z);
        if (d >= -4) return false;
        boolean small = b[5] < 2;
        if (cross) {
            if (small) {
                int lx = Math.floorMod(x, 7), lz = Math.floorMod(z, 7);
                boolean plus = (lx == 3 && lz >= 2 && lz <= 4) || (lz == 3 && lx >= 2 && lx <= 4);
                return plus && random(state, "cross7", Math.floorDiv(x, 7), Math.floorDiv(z, 7)).nextFloat() < 0.9f;
            }
            int lx = Math.floorMod(x, 14), lz = Math.floorMod(z, 14);
            boolean bar = (lx >= 5 && lx <= 7 && lz >= 1 && lz <= 11) || (lz >= 5 && lz <= 7 && lx >= 1 && lx <= 11);
            return bar && random(state, "cross14", Math.floorDiv(x, 14), Math.floorDiv(z, 14)).nextFloat() < 0.9f;
        }
        if (small) {
            return Math.floorMod(x, 7) < 2 && Math.floorMod(z, 7) < 2
                    && random(state, "pil7", Math.floorDiv(x, 7), Math.floorDiv(z, 7)).nextFloat() < 0.9f;
        }
        return Math.floorMod(x, 9) < 3 && Math.floorMod(z, 9) < 3
                && random(state, "pil9", Math.floorDiv(x, 9), Math.floorDiv(z, 9)).nextFloat() < 0.92f;
    }

    /** Vast Space: открытое пространство, внутри 2-3 одиночные прямые стены (длина 10..32). */
    private static boolean vastWall(RandomState state, int x, int z) {
        int cell = 160, gx0 = Math.floorDiv(x, cell), gz0 = Math.floorDiv(z, cell);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = gx0 + dx, gz = gz0 + dz;
                RandomSource r = random(state, "vast", gx, gz);
                if (r.nextFloat() >= 0.04f) continue;
                int cx = gx * cell + r.nextInt(cell), cz = gz * cell + r.nextInt(cell);
                int radius = 50 + r.nextInt(41);
                if (Math.hypot(x - cx, z - cz) > radius) continue;
                RandomSource w = random(state, "vastwall", gx, gz);
                int n = 2 + w.nextInt(2);
                for (int i = 0; i < n; i++) {
                    boolean alongX = w.nextBoolean();
                    int len = 10 + w.nextInt(23);
                    int perpPos = (alongX ? cz : cx) + (int) ((w.nextFloat() - 0.5f) * radius);
                    int u0 = (alongX ? cx : cz) + (int) ((w.nextFloat() - 0.5f) * radius * 0.8f) - len / 2;
                    int u = alongX ? x : z, p = alongX ? z : x;
                    if (p == perpPos && u >= u0 && u < u0 + len) return true;
                }
            }
        }
        return false;
    }

    /** Сглаженный шум 0..1 с шагом scale блоков. */
    private static double vnoise(RandomState state, String salt, int x, int z, int scale) {
        double fx = (double) x / scale, fz = (double) z / scale;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = random(state, salt, ix, iz).nextFloat(), b = random(state, salt, ix + 1, iz).nextFloat();
        double c = random(state, salt, ix, iz + 1).nextFloat(), d = random(state, salt, ix + 1, iz + 1).nextFloat();
        return (a + (b - a) * tx) * (1 - tz) + (c + (d - c) * tx) * tz;
    }

    /** Absurd_Relief: {сдвиг пола, сдвиг потолка}; к краю области плавно затухает в 0, потолок не ниже пола + 4 воздуха. */
    private static int[] relief(RandomState state, int x, int z) {
        if (area(state, x, z) != AREA_ABSURD) return new int[]{0, 0};
        double sd = edgeDist(state, "absurd", 160, 0.0067f, 24, 42, x, z);
        double amp = Math.min(1.0, Math.max(0.0, -sd / 10.0));
        double f = (vnoise(state, "rf1", x, z, 12) - 0.5) * 20 + (vnoise(state, "rf2", x, z, 6) - 0.5) * 6;
        double c = (vnoise(state, "rc1", x, z, 11) - 0.5) * 20 + (vnoise(state, "rc2", x, z, 5) - 0.5) * 6 + 3;
        int fo = Math.max(-RELIEF_DOWN, Math.min(RELIEF_DOWN, (int) Math.round(f * amp)));
        int co = Math.max(-RELIEF_DOWN, Math.min(RELIEF_UP, (int) Math.round(c * amp)));
        return new int[]{fo, Math.max(co, fo)};
    }

    /** Высота пола в точке (для телепорта). */
    public static int floorAt(RandomState state, int x, int z) {
        return FLOOR_Y + relief(state, x, z)[0];
    }

    /** Пустые залы с решёткой ям: {значение, вариант}; вариант 0 = крупные ямы 3x3. */
    private static float[] holeFieldV(RandomState state, int x, int z) {
        return blobV(state, "holes", 96, 0.147f, 10, 20, x, z);
    }

    private static float holeField(RandomState state, int x, int z) {
        return holeFieldV(state, x, z)[0];
    }

    /** Ямы 2x2 с шагом 5 или (иногда) 3x3 с шагом 4; яма есть, только если вокруг неё нет стен. */
    private static boolean isHole(RandomState state, int x, int z) {
        if (area(state, x, z) != AREA_HOLE) return false;
        float[] hf = holeFieldV(state, x, z);
        boolean big = (int) hf[1] == 0;
        int period = big ? 4 : 5, size = big ? 3 : 2;
        if (Math.floorMod(x, period) >= size || Math.floorMod(z, period) >= size) return false;
        int ox = x - Math.floorMod(x, period), oz = z - Math.floorMod(z, period);
        for (int dx = -1; dx <= size; dx++) {
            for (int dz = -1; dz <= size; dz++) {
                if (isWall(state, ox + dx, oz + dz)) return false;
            }
        }
        return redLevel(state, x, z) == 0;
    }

    private static boolean nextToHole(RandomState state, int x, int z) {
        return isHole(state, x + 1, z) || isHole(state, x - 1, z) || isHole(state, x, z + 1) || isHole(state, x, z - 1);
    }

    /** Зона полной темноты: пол чуть ниже. */
    private static boolean recessed(RandomState state, int x, int z) {
        if (area(state, x, z) != AREA_BLACK || blob(state, "blackout", 80, 0.20f, 10, 28, x, z) <= 0.25f) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (isWall(state, x + dx, z + dz)) return false;
            }
        }
        return true;
    }

    private static boolean fluidFull(RandomState state, int x, int z) {
        return recessed(state, x, z)
                && random(state, "fluid", Math.floorDiv(x, 12), Math.floorDiv(z, 12)).nextFloat() < 0.5f;
    }

    private static final int ST_ARCADE = 0, ST_WINDOW = 1, ST_GRAND = 2, ST_DOOR = 3, ST_SLIT = 4;

    /** Подходит ли отрезок стены: все клетки стена и тонкие (по бокам нет стен). */
    private static boolean thinRun(RandomState state, boolean alongX, int from, int len, int perp, int clear) {
        for (int k = 0; k < len; k++) {
            int cx = alongX ? from + k : perp, cz = alongX ? perp : from + k;
            if (!isWall(state, cx, cz)) return false;
            for (int c = 1; c <= clear; c++) {
                if (isWall(state, cx + (alongX ? 0 : c), cz + (alongX ? c : 0))
                        || isWall(state, cx - (alongX ? 0 : c), cz - (alongX ? c : 0))) return false;
            }
        }
        return true;
    }

    /** Стиль сегмента стены (6 клеток): доминирующий стиль задаёт вариант арочной зоны. -1 = простая стена. */
    private static int archStyle(RandomState state, int bx, int bz, float r1, float r2) {
        int variant = (int) blobV(state, "arch", 96, 0.10f, 26, 46, bx, bz)[1];
        int dom = switch (variant) {
            case 0 -> ST_ARCADE;
            case 1 -> ST_WINDOW;
            case 2 -> ST_GRAND;
            case 3 -> r2 < 0.5f ? ST_DOOR : ST_SLIT;
            default -> (int) (r2 * 5) % 5;
        };
        if (r1 < 0.12f) return -1;
        if (r1 < 0.72f) return dom;
        return (int) (r2 * 5) % 5;
    }

    /**
     * Арка в тонкой стене: -1 = нет, иначе (стиль << 8) | (стена вдоль Z ? 128 : 0) | позиция 0..5 в сегменте из 6 клеток.
     * Аркада и окна занимают тройки клеток, остальные стили весь сегмент.
     */
    private static int archInfo(RandomState state, int x, int z) {
        for (int axis = 0; axis < 2; axis++) {
            boolean alongX = axis == 0;
            int u = alongX ? x : z, perp = alongX ? z : x;
            int seg = Math.floorDiv(u, 6), base = seg * 6, local = u - base;
            RandomSource r = random(state, "archsty", seg, perp * 2 + axis);
            float r1 = r.nextFloat(), r2 = r.nextFloat();
            int style = archStyle(state, alongX ? base : x, alongX ? z : base, r1, r2);
            if (style < 0) continue;
            int from = style <= ST_WINDOW ? base + (local / 3) * 3 : base;
            int len = style <= ST_WINDOW ? 3 : 6;
            // проём до пола нужен только там, где с обеих сторон свободно минимум 2 клетки (без узких щелей 1 блок)
            int clear = (style == ST_WINDOW || style == ST_SLIT) ? 1 : 2;
            if (!thinRun(state, alongX, from, len, perp, clear)) continue;
            return (style << 8) | (alongX ? 0 : 128) | local;
        }
        return -1;
    }

    private static BlockState tile(int id, boolean left, boolean zAxis) {
        Direction f = zAxis ? (left ? Direction.EAST : Direction.WEST) : (left ? Direction.NORTH : Direction.SOUTH);
        return ModBlocks.ARCH_TILE.defaultBlockState()
                .setValue(ArchTileBlock.TILE, id).setValue(ArchTileBlock.FACING, f);
    }

    /** Проём доходит до пола (можно пройти): плинтус перед ним не ставим. */
    private static boolean floorOpen(RandomState state, int x, int z) {
        int part = archInfo(state, x, z);
        if (part < 0) return false;
        int style = part >> 8, local = part & 127;
        return switch (style) {
            case ST_ARCADE -> local % 3 != 0;
            case ST_GRAND -> local >= 1 && local <= 4;
            case ST_DOOR -> local == 2 || local == 3;
            default -> false;
        };
    }

    private static boolean nextToArchOpening(RandomState state, int x, int z, boolean diagonals) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx == 0 && dz == 0) || (!diagonals && dx != 0 && dz != 0)) continue;
                int nx = x + dx, nz = z + dz;
                if (area(state, nx, nz) == AREA_ARCH && isWall(state, nx, nz) && floorOpen(state, nx, nz)) return true;
            }
        }
        return false;
    }

    private static boolean isOuterBoard(BlockState b) {
        for (int r = 0; r < 3; r++) if (b.is(ModBlocks.BASEBOARD[r][2])) return true;
        return false;
    }

    /**
     * Вырезает арку в колонке стены; fy = высота пола (ряды стены: fy+1..fy+4).
     * Карниз только под закрытыми арками (окно, узкая бойница): под окном одна плита, а если блок под проёмом стоит на полу, две плиты = полный блок.
     */
    private static void applyArch(BlockState[] col, int style, boolean zAxis, int local, int fy) {
        BlockState air = Blocks.AIR.defaultBlockState();
        int r1 = fy + 1, r2 = fy + 2, r3 = fy + 3, r4 = fy + 4;
        switch (style) {
            case ST_ARCADE, ST_WINDOW -> {
                int k = local % 3;
                if (k == 0) return;
                col[r3] = tile(0, k == 1, zAxis);
                if (style == ST_ARCADE) { col[r1] = air; col[r2] = air; }
                else col[r2] = ModBlocks.ARCH_SILL.defaultBlockState();   // подоконник: одна плита на стене
            }
            case ST_GRAND -> {
                if (local == 0 || local == 5) return;
                boolean left = local <= 2;
                int inner = (local == 2 || local == 3) ? 1 : 0;
                col[r1] = air;
                col[r2] = tile(1 + inner, left, zAxis);
                col[r3] = tile(3 + inner, left, zAxis);
            }
            case ST_DOOR -> {
                if (local == 2 || local == 3) {
                    col[r1] = air; col[r2] = air; col[r3] = air;
                    col[r4] = tile(0, local == 2, zAxis);
                }
            }
            case ST_SLIT -> {
                if (local == 1 || local == 4) {
                    col[r1] = ModBlocks.ARCH_SILL.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);   // стоит на полу: две плиты
                    col[r2] = air; col[r3] = air;
                    col[r4] = tile(5, true, zAxis);
                }
            }
            default -> { }
        }
    }

    /** Пятно жидкости: 2-4 соседние клетки (случайное блуждание от центра). Возвращает тип жидкости или -1. */
    private static int stainType(RandomState state, int x, int z) {
        int gx0 = Math.floorDiv(x, 48), gz0 = Math.floorDiv(z, 48);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = gx0 + dx, gz = gz0 + dz;
                RandomSource r = random(state, "stain", gx, gz);
                if (r.nextFloat() >= 0.56f) continue;
                int px = gx * 48 + 2 + r.nextInt(44), pz = gz * 48 + 2 + r.nextInt(44);
                int roll = r.nextInt(100);
                // миндальная 32, соль 23, солоноватая 23, формалин 10, ДНК 8, боль 4
                int type = roll < 23 ? 0 : roll < 46 ? 1 : roll < 78 ? 2 : roll < 88 ? 4 : roll < 96 ? 5 : 3;
                int n = 2 + r.nextInt(3);
                if (px == x && pz == z) return type;
                for (int i = 1; i < n; i++) {
                    Direction d = HORIZONTALS[r.nextInt(4)];
                    px += d.getStepX();
                    pz += d.getStepZ();
                    if (px == x && pz == z) return type;
                }
            }
        }
        return -1;
    }

    private static BlockState stain(RandomState state, int x, int z) {
        int t = stainType(state, x, z);
        if (t < 0 || area(state, x, z) != AREA_NONE || isWall(state, x, z)) return null;
        return ModBlocks.STAIN[t].defaultBlockState();
    }

    /** Бутылка в тупике (угол закутка или клетка с тремя стенами): 12% таких клеток, из них 15% жидкая боль. */
    private static BlockState bottleAt(RandomState state, int x, int z) {
        RandomSource r = random(state, "bottle", x, z);
        if (r.nextFloat() >= 0.12f) return null;
        boolean n = isWall(state, x, z - 1), s = isWall(state, x, z + 1);
        boolean w = isWall(state, x - 1, z), e = isWall(state, x + 1, z);
        int count = (n ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0) + (e ? 1 : 0);
        boolean corner = count == 2 && (n || s) && (w || e);
        if (!corner && count != 3) return null;
        int free = 0;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) if (!isWall(state, x + dx, z + dz)) free++;
        }
        if (free > 36) return null;
        return (r.nextFloat() < 0.15f ? ModBlocks.BOTTLE_PAIN : ModBlocks.BOTTLE_ALMOND).defaultBlockState();
    }

    private static BlockState surface(RandomState state, int x, int z, int red, boolean arch) {
        if (red == 2) return ModBlocks.CARPET_RED.defaultBlockState();
        BlockState f = floorBlock(state, x, z);
        if (f.is(ModBlocks.CARPET_CLEAN)) {
            if (red == 1) return ModBlocks.CARPET_STICKY.defaultBlockState();
            if (arch) return ModBlocks.CARPET_PLUSH.defaultBlockState();
        }
        return f;
    }

    // ------------------------------------------------------------------ колонка блоков

    /** Манильная комната: один чанк, стены по краю, 4 двери по центрам стен, 4 лампы. */
    private BlockState[] hubColumn(int x, int z) {
        return roomColumn(x - Manila.HUB_X, z - Manila.HUB_Z, true);
    }

    /** Колонка комнаты 16x16. hub: 4 двери; обычная комната: проёмы с запада, востока и юга и одна дверь на севере. */
    private BlockState[] roomColumn(int lx, int lz, boolean hub) {
        BlockState[] col = new BlockState[TOP];
        Arrays.fill(col, Blocks.AIR.defaultBlockState());
        for (int y = 0; y < FLOOR_Y; y++) col[y] = Blocks.BEDROCK.defaultBlockState();
        col[FLOOR_Y] = ModBlocks.FLOOR_MANILA.defaultBlockState();
        boolean ring = lx == 0 || lz == 0 || lx == 15 || lz == 15;
        if (ring) {
            for (int y = FLOOR_Y + 1; y < CEILING_Y; y++) col[y] = ModBlocks.WALL_MANILA.defaultBlockState();
            boolean door = hub ? (((lx == 0 || lx == 15) && lz == 7) || ((lz == 0 || lz == 15) && lx == 7)) : (lz == 0 && lx == 7);
            boolean gap = !hub && (((lx == 0 || lx == 15) && (lz == 7 || lz == 8)) || (lz == 15 && (lx == 7 || lx == 8)));
            if (gap) {
                for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 3; y++) col[y] = Blocks.AIR.defaultBlockState();
            }
            if (door) {
                col[FLOOR_Y + 1] = ModBlocks.MANILA_DOOR.defaultBlockState().setValue(ManilaDoorBlock.UPPER, false);
                col[FLOOR_Y + 2] = ModBlocks.MANILA_DOOR.defaultBlockState().setValue(ManilaDoorBlock.UPPER, true);
            }
        }
        col[CEILING_Y] = ModBlocks.CEILING_MANILA.defaultBlockState();
        if (!ring) {
            // плинтусы по периметру (кроме клеток перед дверями)
            boolean n = lz == 1, so = lz == 14, we = lx == 1, ea = lx == 14;
            boolean doorFront = hub ? ((we && lz == 7) || (ea && lz == 7) || (n && lx == 7) || (so && lx == 7))
                    : (((we || ea) && (lz == 7 || lz == 8)) || (n && lx == 7) || (so && (lx == 7 || lx == 8)));
            if ((n || so || we || ea) && !doorFront) {
                int corners = (n || so) && (we || ea) ? 1 : 0;
                Direction f = corners == 1 ? (n && we ? Direction.WEST : n && ea ? Direction.NORTH : so && ea ? Direction.EAST : Direction.SOUTH)
                        : n ? Direction.NORTH : so ? Direction.SOUTH : we ? Direction.WEST : Direction.EAST;
                col[FLOOR_Y + 1] = ModBlocks.BASEBOARD[3][corners].defaultBlockState().setValue(BaseboardBlock.FACING, f);
            }
            // стол 3x2 в центре (ножки по углам, столешница верхними плитами) и шесть стульев
            if (lx >= 6 && lx <= 8 && (lz == 7 || lz == 8)) {
                boolean leg = (lx == 6 || lx == 8) && true;
                col[FLOOR_Y + 1] = leg ? Blocks.DARK_OAK_FENCE.defaultBlockState()
                        : Blocks.DARK_OAK_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP);
            }
            if (lz == 6 && (lx == 6 || lx == 8)) col[FLOOR_Y + 1] = chair(Direction.SOUTH);
            if (lz == 9 && (lx == 6 || lx == 8)) col[FLOOR_Y + 1] = chair(Direction.NORTH);
            if (lx == 5 && lz == 8) col[FLOOR_Y + 1] = chair(Direction.EAST);
            if (lx == 9 && lz == 7) col[FLOOR_Y + 1] = chair(Direction.WEST);
        }
        if ((lx == 4 || lx == 11) && (lz == 4 || lz == 11)) {
            col[CEILING_Y] = ModBlocks.LAMP_ON.defaultBlockState().setValue(LampBlock.LEVEL, 15);
            col[CEILING_Y - 1] = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15);
        }
        col[CEILING_Y + 1] = Blocks.BEDROCK.defaultBlockState();
        return col;
    }

    private static final class FlickCache {
        RandomState state;
        int cx = Integer.MIN_VALUE, cz;
        int[] pos;
    }

    private static final ThreadLocal<FlickCache> FLICK_CACHE = ThreadLocal.withInitial(FlickCache::new);

    /** Позиция мерцающей стены в ячейке 64x64: клетка стены, у которой есть проход; только в обычном лабиринте. */
    private static int[] flickerPos(RandomState state, int cx, int cz) {
        FlickCache c = FLICK_CACHE.get();
        if (c.state == state && c.cx == cx && c.cz == cz) return c.pos;
        int[] res = null;
        RandomSource r = random(state, "flickwall", cx, cz);
        if (r.nextFloat() < 0.24f) {
            int x = cx * 64 + 4 + r.nextInt(56), z = cz * 64 + 4 + r.nextInt(56);
            if (!Manila.inHub(x, z) && manilaState(state, x, z) == 0 && area(state, x, z) == AREA_NONE && isWall(state, x, z)
                    && (!isWall(state, x + 1, z) || !isWall(state, x - 1, z) || !isWall(state, x, z + 1) || !isWall(state, x, z - 1))) {
                int sx = (isWall(state, x + 1, z) ? 1 : 0) + (isWall(state, x - 1, z) ? 1 : 0);
                int sz = (isWall(state, x, z + 1) ? 1 : 0) + (isWall(state, x, z - 1) ? 1 : 0);
                int axis = sx == 0 && sz == 0 ? 2 : sx >= sz ? 0 : 1;   // 0 = стена идёт вдоль X, 1 = вдоль Z, 2 = одиночный блок
                res = new int[]{x, z, axis};
            }
        }
        c.state = state;
        c.cx = cx;
        c.cz = cz;
        c.pos = res;
        return res;
    }

    private static boolean flickerWallAt(RandomState state, int x, int z) {
        int[] p = flickerPos(state, Math.floorDiv(x, 64), Math.floorDiv(z, 64));
        if (p == null) return false;
        int dx = x - p[0], dz = z - p[1];
        if (dx == 0 && dz == 0) return true;
        if (Math.abs(dx) > 3 || Math.abs(dz) > 3 || p[2] == 2) return false;
        if ((p[2] == 0 && dz != 0) || (p[2] == 1 && dx != 0)) return false;
        // участок стены длиной до 7 клеток: все клетки между якорем и этой должны быть сплошной стеной обычного лабиринта
        int n = Math.max(Math.abs(dx), Math.abs(dz));
        int stx = Integer.signum(dx), stz = Integer.signum(dz);
        for (int i = 1; i <= n; i++) {
            int cx = p[0] + stx * i, cz = p[1] + stz * i;
            if (Manila.inHub(cx, cz) || manilaState(state, cx, cz) != 0 || area(state, cx, cz) != AREA_NONE || !isWall(state, cx, cz)) return false;
        }
        return true;
    }

    /** Можно ли появиться здесь при входе: не в арке, ямах, красной комнате, темноте, абсурде и не рядом с выходом или Манильной комнатой. */
    public static boolean safeSpawn(RandomState state, int x, int z) {
        for (int dx = -12; dx <= 12; dx += 12) {
            for (int dz = -12; dz <= 12; dz += 12) {
                int a = area(state, x + dx, z + dz);
                if (a == AREA_ARCH || a == AREA_HOLE || a == AREA_RED_HALO || a == AREA_RED_CORE || a == AREA_BLACK || a == AREA_ABSURD) return false;
            }
        }
        int fcx = Math.floorDiv(x, 64), fcz = Math.floorDiv(z, 64);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int[] f = flickerPos(state, fcx + dx, fcz + dz);
                if (f != null && Math.hypot(f[0] - x, f[1] - z) < 64) return false;
            }
        }
        int mcx = Math.floorDiv(x, MROOM_CELL), mcz = Math.floorDiv(z, MROOM_CELL);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int[] m = manilaRoomInCell(state, mcx + dx, mcz + dz);
                if (m != null && Math.hypot(m[0] + 8 - x, m[1] + 8 - z) < 64) return false;
            }
        }
        return true;
    }

    /** Ближайшая мерцающая стена: перебор ячеек 64x64 по квадратным кольцам. */
    private static int[] locateFlicker(RandomState state, int px, int pz, int maxR) {
        int pcx = Math.floorDiv(px, 64), pcz = Math.floorDiv(pz, 64);
        for (int k = 0; k <= maxR / 64 + 1; k++) {
            int[] best = null;
            double bd = Double.MAX_VALUE;
            for (int dx = -k; dx <= k; dx++) {
                for (int dz = -k; dz <= k; dz++) {
                    if (Math.abs(dx) != k && Math.abs(dz) != k) continue;
                    int[] p = flickerPos(state, pcx + dx, pcz + dz);
                    if (p == null) continue;
                    double d = Math.hypot(p[0] - px, p[1] - pz);
                    if (d < bd) {
                        bd = d;
                        best = p;
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static final int MROOM_CELL = 192;

    private static final class RoomCache {
        RandomState state;
        int cx = Integer.MIN_VALUE, cz;
        int[] room;
    }

    private static final ThreadLocal<RoomCache> ROOM_CACHE = ThreadLocal.withInitial(RoomCache::new);

    /** Угол {x, z} манильной комнаты в ячейке или null. Комнаты стоят только на обычном лабиринте, не в особых областях. */
    private static int[] manilaRoomInCell(RandomState state, int cx, int cz) {
        RoomCache c = ROOM_CACHE.get();
        if (c.state == state && c.cx == cx && c.cz == cz) return c.room;
        int[] res = null;
        RandomSource r = random(state, "manilaroom", cx, cz);
        if (r.nextFloat() < 0.07f) {
            int ox = cx * MROOM_CELL + 24 + r.nextInt(MROOM_CELL - 64);
            int oz = cz * MROOM_CELL + 24 + r.nextInt(MROOM_CELL - 64);
            boolean nearHub = Math.abs(ox - Manila.HUB_X) < 64 && Math.abs(oz - Manila.HUB_Z) < 64;
            if (!nearHub && area(state, ox + 8, oz + 8) == AREA_NONE && area(state, ox, oz) == AREA_NONE
                    && area(state, ox + 15, oz) == AREA_NONE && area(state, ox, oz + 15) == AREA_NONE
                    && area(state, ox + 15, oz + 15) == AREA_NONE) {
                res = new int[]{ox, oz};
            }
        }
        c.state = state;
        c.cx = cx;
        c.cz = cz;
        c.room = res;
        return res;
    }

    /** Угол комнаты, если точка внутри её квадрата 16x16, иначе null. */
    private static int[] manilaRoomAt(RandomState state, int x, int z) {
        int[] room = manilaRoomInCell(state, Math.floorDiv(x, MROOM_CELL), Math.floorDiv(z, MROOM_CELL));
        if (room == null) return null;
        int lx = x - room[0], lz = z - room[1];
        return lx >= 0 && lx < 16 && lz >= 0 && lz < 16 ? room : null;
    }

    /** 0 = ничего; 1 = стены комнаты (сплошное); 2 = проём или площадка перед ним (проходимо). */
    private static int manilaState(RandomState state, int x, int z) {
        int[] room = manilaRoomInCell(state, Math.floorDiv(x, MROOM_CELL), Math.floorDiv(z, MROOM_CELL));
        if (room == null) return 0;
        int lx = x - room[0], lz = z - room[1];
        if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) {
            boolean gap = ((lx == 0 || lx == 15) && (lz == 7 || lz == 8)) || (lz == 15 && (lx == 7 || lx == 8));
            return gap ? 2 : 1;
        }
        if ((lz == 7 || lz == 8) && ((lx >= -3 && lx < 0) || (lx >= 16 && lx < 19))) return 2;
        if ((lx == 7 || lx == 8) && lz >= 16 && lz < 19) return 2;
        return 0;
    }

    /** Стул: ступенька тёмного дуба, низкая сторона смотрит на стол. */
    private static BlockState chair(Direction toTable) {
        return Blocks.DARK_OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, toTable);
    }

    /** Дверь в Манильную комнату: очень редкий тупик, вместо последней клетки коридора. */
    private static boolean manilaDoorAt(RandomState state, int x, int z) {
        RandomSource r = random(state, "manila", x, z);
        if (r.nextFloat() >= 0.004f) return false;
        int count = (isWall(state, x, z - 1) ? 1 : 0) + (isWall(state, x, z + 1) ? 1 : 0)
                + (isWall(state, x - 1, z) ? 1 : 0) + (isWall(state, x + 1, z) ? 1 : 0);
        if (count != 3) return false;
        int free = 0;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) if (!isWall(state, x + dx, z + dz)) free++;
        }
        return free <= 36;
    }

    private BlockState[] column(RandomState state, int x, int z) {
        if (Manila.inHub(x, z)) return hubColumn(x, z);
        int[] mroom = manilaRoomAt(state, x, z);
        if (mroom != null) return roomColumn(x - mroom[0], z - mroom[1], false);
        BlockState[] col = new BlockState[TOP];
        Arrays.fill(col, Blocks.AIR.defaultBlockState());
        boolean absurd = area(state, x, z) == AREA_ABSURD;
        int[] rel = relief(state, x, z);
        // в Absurd_Relief у каждой колонки свои пол и потолок; локальные переменные затеняют константы класса
        final int FLOOR_Y = LevelZeroGenerator.FLOOR_Y + rel[0];
        final int CEILING_Y = LevelZeroGenerator.CEILING_Y + rel[1];
        boolean wall = isWall(state, x, z);
        int red = redLevel(state, x, z);
        boolean arch = red == 0 && archZone(state, x, z);

        col[FLOOR_Y - 1] = Blocks.BEDROCK.defaultBlockState();
        col[FLOOR_Y] = surface(state, x, z, red, arch);
        if (!wall && !absurd && red == 0) {
            BlockState stained = stain(state, x, z);
            if (stained != null) col[FLOOR_Y] = stained;
        }

        if (wall) {
            BlockState wb = (red == 2 ? ModBlocks.WALL_RED : arch ? ModBlocks.WALL_PALE : ModBlocks.WALL_CLEAN).defaultBlockState();
            for (int y = FLOOR_Y + 1; y < CEILING_Y; y++) col[y] = wb;
            if (red == 0 && !arch && flickerWallAt(state, x, z)) {
                for (int y = FLOOR_Y + 1; y < CEILING_Y; y++) col[y] = ModBlocks.FLICKER_WALL.defaultBlockState();
            }
            int part = arch ? archInfo(state, x, z) : -1;
            if (part >= 0) applyArch(col, part >> 8, (part & 128) != 0, part & 127, FLOOR_Y);
        } else if (absurd) {
            // рельеф: без плинтусов, ям и луж
        } else if (isHole(state, x, z)) {
            // шахта вниз; на дне чёрный бетон с чёрными шипами разной высоты
            col[FLOOR_Y - 1] = Blocks.AIR.defaultBlockState();
            col[FLOOR_Y] = Blocks.AIR.defaultBlockState();
            col[0] = Blocks.BLACK_CONCRETE.defaultBlockState();
            col[1] = Blocks.BLACK_CONCRETE.defaultBlockState();
            RandomSource sr = random(state, "spike", x, z);
            if (sr.nextFloat() < 0.5f) {
                int h = 1 + sr.nextInt(5);
                for (int y = 2; y < 2 + h; y++) col[y] = Blocks.BLACK_CONCRETE.defaultBlockState();
            }
        } else {
            BlockState board = baseboard(state, x, z, red == 2 ? 1 : arch ? 2 : 0);
            // перед проёмом арки плинтуса нет, а внешних угловых плинтусов рядом с проёмом тоже
            if (board != null && arch && (nextToArchOpening(state, x, z, false)
                    || (isOuterBoard(board) && nextToArchOpening(state, x, z, true)))) board = null;
            if (board != null) col[FLOOR_Y + 1] = board;
            if (red == 0 && area(state, x, z) == AREA_NONE) {
                BlockState bottle = bottleAt(state, x, z);
                if (bottle != null) col[FLOOR_Y + 1] = bottle;   // бутылка стоит в углу вместо плинтуса
            }
            boolean manilaDoor = false;   // двери в тупиках убраны, Манильная комната теперь отдельная структура
            Direction wallDir = firstWallDir(state, x, z);
            if (wallDir != null && !manilaDoor) {
                for (int y = FLOOR_Y + 2; y < CEILING_Y; y++) {
                    BlockState decal = wallDecal(state, x, y, z, wallDir.getOpposite());
                    if (decal != null) col[y] = decal;
                }
            }
            if (manilaDoor) {
                for (int y = FLOOR_Y + 1; y < CEILING_Y; y++) col[y] = ModBlocks.WALL_MANILA.defaultBlockState();
                col[FLOOR_Y + 1] = ModBlocks.MANILA_DOOR.defaultBlockState().setValue(ManilaDoorBlock.UPPER, false);
                col[FLOOR_Y + 2] = ModBlocks.MANILA_DOOR.defaultBlockState().setValue(ManilaDoorBlock.UPPER, true);
            }
            if (nextToHole(state, x, z)) {
                for (int y = 0; y < FLOOR_Y; y++) col[y] = Blocks.BLACK_CONCRETE.defaultBlockState();
                col[FLOOR_Y - 1] = ModBlocks.PIT_WALL.defaultBlockState();
            } else if (board == null && !manilaDoor && recessed(state, x, z)) {
                if (fluidFull(state, x, z)) {
                    col[FLOOR_Y] = ModBlocks.FLUID_LAYER.defaultBlockState();
                } else if (fluidFull(state, x + 1, z) || fluidFull(state, x - 1, z)
                        || fluidFull(state, x, z + 1) || fluidFull(state, x, z - 1)) {
                    col[FLOOR_Y] = ModBlocks.FLUID_THIN.defaultBlockState();   // плавный край лужи
                }
                col[FLOOR_Y - 1] = ModBlocks.CARPET_DEEP.defaultBlockState();
                col[FLOOR_Y - 2] = Blocks.BEDROCK.defaultBlockState();
            }
        }

        // потолок: панели 2x2 раз в 6 блоков
        col[CEILING_Y] = (red == 2 ? ModBlocks.CEILING_RED : arch ? ModBlocks.CEILING_ARCH : ModBlocks.CEILING_TILE).defaultBlockState();
        if (area(state, x, z) == AREA_BLACK) {
            double sd = edgeDist(state, "blackout", 80, 0.20f, 10, 28, x, z);
            if (sd < -1) {
                col[CEILING_Y] = ModBlocks.CEILING_DARK.defaultBlockState()
                        .setValue(DarkCeilingBlock.DEPTH, Math.min(4, 1 + (int) (-sd / 3)));
            }
        }
        if (lampSpot(x, z)) {
            boolean broken = lampBroken(state, x, z);
            Block lamp = broken ? ModBlocks.LAMP_OFF : red == 2 ? ModBlocks.LAMP_RED : ModBlocks.LAMP_ON;
            col[CEILING_Y] = broken ? lamp.defaultBlockState()
                    : lamp.defaultBlockState().setValue(LampBlock.LEVEL, red == 2 ? 12 : lampLevel(state, x, z));
            // под горящей лампой ставим невидимый блок света (15, в красных комнатах 12)
            if (!broken && col[CEILING_Y - 1].isAir()) {
                col[CEILING_Y - 1] = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, red == 2 ? 12 : lampLevel(state, x, z));
            }
        }
        col[CEILING_Y + 1] = Blocks.BEDROCK.defaultBlockState();
        if (absurd) {
            // боковые стенки обрывов: пол из ковра вниз до самой низкой возможной отметки, потолок из плит вверх до самого верха
            int low = LevelZeroGenerator.FLOOR_Y - RELIEF_DOWN - 1;
            for (int y = 0; y < low; y++) col[y] = Blocks.BEDROCK.defaultBlockState();
            for (int y = low; y < FLOOR_Y; y++) col[y] = ModBlocks.CARPET_CLEAN.defaultBlockState();
            for (int y = CEILING_Y + 1; y < TOP - 1; y++) col[y] = ModBlocks.CEILING_TILE.defaultBlockState();
            col[TOP - 1] = Blocks.BEDROCK.defaultBlockState();
        }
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
        return TOP;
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
