package com.example.backrooms;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
    public static final EntityType<FigureEntity> FIGURE = Registry.register(BuiltInRegistries.ENTITY_TYPE, Backrooms.id("figure"),
            EntityType.Builder.of(FigureEntity::new, MobCategory.MISC).sized(0.6f, 1.95f).clientTrackingRange(10).build("figure"));

    private ModEntities() {}

    public static void init() {
        FabricDefaultAttributeRegistry.register(FIGURE, FigureEntity.createAttributes());
    }
}
