package com.example.backrooms;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class Backrooms implements ModInitializer {
    public static final String MOD_ID = "backrooms";
    public static final ResourceKey<Level> LEVEL_0 = ResourceKey.create(Registries.DIMENSION, id("level_0"));

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /** Игроки, полностью вошедшие в красную комнату: {центр x, центр z, радиус}. */
    private static final Map<UUID, int[]> IN_RED = new HashMap<>();

    @Override
    public void onInitialize() {
        ModBlocks.init();
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("level_0"), LevelZeroGenerator.CODEC);

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) ->
                dispatcher.register(Commands.literal("backrooms")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("enter").executes(ctx -> {
                            enter(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("leave").executes(ctx -> {
                            leave(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        // /backrooms rot <straight|inner|outer> <0-3> : поворот плинтусов для НОВЫХ чанков
                        .then(Commands.literal("rot")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .then(Commands.argument("steps", IntegerArgumentType.integer(0, 3))
                                                .executes(ctx -> {
                                                    String type = StringArgumentType.getString(ctx, "type");
                                                    int steps = IntegerArgumentType.getInteger(ctx, "steps");
                                                    switch (type) {
                                                        case "straight" -> LevelZeroGenerator.straightRot = steps;
                                                        case "inner" -> LevelZeroGenerator.innerRot = steps;
                                                        case "outer" -> LevelZeroGenerator.outerRot = steps;
                                                        default -> {
                                                            ctx.getSource().sendFailure(Component.literal("Тип: straight, inner или outer"));
                                                            return 0;
                                                        }
                                                    }
                                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                                            "Поворот " + type + " = " + steps + " (только новые чанки)"), false);
                                                    return 1;
                                                }))))));

        // "Noclip": задыхаясь в стене в обычном мире, можно провалиться в Закулисье
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 10 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.level().dimension() == LEVEL_0) redTick(player); else IN_RED.remove(player.getUUID());
                if (player.level().dimension() == Level.OVERWORLD && player.isAlive()
                        && player.isInWall() && player.getRandom().nextFloat() < 0.25f) {
                    enter(player);
                }
            }
        });
    }

    /**
     * Красная комната: тот, кто зашёл внутрь целиком, не может выйти. Пересекая границу ядра наружу,
     * игрок попадает на противоположную сторону комнаты (замкнутая петля). Внутри действуют темнота и тошнота.
     */
    private static void redTick(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        RandomState rs = level.getChunkSource().randomState();
        int px = player.getBlockX(), pz = player.getBlockZ();
        LevelZeroGenerator.Red room = LevelZeroGenerator.redRoomAt(rs, px, pz);
        if (room != null) {
            double d = Math.hypot(px - room.cx(), pz - room.cz());
            if (d < room.r()) {
                player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0, false, false));
                if (player.getRandom().nextFloat() < 0.08f) {
                    player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false));
                }
                if (d < room.r() - 5) IN_RED.put(player.getUUID(), new int[]{room.cx(), room.cz(), room.r()});
            }
        }
        int[] saved = IN_RED.get(player.getUUID());
        if (saved == null) return;
        double dx = px - saved[0], dz = pz - saved[1];
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d <= saved[2] || d < 1) return;
        double k = (saved[2] - 6) / d;
        int tx = (int) Math.floor(saved[0] - dx * k), tz = (int) Math.floor(saved[1] - dz * k);
        int y = LevelZeroGenerator.FLOOR_Y + 1;
        for (int r = 0; r <= 8; r++) {
            for (int ox = -r; ox <= r; ox++) {
                for (int oz = -r; oz <= r; oz++) {
                    if (Math.max(Math.abs(ox), Math.abs(oz)) != r) continue;
                    level.getChunk((tx + ox) >> 4, (tz + oz) >> 4);
                    BlockPos p = new BlockPos(tx + ox, y, tz + oz);
                    if (free(level, p)) {
                        player.teleportTo(level, p.getX() + 0.5, y, p.getZ() + 0.5, player.getYRot(), player.getXRot());
                        return;
                    }
                }
            }
        }
    }

    /** Ищет случайное свободное место 2x2 с воздухом над ним. */
    private static void enter(ServerPlayer player) {
        ServerLevel level = player.getServer().getLevel(LEVEL_0);
        if (level == null) return;
        RandomSource rnd = player.getRandom();
        int y = LevelZeroGenerator.FLOOR_Y + 1;
        for (int i = 0; i < 300; i++) {
            int x = rnd.nextInt(4000) - 2000;
            int z = rnd.nextInt(4000) - 2000;
            level.getChunk(x >> 4, z >> 4); // сгенерировать чанк
            BlockPos p = new BlockPos(x, y, z);
            if (free(level, p) && free(level, p.east()) && free(level, p.south()) && free(level, p.east().south())) {
                player.teleportTo(level, x + 0.5, y, z + 0.5, player.getYRot(), player.getXRot());
                return;
            }
        }
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir();
    }

    private static void leave(ServerPlayer player) {
        IN_RED.remove(player.getUUID());
        ServerLevel overworld = player.getServer().overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        overworld.getChunk(spawn);
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, spawn.getX(), spawn.getZ());
        player.teleportTo(overworld, spawn.getX() + 0.5, y, spawn.getZ() + 0.5,
                player.getYRot(), player.getXRot());
    }
}
