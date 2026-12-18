package com.example.backrooms;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Ковёр, пропитанный жидкостью (одна клетка). Присесть и нажать пустой рукой = глоток: действует жидкость,
 * а клетка высыхает и становится обычным ковром. Пятно из 2-4 клеток исчезает за 2-4 глотка.
 */
public class StainedCarpetBlock extends Block {
    private final int type;

    public StainedCarpetBlock(Properties properties, int type) {
        super(properties);
        this.type = type;
    }

    /** Жидкая боль жжёт всех, кто идёт по ней (если не красться). */
    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.Entity entity) {
        if (type == 3 && !level.isClientSide && !entity.isShiftKeyDown()
                && entity instanceof net.minecraft.world.entity.LivingEntity le) {
            if (le instanceof Player pl && (pl.isCreative() || pl.isSpectator())) return;
            le.hurt(level.damageSources().magic(), 2f);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            if (Thirst.sip(sp, type)) level.setBlock(pos, ModBlocks.CARPET_CLEAN.defaultBlockState(), 3);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
