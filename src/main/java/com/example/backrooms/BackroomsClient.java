package com.example.backrooms;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.Block;

public class BackroomsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // накладки износа имеют прозрачные участки
        for (Block block : ModBlocks.WALL_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        for (Block block : ModBlocks.CARPET_DECAY) BlockRenderLayerMap.INSTANCE.putBlock(block, RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.CARPET_DEEP, RenderType.translucent());
    }
}
