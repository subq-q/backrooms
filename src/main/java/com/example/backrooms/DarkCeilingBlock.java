package com.example.backrooms;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Потолок зоны темноты. DEPTH растёт к центру зоны. Нужен клиенту, чтобы знать, что игрок внутри зоны. */
public class DarkCeilingBlock extends Block {
    public static final IntegerProperty DEPTH = IntegerProperty.create("depth", 1, 4);

    public DarkCeilingBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(DEPTH, 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DEPTH);
    }
}
