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
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Плинтус высотой 4 пикселя и толщиной 2 пикселя, текстура обоев.
 * kind: 0 прямой, 1 внутренний угол, 2 внешний угол. FACING для прямого = сторона стены;
 * для углов: NORTH = угол СВ, EAST = ЮВ, SOUTH = ЮЗ, WEST = СЗ.
 */
public class BaseboardBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private final VoxelShape[] shapes = new VoxelShape[4];

    public BaseboardBlock(Properties properties, int kind) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        double[][] boxes = kind == 0 ? new double[][]{{0, 0, 16, 2}}
                : kind == 1 ? new double[][]{{0, 0, 16, 2}, {14, 2, 16, 16}}
                : new double[][]{{14, 0, 16, 2}};
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int rot = d == Direction.NORTH ? 0 : d == Direction.EAST ? 1 : d == Direction.SOUTH ? 2 : 3;
            VoxelShape shape = Shapes.empty();
            for (double[] b : boxes) {
                double[] r = b;
                for (int i = 0; i < rot; i++) r = new double[]{16 - r[3], r[0], 16 - r[1], r[2]};
                shape = Shapes.or(shape, Block.box(r[0], 0, r[1], r[2], 4, r[3]));
            }
            shapes[d.get2DDataValue()] = shape;
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
}
