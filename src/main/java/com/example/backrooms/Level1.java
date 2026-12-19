package com.example.backrooms;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** Переходы Уровень 0 <-> Уровень 1 (пока пустой плоский мир-заглушка). */
public final class Level1 {
    private Level1() {}

    /** Игрок вошёл в мерцающую стену. В Уровне 0 ведёт на Уровень 1, в Уровне 1 обратно в Уровень 0. */
    public static void useWall(ServerPlayer p) {
        if (p.isSpectator() || p.getServer() == null) return;
        if (p.level().dimension() == Backrooms.LEVEL_1) {
            ServerLevel l0 = p.getServer().getLevel(Backrooms.LEVEL_0);
            if (l0 != null && Isolation.placeFar(p, l0)) {
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0, false, false, false));
                Thirst.thought(p, "The walls hum again. Level 0.");
            }
        } else if (p.level().dimension() == Backrooms.LEVEL_0) {
            enter(p);
        }
    }

    /** Переносит игрока на Уровень 1 (пустая заглушка): плоский серый пол и одна мерцающая стена обратно. */
    public static void enter(ServerPlayer p) {
        MinecraftServer server = p.getServer();
        if (server == null) return;
        ServerLevel l1 = server.getLevel(Backrooms.LEVEL_1);
        if (l1 == null) return;
        l1.getChunk(0, 0);
        int y = l1.getMinBuildHeight() + 4;
        for (int dy = 0; dy < 3; dy++) {
            l1.setBlock(new BlockPos(3, y + dy, 0), ModBlocks.FLICKER_WALL.defaultBlockState(), 3);
        }
        p.teleportTo(l1, 0.5, y, 0.5, p.getYRot(), p.getXRot());
        p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0, false, false, false));
        Thirst.thought(p, "Level 1. Nothing is here yet.");
    }
}
