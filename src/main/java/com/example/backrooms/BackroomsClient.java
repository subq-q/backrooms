package com.example.backrooms;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.minecraft.client.renderer.RenderType;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class BackroomsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // накладки износа имеют прозрачные участки
        for (Block block : ModBlocks.WALL_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        for (Block block : ModBlocks.CARPET_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.CARPET_DEEP, RenderType.translucent());
        // красный оттенок экрана на красном ковре и лёгкий на липком у границы красной комнаты
        HudRenderCallback.EVENT.register((graphics, tickCounter) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) return;
            BlockState below = mc.level.getBlockState(mc.player.blockPosition().below());
            int color = below.is(ModBlocks.CARPET_RED) ? 0x40B00000 : below.is(ModBlocks.CARPET_STICKY) ? 0x18B00000 : 0;
            if (color != 0) {
                graphics.fill(0, 0, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), color);
            }
            // зоны темноты: чем меньше блочного света вокруг головы, тем сильнее затемнение экрана
            if (mc.level.dimension() == Backrooms.LEVEL_0) {
                int light = mc.level.getBrightness(LightLayer.BLOCK, mc.player.blockPosition().above());
                if (light < 4) {
                    int alpha = new int[]{0xB8, 0x98, 0x78, 0x58}[light];
                    graphics.fill(0, 0, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), alpha << 24);
                }
            }
        });
    }
}
