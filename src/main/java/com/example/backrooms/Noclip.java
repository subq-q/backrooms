package com.example.backrooms;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Провал в Закулисье (noclip). Раз в 30 секунд сервер бросает кубик: с шансом 10% (в среднем раз в 5 минут)
 * ВСЕ игроки обычного мира проваливаются одновременно. Сцена: пол хрустит и всё темнеет и качается, игрок
 * проваливается сквозь землю всё быстрее, в конце экран гаснет и он оказывается в Закулисье.
 */
public final class Noclip {
    public static final int INTERVAL = 600;
    public static final float CHANCE = 0.10f;
    private static final int SINK_FROM = 15;
    private static final int SINK_TO = 55;
    private static final int END = 58;

    private static final class Fall {
        int tick;
        double x, y, z;
        GameType gm;
    }

    private static final Map<UUID, Fall> FALLS = new HashMap<>();
    private static final List<double[]> PLACED = new ArrayList<>();

    private Noclip() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(Noclip::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Fall f = FALLS.remove(handler.getPlayer().getUUID());
            if (f != null) handler.getPlayer().setGameMode(f.gm);
        });
    }

    private static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (!FALLS.isEmpty()) step(server);
        if (t != 0 && t % INTERVAL == 0 && server.overworld().getRandom().nextFloat() < CHANCE) fallAll(server);
    }

    /** Запускает падение у всех игроков обычного мира разом. Возвращает, сколько игроков начали падать. */
    public static int fallAll(MinecraftServer server) {
        if (server.getLevel(Backrooms.LEVEL_0) == null) return 0;
        int n = 0;
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (p.level().dimension() != Level.OVERWORLD || !p.isAlive() || p.isSpectator() || FALLS.containsKey(p.getUUID())) continue;
            begin(p);
            n++;
        }
        return n;
    }

    private static void begin(ServerPlayer p) {
        p.stopRiding();
        Fall f = new Fall();
        f.x = p.getX();
        f.y = p.getY();
        f.z = p.getZ();
        f.gm = p.gameMode.getGameModeForPlayer();
        FALLS.put(p.getUUID(), f);
        p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 160, 0, false, false, false));
        p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0, false, false, false));
        Thirst.thought(p, "The floor... it isn't solid.");
        crumble(p);
    }

    private static void crumble(ServerPlayer p) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 1.0f, 0.55f);
    }

    private static void step(MinecraftServer server) {
        ServerLevel level0 = server.getLevel(Backrooms.LEVEL_0);
        Iterator<Map.Entry<UUID, Fall>> it = FALLS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Fall> e = it.next();
            Fall f = e.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            if (!p.isAlive() || level0 == null) {
                p.setGameMode(f.gm);
                it.remove();
                continue;
            }
            f.tick++;
            if (f.tick == 6 || f.tick == 11) crumble(p);
            if (f.tick == SINK_FROM) p.setGameMode(GameType.SPECTATOR);
            if (f.tick > SINK_FROM && f.tick <= SINK_TO) {
                double v = Math.min(0.6, 0.04 + 0.02 * (f.tick - SINK_FROM));
                f.y = Math.max(f.y - v, p.level().getMinBuildHeight() + 2);
                p.connection.teleport(f.x, f.y, f.z, p.getYRot(), p.getXRot());
            }
            if (f.tick == 48) p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 100, 0, false, false, false));
            if (f.tick >= END) {
                p.setGameMode(f.gm);
                it.remove();
                Isolation.placeFar(p, level0, PLACED);
            }
        }
        if (FALLS.isEmpty()) PLACED.clear();
    }
}
