package com.example.backrooms;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Лампа с настраиваемой яркостью: рядом с зонами темноты генератор ставит её слабее. */
public class LampBlock extends Block {
    public static final IntegerProperty LEVEL = IntegerProperty.create("level", 0, 15);

    public LampBlock(Properties properties, int defaultLevel) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LEVEL, defaultLevel));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL);
    }
}
