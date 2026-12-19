package com.example.backrooms;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Мерцающая стена: на вид стена, но проходима. Тот, кто в неё войдёт, переносится на другой уровень. */
public class FlickerWallBlock extends Block {
    public FlickerWallBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer sp) Level1.useWall(sp);
    }
}
