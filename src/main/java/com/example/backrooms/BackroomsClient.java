package com.example.backrooms;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class BackroomsClient implements ClientModInitializer {
    /** Гидратация в десятых долях; -1 = не показывать. */
    public static volatile int thirst = -1;
    /** Цель громкости фонового гула: -1 = выключен, 0..1 (в зонах темноты падает к 0). */
    public static volatile float humTarget = -1f;
    private static HumSound humInstance;
    private static final net.minecraft.resources.ResourceLocation[] DROP = {
            Backrooms.id("textures/gui/droplet_empty.png"), Backrooms.id("textures/gui/droplet_half.png"),
            Backrooms.id("textures/gui/droplet_full.png")};
    private static final int[] DARK_ALPHA = {0x30, 0x60, 0x90, 0xB8};
    private static float darkPrev, darkCur, darkTarget;
    private static float redPrev, redCur, redTarget;

    @Override
    public void onInitializeClient() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(ThirstPayload.TYPE,
                (payload, context) -> thirst = payload.tenths());
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(WarningPayload.TYPE,
                (payload, context) -> Minecraft.getInstance().setScreen(new WarningScreen(payload.enabled())));
        // накладки износа имеют прозрачные участки
        for (Block block : ModBlocks.WALL_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        for (Block block : ModBlocks.CARPET_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.CARPET_DEEP, RenderType.translucent());

        net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(ModEntities.FIGURE, FigureRenderer::new);
        ClientTickEvents.END_CLIENT_TICK.register(BackroomsClient::tick);
        HudRenderCallback.EVENT.register((graphics, tickCounter) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            float pt = tickCounter.getGameTimeDeltaPartialTick(false);
            int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
            int red = (int) (redPrev + (redCur - redPrev) * pt);
            if (red > 0) graphics.fill(0, 0, w, h, (red << 24) | 0xB00000);
            int dark = (int) (darkPrev + (darkCur - darkPrev) * pt);
            if (dark > 0) graphics.fill(0, 0, w, h, dark << 24);
            if (thirst >= 0 && !mc.options.hideGui) {
                float hyd = thirst / 10f;
                int base = w / 2 + 91, y = h - 49;
                for (int i = 0; i < 10; i++) {
                    int idx = hyd >= 2 * (i + 1) ? 2 : hyd >= 2 * i + 1 ? 1 : 0;
                    graphics.blit(DROP[idx], base - (i + 1) * 8 - 1, y - 3, 0f, 0f, 9, 12, 9, 12);
                }
            }
        });
    }

    /**
     * Раз в тик: ищем маркеры. Потолок зоны темноты над головой (5x5) задаёт затемнение, красный ковёр под ногами
     * (ищем до 4 блоков вниз, чтобы прыжок ничего не ломал) или красный потолок задаёт красный оттенок.
     * Значения плавно подтягиваются к цели.
     */
    private static void tick(Minecraft mc) {
        redPrev = redCur;
        darkPrev = darkCur;
        redTarget = 0;
        darkTarget = 0;
        humTarget = -1f;
        if (mc.player != null && mc.level != null && mc.level.dimension() == Backrooms.LEVEL_0) {
            BlockPos p = mc.player.blockPosition();
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            int ceilY = LevelZeroGenerator.FLOOR_Y + 5;
            int depth = 0;
            boolean redCeiling = false;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockState b = mc.level.getBlockState(m.set(p.getX() + dx, ceilY, p.getZ() + dz));
                    if (b.is(ModBlocks.CEILING_DARK)) depth = Math.max(depth, b.getValue(DarkCeilingBlock.DEPTH));
                    else if (b.is(ModBlocks.CEILING_RED)) redCeiling = true;
                }
            }
            if (depth > 0) darkTarget = DARK_ALPHA[depth - 1];
            if (!Manila.inHub(p.getX(), p.getZ())) humTarget = Math.max(0f, 1f - darkTarget / 184f);
            if (redCeiling) redTarget = 0x40;
            for (int dy = 1; dy <= 4; dy++) {
                BlockState b = mc.level.getBlockState(m.set(p.getX(), p.getY() - dy, p.getZ()));
                if (b.isAir()) continue;
                if (b.is(ModBlocks.CARPET_RED)) redTarget = 0x40;
                else if (b.is(ModBlocks.CARPET_STICKY)) redTarget = Math.max(redTarget, 0x18);
                break;
            }
        }
        if (humTarget >= 0f && mc.player != null && (humInstance == null || !mc.getSoundManager().isActive(humInstance))) {
            humInstance = new HumSound();
            mc.getSoundManager().play(humInstance);
        }
        redCur += (redTarget - redCur) * 0.15f;
        darkCur += (darkTarget - darkCur) * 0.08f;
    }
}
