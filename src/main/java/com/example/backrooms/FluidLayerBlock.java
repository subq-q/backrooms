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
    /** Клиент: {время последнего прыжка, число быстрых прыжков подряд}. */
    private static final java.util.Map<java.util.UUID, long[]> JUMPS = new java.util.HashMap<>();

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
        // горизонтальное замедление
        net.minecraft.world.phys.Vec3 dm = entity.getDeltaMovement();
        entity.setDeltaMovement(dm.x * 0.75, dm.y, dm.z * 0.75);
        // игроком управляет клиент, поэтому прыжок меняем на клиенте
        if (level.isClientSide && entity instanceof net.minecraft.world.entity.player.Player) {
            dm = entity.getDeltaMovement();
            if (dm.y > 0.4 && dm.y < 0.5) {              // тик начала прыжка (обычный толчок 0.42)
                long now = level.getGameTime();
                long[] rec = JUMPS.computeIfAbsent(entity.getUUID(), k -> new long[]{-1000, 0});
                rec[1] = now - rec[0] <= 25 ? rec[1] + 1 : 1;
                rec[0] = now;
                if (rec[1] >= 3) {
                    rec[1] = 0;                           // быстро жмёшь пробел: один нормальный прыжок
                } else {
                    entity.setDeltaMovement(dm.x, 0.24, dm.z);   // слабый прыжок, ниже блока
                }
            }
        }
    }
}
