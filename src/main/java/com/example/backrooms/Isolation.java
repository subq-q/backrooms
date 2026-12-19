package com.example.backrooms;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Эффект изоляции (Isolation Effect). В Уровне 0 игроки не видят, не слышат и не читают друг друга.
 * Это держится на расстоянии: при входе игроков разбрасывает далеко друг от друга, а если двое оказываются ближе
 * MIN_SEP блоков, коридоры "смещаются" и того, кто подошёл, уносит в другое место. Чат из Уровня 0 никому не уходит.
 * Исключение: Манильная комната (Manila).
 */
public final class Isolation {
    /** Можно выключить командой /backrooms isolation false (например, для теста с друзьями). */
    public static volatile boolean enabled = true;
    public static final int MIN_SEP = 192;
    private static final int MIN_ENTRY = 1500;

    private static final Map<UUID, Boolean> WAS_L0 = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_HUB = new HashMap<>();
    private static final Map<UUID, double[]> LAST = new HashMap<>();
    private static int lastCount = 0;

    private Isolation() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(Isolation::tick);
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register(Isolation::allowChat);
        ServerMessageEvents.ALLOW_COMMAND_MESSAGE.register(Isolation::allowCommand);
    }

    // ------------------------------------------------------------------ чат

    private static boolean muted(ServerPlayer sender) {
        return enabled && sender.getServer() != null && sender.getServer().getPlayerList().getPlayerCount() > 1
                && sender.level().dimension() == Backrooms.LEVEL_0 && !sender.isSpectator();
    }

    private static boolean allowChat(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound params) {
        if (!muted(sender)) return true;
        Component line = Component.literal("<").append(sender.getDisplayName()).append("> ").append(message.decoratedContent());
        if (Manila.inHub(sender)) {
            for (ServerPlayer o : sender.getServer().getPlayerList().getPlayers()) {
                if (Manila.inHub(o)) o.sendSystemMessage(line);
            }
        } else {
            sender.sendSystemMessage(line);
            Thirst.thought(sender, "No one can hear me here.");
        }
        return false;
    }

    private static boolean allowCommand(PlayerChatMessage message, CommandSourceStack source, ChatType.Bound params) {
        ServerPlayer sender = source.getPlayer();
        if (sender == null || !muted(sender)) return true;
        if (Manila.inHub(sender)) return true;
        Thirst.thought(sender, "No one can hear me here.");
        return false;
    }

    // ------------------------------------------------------------------ сообщения

    public static void notice(ServerPlayer p) {
        Component c = Component.literal("Isolation Effect. ").withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD)
                .append(Component.literal("Other wanderers are lost in these halls too, but here you cannot see them, hear them or speak to them. Somewhere, a Manila Room may let you meet.")
                        .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        p.sendSystemMessage(c);
        p.displayClientMessage(Component.literal("Isolation Effect").withStyle(ChatFormatting.DARK_AQUA), true);
    }

    // ------------------------------------------------------------------ тик

    private static void tick(MinecraftServer server) {
        long t = server.getTickCount();
        List<ServerPlayer> all = server.getPlayerList().getPlayers();
        int count = all.size();
        boolean more = enabled && count > 1;

        if (more && lastCount <= 1) {
            // присоединился второй игрок: те, кто уже в Закулисье, узнают об изоляции
            for (ServerPlayer p : all) {
                if (WAS_L0.getOrDefault(p.getUUID(), false)) notice(p);
            }
        }
        for (ServerPlayer p : all) {
            UUID id = p.getUUID();
            boolean in = p.level().dimension() == Backrooms.LEVEL_0 && p.isAlive() && !p.isSpectator();
            boolean hub = in && Manila.inHub(p);
            boolean wasIn = WAS_L0.getOrDefault(id, false);
            boolean wasHub = WAS_HUB.getOrDefault(id, false);
            if (in && !wasIn && more && !hub) notice(p);
            if (hub && !wasHub) Manila.notice(p);
            if (in && wasHub && !hub && more) {
                p.displayClientMessage(Component.literal("Alone again.").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), true);
            }
            WAS_L0.put(id, in);
            WAS_HUB.put(id, hub);
        }
        lastCount = count;
        if (more && t % 20 == 0) enforce(server);
    }

    private static void enforce(MinecraftServer server) {
        List<ServerPlayer> in = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level().dimension() == Backrooms.LEVEL_0 && p.isAlive() && !p.isSpectator() && !Manila.inHub(p)) in.add(p);
        }
        Set<UUID> moved = new HashSet<>();
        for (int i = 0; i < in.size(); i++) {
            for (int j = i + 1; j < in.size(); j++) {
                ServerPlayer a = in.get(i), b = in.get(j);
                if (moved.contains(a.getUUID()) || moved.contains(b.getUUID())) continue;
                double d = Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
                if (d >= MIN_SEP) continue;
                ServerPlayer victim = travelled(a) >= travelled(b) ? a : b;
                if (placeFar(victim, (ServerLevel) victim.level())) {
                    moved.add(victim.getUUID());
                    victim.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0, false, false, false));
                    Thirst.thought(victim, "The corridors shifted. I am alone again.");
                }
            }
        }
        for (ServerPlayer p : in) LAST.put(p.getUUID(), new double[]{p.getX(), p.getZ()});
    }

    private static double travelled(ServerPlayer p) {
        double[] l = LAST.get(p.getUUID());
        return l == null ? 0 : Math.hypot(p.getX() - l[0], p.getZ() - l[1]);
    }

    // ------------------------------------------------------------------ размещение

    /** Телепортирует игрока в свободное место, далеко от остальных игроков Уровня 0. */
    public static boolean placeFar(ServerPlayer player, ServerLevel level) {
        List<double[]> others = new ArrayList<>();
        if (enabled && player.getServer() != null) {
            for (ServerPlayer o : player.getServer().getPlayerList().getPlayers()) {
                if (o == player || o.level() != level || o.isSpectator() || Manila.inHub(o)) continue;
                others.add(new double[]{o.getX(), o.getZ()});
            }
        }
        int radius = 4000 + 2000 * others.size();
        RandomSource rnd = player.getRandom();
        var rs = level.getChunkSource().randomState();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 400; i++) {
                int x = rnd.nextInt(2 * radius) - radius;
                int z = rnd.nextInt(2 * radius) - radius;
                if (pass == 0 && minDist(others, x, z) < MIN_ENTRY) continue;
                level.getChunk(x >> 4, z >> 4);
                int y = LevelZeroGenerator.floorAt(rs, x, z) + 1;
                BlockPos p = new BlockPos(x, y, z);
                if (isFree(level, p) && isFree(level, p.east()) && isFree(level, p.south()) && isFree(level, p.east().south())) {
                    player.teleportTo(level, x + 0.5, y, z + 0.5, player.getYRot(), player.getXRot());
                    return true;
                }
            }
        }
        return false;
    }

    private static double minDist(List<double[]> others, int x, int z) {
        double m = Double.MAX_VALUE;
        for (double[] o : others) m = Math.min(m, Math.hypot(o[0] - x, o[1] - z));
        return m;
    }

    private static boolean isFree(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir();
    }
}
