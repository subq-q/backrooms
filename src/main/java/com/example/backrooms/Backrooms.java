package com.example.backrooms;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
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
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class Backrooms implements ModInitializer {
    public static final String MOD_ID = "backrooms";
    public static final ResourceKey<Level> LEVEL_0 = ResourceKey.create(Registries.DIMENSION, id("level_0"));
    public static final ResourceKey<Level> LEVEL_1 = ResourceKey.create(Registries.DIMENSION, id("level_1"));

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /** Игроки, полностью вошедшие в красную комнату: {центр x, центр z, радиус}. */
    private static final Map<UUID, int[]> IN_RED = new HashMap<>();
    /** Время (в 10-тиковых шагах), которое игрок провёл в мутной жидкости. */
    private static final Map<UUID, Integer> IN_FLUID = new HashMap<>();
    /** Игроки, получившие первое предупреждение у красной комнаты. */
    private static final Map<UUID, Boolean> WARNED = new HashMap<>();

    @Override
    public void onInitialize() {
        ModSounds.init();
        ModBlocks.init();
        Thirst.init();
        Ambience.init();
        ModEntities.init();
        Isolation.init();
        Noclip.init();
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("level_0"), LevelZeroGenerator.CODEC);

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) ->
                dispatcher.register(Commands.literal("backrooms")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("enter").executes(ctx -> {
                            enter(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("isolation")
                                .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                        .executes(ctx -> {
                                            Isolation.setEnabled(com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on"));
                                            ctx.getSource().sendSuccess(() -> Component.literal("Isolation Effect: " + Isolation.enabled), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("fall").executes(ctx -> Noclip.fallAll(ctx.getSource().getServer())))
                        .then(Commands.literal("level1").executes(ctx -> {
                            Level1.enter(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("manila").executes(ctx -> {
                            Manila.enterHub(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("leave").executes(ctx -> {
                            leave(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("locate")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("arch", "pillars", "cross", "holes", "red", "vast", "absurd", "manila", "flicker", "exit"), b))
                                        .executes(ctx -> locate(ctx.getSource(), StringArgumentType.getString(ctx, "type"), false))
                                        .then(Commands.literal("tp")
                                                .executes(ctx -> locate(ctx.getSource(), StringArgumentType.getString(ctx, "type"), true)))))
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
                                                        case "curbstraight" -> LevelZeroGenerator.curbStraightRot = steps;
                                                        case "curbinner" -> LevelZeroGenerator.curbInnerRot = steps;
                                                        case "curbouter" -> LevelZeroGenerator.curbOuterRot = steps;
                                                        case "curbswap" -> LevelZeroGenerator.curbSwap = steps != 0;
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
                if (player.level().dimension() == LEVEL_0) { redTick(player); fluidTick(player); } else { IN_RED.remove(player.getUUID()); WARNED.remove(player.getUUID()); IN_FLUID.remove(player.getUUID()); }
            }
        });
    }

    /**
     * Красная комната. Кольцо предупреждения: мысль игрока, тошнота и 3 секунды яда; если уйти, ничего не будет.
     * Зашёл глубоко внутрь: выхода нет, бесконечные иссушение и тошнота до смерти, граница ядра замкнута в петлю.
     */
    private static void redTick(ServerPlayer player) {
        UUID id = player.getUUID();
        if (!player.isAlive()) {
            IN_RED.remove(id);
            WARNED.remove(id);
            return;
        }
        ServerLevel level = (ServerLevel) player.level();
        RandomState rs = level.getChunkSource().randomState();
        int px = player.getBlockX(), pz = player.getBlockZ();
        LevelZeroGenerator.Red room = LevelZeroGenerator.redRoomAt(rs, px, pz);
        boolean trapped = IN_RED.containsKey(id);
        boolean exempt = player.isCreative() || player.isSpectator();
        if (room != null && !exempt && !trapped) {
            double d = Math.hypot(px - room.cx(), pz - room.cz());
            if (!WARNED.containsKey(id)) {
                WARNED.put(id, true);
                Component thought = Component.literal("I need to leave this place... it is not safe.")
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.ITALIC);
                player.sendSystemMessage(thought);
                player.displayClientMessage(thought, true);
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 200, 0, false, true));
                player.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0, false, true));
            }
            if (d < room.r() - 6) {
                IN_RED.put(id, new int[]{room.cx(), room.cz(), room.r()});
                trapped = true;
                Component thought = Component.literal("I can not leave anymore...")
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.ITALIC);
                player.sendSystemMessage(thought);
                player.displayClientMessage(thought, true);
            }
        } else if (room == null && !trapped) {
            WARNED.remove(id);
        }
        if (!trapped) return;
        if (!player.hasEffect(MobEffects.WITHER)) {
            player.addEffect(new MobEffectInstance(MobEffects.WITHER, MobEffectInstance.INFINITE_DURATION, 0, false, true));
        }
        if (!player.hasEffect(MobEffects.CONFUSION)) {
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, MobEffectInstance.INFINITE_DURATION, 0, false, true));
        }
        int[] saved = IN_RED.get(id);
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

    /** Если игрок 5 секунд барахтается в мутной жидкости, он думает вслух. */
    private static void fluidTick(ServerPlayer player) {
        UUID id = player.getUUID();
        BlockState st = player.level().getBlockState(player.blockPosition());
        if (!st.is(ModBlocks.FLUID_LAYER) && !st.is(ModBlocks.FLUID_THIN)) {
            IN_FLUID.remove(id);
            return;
        }
        int t = IN_FLUID.merge(id, 1, Integer::sum);
        if (t == 10) {
            Component thought = Component.literal("I need to jump harder to get out of this...")
                    .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC);
            player.sendSystemMessage(thought);
            player.displayClientMessage(thought, true);
        }
    }

    /** /backrooms locate arch|pillars|holes|red [tp]: ближайшее такое место в радиусе 3000 блоков. */
    private static int locate(CommandSourceStack source, String type, boolean tp) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getServer().getLevel(LEVEL_0);
        if (level == null) {
            source.sendFailure(Component.literal("Level 0 is not loaded"));
            return 0;
        }
        if (!List.of("arch", "pillars", "cross", "holes", "red", "vast", "absurd", "manila", "flicker", "exit").contains(type)) {
            source.sendFailure(Component.literal("Types: arch, pillars, cross, holes, red, vast, absurd, manila, flicker, exit"));
            return 0;
        }
        boolean inside = player.level().dimension() == LEVEL_0;
        int px = inside ? player.getBlockX() : 0, pz = inside ? player.getBlockZ() : 0;
        int[] p = LevelZeroGenerator.locate(level.getChunkSource().randomState(), type, px, pz, 3000);
        if (p == null) {
            source.sendFailure(Component.literal("Nothing found within 3000 blocks of " + px + ", " + pz));
            return 0;
        }
        int dist = (int) Math.hypot(p[0] - px, p[1] - pz);
        if (tp) {
            teleportNear(player, level, p[0], p[1]);
            source.sendSuccess(() -> Component.literal("Teleported to " + type + " at " + p[0] + ", " + p[1]), false);
            return 1;
        }
        Component link = Component.literal("[teleport]").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/backrooms locate " + type + " tp")));
        source.sendSuccess(() -> Component.literal(type + ": x=" + p[0] + " z=" + p[1] + " (" + dist + " blocks) ").append(link), false);
        return 1;
    }

    private static void teleportNear(ServerPlayer player, ServerLevel level, int tx, int tz) {
        var rs = level.getChunkSource().randomState();
        for (int r = 0; r <= 24; r++) {
            for (int ox = -r; ox <= r; ox++) {
                for (int oz = -r; oz <= r; oz++) {
                    if (Math.max(Math.abs(ox), Math.abs(oz)) != r) continue;
                    level.getChunk((tx + ox) >> 4, (tz + oz) >> 4);
                    int y = LevelZeroGenerator.floorAt(rs, tx + ox, tz + oz) + 1;
                    BlockPos p = new BlockPos(tx + ox, y, tz + oz);
                    if (free(level, p) && free(level, p.east()) && free(level, p.south())) {
                        player.teleportTo(level, p.getX() + 0.5, y, p.getZ() + 0.5, player.getYRot(), player.getXRot());
                        return;
                    }
                }
            }
        }
    }

    /** Вход в Закулисье: случайное свободное место, далеко от других игроков (эффект изоляции). */
    static void enter(ServerPlayer player) {
        ServerLevel level = player.getServer().getLevel(LEVEL_0);
        if (level == null) return;
        Isolation.placeFar(player, level);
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
