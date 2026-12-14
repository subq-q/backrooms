package com.example.backrooms;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Мутная жидкость по лодыжку в углублениях зон темноты: без коллизии, слегка замедляет. */
public class FluidLayerBlock extends Block {
    private final VoxelShape shape;

    public FluidLayerBlock(Properties properties, double height) {
        super(properties);
        this.shape = Block.box(0, 0, 0, 16, height, 16);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        entity.makeStuckInBlock(state, new Vec3(0.8, 1.0, 0.8));
    }
}
