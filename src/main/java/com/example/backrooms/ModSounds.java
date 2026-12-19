package com.example.backrooms;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.SoundType;

/** Звуки мода и собственные типы звука блоков. */
public final class ModSounds {
    public static final SoundEvent WET_CARPET_STEP = reg("wet_carpet_step");
    public static final SoundEvent CARPET_SIP = reg("carpet_sip");
    public static final SoundEvent DRY_BREATHING = reg("dry_breathing");
    public static final SoundEvent GLASS_DRINKING = reg("glass_drinking");
    public static final SoundEvent GLASS_PICK = reg("glass_pick");
    public static final SoundEvent GLASS_BREAK = reg("glass_break");
    public static final SoundEvent LIQUID_PAIN_DEATH = reg("liquid_pain_death");
    public static final SoundEvent LAMP_HUM = reg("lamp_hum");
    public static final SoundEvent LAMP_HUM_LOOP = reg("lamp_hum_loop");
    public static final SoundEvent LAMP_SPIKE = reg("lamp_spike");
    public static final SoundEvent EAR_RING = reg("ear_ring");
    public static final SoundEvent SCRATCH = reg("scratch");
    public static final SoundEvent WHISPER = reg("whisper");
    public static final SoundEvent VOICE_CALL = reg("voice_call");

    /** Мокрый ковёр: свои шаги, остальное как у грязи. */
    public static final SoundType WET_CARPET = new SoundType(0.9f, 1.0f,
            SoundEvents.MUD_BREAK, WET_CARPET_STEP, SoundEvents.MUD_PLACE, SoundEvents.MUD_HIT, SoundEvents.MUD_FALL);
    /** Бутылка миндальной воды: при подборе (ломании) звук подбора. */
    public static final SoundType BOTTLE_PICK = new SoundType(1.0f, 1.0f,
            GLASS_PICK, SoundEvents.GLASS_STEP, SoundEvents.GLASS_PLACE, SoundEvents.GLASS_HIT, SoundEvents.GLASS_FALL);
    /** Бутылка жидкой боли: при ломании звон стекла по ковру. */
    public static final SoundType BOTTLE_SHATTER = new SoundType(1.0f, 1.0f,
            GLASS_BREAK, SoundEvents.GLASS_STEP, SoundEvents.GLASS_PLACE, SoundEvents.GLASS_HIT, SoundEvents.GLASS_FALL);

    private ModSounds() {}

    private static SoundEvent reg(String name) {
        ResourceLocation id = Backrooms.id(name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    public static void init() {}
}
