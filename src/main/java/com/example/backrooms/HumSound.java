package com.example.backrooms;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/**
 * Фоновый гул ламп Уровня 0: зацикленный звук прямо в ушах (без привязки к лампам и расстоянию).
 * Громкость плавно тянется к цели BackroomsClient.humTarget: в зонах темноты медленно затихает.
 */
public class HumSound extends AbstractTickableSoundInstance {
    private static final float MAX = 0.45f;

    public HumSound() {
        super(ModSounds.LAMP_HUM_LOOP, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
        this.looping = true;
        this.delay = 0;
        this.volume = 0.01f;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
    }

    /** Без этого Minecraft вообще не запускает звук, который стартует с нулевой громкостью. */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        float target = BackroomsClient.humTarget;
        if (target < 0f) {
            this.volume = Math.max(0f, this.volume - MAX / 40f);
            if (this.volume <= 0f) this.stop();
            return;
        }
        float goal = MAX * target;
        if (this.volume < goal) this.volume = Math.min(goal, this.volume + MAX / 100f);
        else this.volume = Math.max(goal, this.volume - MAX / 240f);
    }
}
