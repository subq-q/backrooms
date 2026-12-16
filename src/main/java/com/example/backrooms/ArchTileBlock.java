package com.example.backrooms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Часть круглой арки. TILE: 0 = угол арки радиусом 1 блок (две таких части дают проём шириной 2),
 * 1..4 = плитки арки радиусом 2 блока (1 внешний низ, 2 внутренний низ, 3 внешний верх, 4 внутренний верх),
 * 5 = полукруглая верхушка узкого проёма шириной 1. Форма и хитбокс вырезаны по окружности, как у ступеней лестницы.
 */
public class ArchTileBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty TILE = IntegerProperty.create("tile", 0, 5);
    /** Радиус, x0, y0, центр x, центр y (в пикселях): те же числа, что в генераторе моделей. */
    private static final int[][] TILES = {{16, 0, 0, 16, 0}, {32, 0, 0, 32, 0}, {32, 16, 0, 32, 0},
            {32, 0, 16, 32, 0}, {32, 16, 16, 32, 0}, {8, 0, 0, 8, 0}};
    private static final VoxelShape[][] SHAPES = new VoxelShape[6][4];

    static {
        for (int t = 0; t < 6; t++) {
            int[] p = TILES[t];
            for (int rot = 0; rot < 4; rot++) {
                VoxelShape shape = Shapes.empty();
                for (int px = 0; px < 16; px++) {
                    double dx = Math.abs(p[1] + px + 0.5 - p[3]);
                    double ytop = dx >= p[0] ? p[4] : p[4] + Math.sqrt((double) p[0] * p[0] - dx * dx);
                    int by = Math.max(0, Math.min(16, (int) Math.round(ytop - p[2])));
                    if (by >= 16) continue;
                    double x0 = px, z0 = 0, x1 = px + 1, z1 = 16;
                    for (int i = 0; i < rot; i++) {
                        double nx0 = 16 - z1, nz0 = x0, nx1 = 16 - z0, nz1 = x1;
                        x0 = nx0; z0 = nz0; x1 = nx1; z1 = nz1;
                    }
                    shape = Shapes.or(shape, Block.box(x0, by, z0, x1, 16, z1));
                }
                SHAPES[t][rot] = shape;
            }
        }
    }

    public ArchTileBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TILE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TILE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(TILE)][(state.getValue(FACING).get2DDataValue() + 2) % 4];   // формы в порядке N, E, S, W
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
}
