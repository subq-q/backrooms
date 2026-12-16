package com.example.backrooms;

import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.core.Direction;

/**
 * Часть круглой арки. TILE: 0 = угол арки радиусом 1 блок (две таких части дают проём шириной 2),
 * 1..4 = плитки арки радиусом 2 блока (1 внешний низ, 2 внутренний низ, 3 внешний верх, 4 внутренний верх),
 * 5 = полукруглая верхушка узкого проёма шириной 1. Форма вырезана по окружности в модели.
 */
public class ArchTileBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty TILE = IntegerProperty.create("tile", 0, 5);

    public ArchTileBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TILE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TILE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
}
