package com.example.backrooms;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Манильная комната: одна общая комната (один чанк) далеко от начала координат. Попасть в неё можно только
 * через редкие манильные двери в тупиках лабиринта. Здесь, и только здесь, игроки видят, слышат и читают друг друга.
 */
public final class Manila {
    public static final int HUB_X = 1000000;
    public static final int HUB_Z = 1000000;
    private static final Map<UUID, Back> BACK = new HashMap<>();

    private record Back(ResourceKey<Level> dim, double x, double y, double z) {}

    private Manila() {}

    public static boolean inHub(int x, int z) {
        return x >= HUB_X && x < HUB_X + 16 && z >= HUB_Z && z < HUB_Z + 16;
    }

    public static boolean inHub(ServerPlayer p) {
        return p.level().dimension() == Backrooms.LEVEL_0 && inHub(p.getBlockX(), p.getBlockZ());
    }

    public static void useDoor(ServerPlayer p, BlockPos pos) {
        if (inHub(pos.getX(), pos.getZ())) leaveHub(p);
        else enterHub(p);
    }

    public static void enterHub(ServerPlayer p) {
        if (p.getServer() == null) return;
        ServerLevel level = p.getServer().getLevel(Backrooms.LEVEL_0);
        if (level == null) return;
        if (!inHub(p)) BACK.put(p.getUUID(), new Back(p.level().dimension(), p.getX(), p.getY(), p.getZ()));
        level.getChunk(HUB_X >> 4, HUB_Z >> 4);
        int[][] spots = {{3, 3}, {12, 3}, {3, 12}, {12, 12}, {3, 5}, {12, 9}, {5, 3}, {10, 12}};
        int[] sp = spots[p.getRandom().nextInt(spots.length)];
        double x = HUB_X + sp[0] + 0.5;
        double z = HUB_Z + sp[1] + 0.5;
        p.teleportTo(level, x, LevelZeroGenerator.FLOOR_Y + 1, z, p.getYRot(), p.getXRot());
    }

    public static void leaveHub(ServerPlayer p) {
        if (p.getServer() == null) return;
        Back b = BACK.remove(p.getUUID());
        ServerLevel level = b == null ? null : p.getServer().getLevel(b.dim());
        if (b == null || level == null) {
            Backrooms.enter(p);
            return;
        }
        level.getChunk(((int) Math.floor(b.x())) >> 4, ((int) Math.floor(b.z())) >> 4);
        p.teleportTo(level, b.x(), b.y(), b.z(), p.getYRot(), p.getXRot());
    }

    public static void notice(ServerPlayer p) {
        Component c = Component.literal("The Manila Room. ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("Here, and only here, you can see and hear the others. The doors lead back to the halls.")
                        .withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC));
        p.sendSystemMessage(c);
        p.displayClientMessage(Component.literal("The Manila Room").withStyle(ChatFormatting.GOLD), true);
    }
}
