package com.example.backrooms;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Тёмная фигура: модель человека, чёрная текстура, чуть вытянута, без тени. */
public class FigureRenderer extends MobRenderer<FigureEntity, HumanoidModel<FigureEntity>> {
    private static final ResourceLocation TEXTURE = Backrooms.id("textures/entity/figure.png");

    public FigureRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.0f);
    }

    @Override
    public ResourceLocation getTextureLocation(FigureEntity entity) {
        return TEXTURE;
    }

    @Override
    protected void scale(FigureEntity entity, PoseStack poseStack, float partialTick) {
        poseStack.scale(0.92f, 1.18f, 0.92f);
    }
}
