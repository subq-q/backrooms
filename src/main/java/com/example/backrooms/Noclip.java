package com.example.backrooms;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.List;

/**
 * Провал в Закулисье (noclip). Раз в 30 секунд сервер бросает кубик: с шансом 10% (в среднем раз в 5 минут)
 * ВСЕ игроки в обычном мире проваливаются в Закулисье одновременно.
 */
public final class Noclip {
    public static final int INTERVAL = 600;
    public static final float CHANCE = 0.10f;

    private Noclip() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(Noclip::tick);
    }

    private static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t == 0 || t % INTERVAL != 0) return;
        if (server.overworld().getRandom().nextFloat() >= CHANCE) return;
        fallAll(server);
    }

    /** Роняет всех игроков обычного мира в Закулисье разом. Возвращает, сколько упало. */
    public static int fallAll(MinecraftServer server) {
        ServerLevel level0 = server.getLevel(Backrooms.LEVEL_0);
        if (level0 == null) return 0;
        List<double[]> placed = new ArrayList<>();
        int n = 0;
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (p.level().dimension() != Level.OVERWORLD || !p.isAlive() || p.isSpectator()) continue;
            if (Isolation.placeFar(p, level0, placed)) {
                n++;
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60, 0, false, false, false));
                Thirst.thought(p, "The ground is gone. I fell out of the world...");
            }
        }
        return n;
    }
}
