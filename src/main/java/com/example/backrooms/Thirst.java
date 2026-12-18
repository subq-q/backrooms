package com.example.backrooms;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Жажда во всех измерениях мода: гидратация 0..20, сохраняется с игроком. Полный запас кончается примерно за 50 минут
 * (в беге вдвое быстрее). Ниже 6 слабость и нельзя бегать, ниже 3 усталость, на нуле медленный урон до смерти.
 */
public final class Thirst {
    public static final AttachmentType<Float> HYDRATION = AttachmentRegistry.<Float>builder()
            .persistent(Codec.FLOAT).initializer(() -> 20f).buildAndRegister(Backrooms.id("hydration"));
    private static final float DRAIN = 20f / 60000f;   // за тик
    private static final Map<UUID, Integer> SENT = new HashMap<>();
    private static final Map<UUID, Integer> BAND = new HashMap<>();
    private static final Map<UUID, Long> SIP = new HashMap<>();
    private static final Map<UUID, Integer> PAIN = new HashMap<>();

    private Thirst() {}

    public static void init() {
        PayloadTypeRegistry.playS2C().register(ThirstPayload.TYPE, ThirstPayload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(Thirst::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            SENT.remove(handler.getPlayer().getUUID());
            BAND.remove(handler.getPlayer().getUUID());
        });
    }

    public static boolean inBackrooms(ServerPlayer p) {
        return p.level().dimension().location().getNamespace().equals("backrooms");
    }

    public static float get(ServerPlayer p) {
        return p.getAttachedOrCreate(HYDRATION);
    }

    public static void set(ServerPlayer p, float v) {
        p.setAttached(HYDRATION, Math.max(0f, Math.min(20f, v)));
    }

    public static void add(ServerPlayer p, float delta) {
        set(p, get(p) + delta);
    }

    private static void send(ServerPlayer p, int tenths) {
        Integer last = SENT.get(p.getUUID());
        if (last != null && last == tenths) return;
        SENT.put(p.getUUID(), tenths);
        ServerPlayNetworking.send(p, new ThirstPayload(tenths));
    }

    public static void play(ServerPlayer p, net.minecraft.sounds.SoundEvent e, float vol) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), e, net.minecraft.sounds.SoundSource.PLAYERS, vol, 1.0f);
    }

    public static void thought(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), true);
    }

    private static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            Integer deadline = PAIN.get(id);
            if (deadline != null) {
                if (!p.isAlive()) PAIN.remove(id);
                else if (t >= deadline) {
                    PAIN.remove(id);
                    p.kill();
                    continue;
                }
            }
            boolean active = inBackrooms(p) && p.isAlive() && !p.isCreative() && !p.isSpectator();
            if (!active) {
                send(p, -1);
                BAND.remove(id);
                continue;
            }
            float h = Math.max(0f, get(p) - (p.isSprinting() ? 2f : 1f) * DRAIN);
            set(p, h);
            send(p, Math.round(h * 10f));
            int band = h <= 0f ? 4 : h < 3f ? 3 : h < 6f ? 2 : h < 10f ? 1 : 0;
            int prev = BAND.getOrDefault(id, 0);
            if (band > prev) {
                thought(p, band == 1 ? "My throat is dry..." : band == 2 ? "I need water. Soon."
                        : band == 3 ? "I can barely think. Water..." : "I am dying of thirst.");
            }
            BAND.put(id, band);
            if (h < 6f && t % (h < 3f ? 360 : 700) == 0) play(p, ModSounds.DRY_BREATHING, 0.7f);
            if (h < 6f && p.isSprinting()) p.setSprinting(false);
            if (t % 20 == 0) {
                if (h < 6f) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0, false, false, true));
                if (h < 3f) {
                    p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 60, 0, false, false, true));
                    p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0, false, false, true));
                }
            }
            if (h <= 0f && t % 200 == 0) p.hurt(p.damageSources().dryOut(), 1f);
        }
    }

    /** Глоток из пропитанного ковра (сесть/присесть и нажать пустой рукой). Тип: 0 соль, 1 солоноватая, 2 миндальная, 3 боль, 4 формалин, 5 ДНК. */
    public static boolean sip(ServerPlayer p, int type) {
        long now = p.level().getGameTime();
        Long last = SIP.get(p.getUUID());
        if (last != null && now - last < 20) return false;
        SIP.put(p.getUUID(), now);
        play(p, ModSounds.CARPET_SIP, 0.8f);
        RandomSource r = p.getRandom();
        switch (type) {
            case 0 -> {
                add(p, -2f);
                p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 200, 0));
                thought(p, "Salt. It only makes it worse.");
            }
            case 1 -> {
                add(p, 1.5f);
                if (r.nextFloat() < 0.5f) p.addEffect(new MobEffectInstance(MobEffects.POISON, 120, 0));
                thought(p, "Brackish. It tastes wrong.");
            }
            case 2 -> {
                add(p, 3f);
                p.getFoodData().eat(1, 0.2f);
                thought(p, "Almond water. It is almost sweet.");
            }
            case 3 -> {
                if (p.isCreative() || p.isSpectator()) {
                    thought(p, "Liquid Pain. Something tells me not to.");
                } else {
                    pain(p);
                }
            }
            case 4 -> {
                p.addEffect(new MobEffectInstance(MobEffects.POISON, 300, 0));
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 100, 0));
                thought(p, "Formalin. My eyes burn.");
            }
            default -> {
                switch (r.nextInt(6)) {
                    case 0 -> p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 600, 0));
                    case 1 -> p.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 100, 0));
                    case 2 -> p.addEffect(new MobEffectInstance(MobEffects.WITHER, 160, 0));
                    case 3 -> p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0));
                    case 4 -> p.addEffect(new MobEffectInstance(MobEffects.HUNGER, 400, 0));
                    default -> p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 300, 0));
                }
                thought(p, "It moves when I look away.");
            }
        }
        return true;
    }

    /** Жидкая боль: сначала мучение, смерть через 3 секунды (тотем не спасает). */
    public static void pain(ServerPlayer p) {
        if (p.isCreative() || p.isSpectator() || p.getServer() == null) return;
        if (PAIN.containsKey(p.getUUID())) return;
        PAIN.put(p.getUUID(), p.getServer().getTickCount() + 60);
        play(p, ModSounds.LIQUID_PAIN_DEATH, 1.0f);
        p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0));
        p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60, 0));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 2));
        thought(p, "It burns... it burns...");
    }
}
