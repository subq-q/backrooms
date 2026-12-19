package com.example.backrooms;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Звук Backrooms: гул ближайшей лампы с переменной громкостью, редкие скачки (звон в ушах, если не присесть)
 * и аномалии: царапанье за стенами, шёпот и зовущие голоса, которые идут за игроком. Всё слышит только сам игрок.
 */
public final class Ambience {
    private static final Map<UUID, Long> SPIKE = new HashMap<>();
    private static final Map<UUID, Anomaly> ANOM = new HashMap<>();
    private static final Map<UUID, Long> COOL = new HashMap<>();
    private static final Map<UUID, Float> HUM = new HashMap<>();
    private static final Map<UUID, UUID> FIG = new HashMap<>();
    private static final Map<UUID, Long> FIG_COOL = new HashMap<>();

    private static final class Anomaly {
        int kind;      // 0 царапанье, 1 шёпот, 2 голос
        int left;
        long next;
        double side;   // угол относительно взгляда
        double dist;
    }

    private Ambience() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(Ambience::tick);
    }

    /** Звук только этому игроку, в заданной точке. */
    private static void to(ServerPlayer p, SoundEvent e, SoundSource src, double x, double y, double z, float vol, float pitch) {
        p.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(e), src, x, y, z, vol, pitch, p.getRandom().nextLong()));
    }

    private static void tick(MinecraftServer server) {
        long t = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            if (!Thirst.inBackrooms(p) || !p.isAlive() || p.isSpectator() || Manila.inHub(p)) {
                SPIKE.remove(id);
                ANOM.remove(id);
                continue;
            }
            RandomSource r = p.getRandom();

            Long due = SPIKE.get(id);
            if (due != null && t >= due) {
                SPIKE.remove(id);
                ring(p);
            }

            if ((t + (id.hashCode() & 15)) % 20 == 0) {
                BlockPos lamp = nearestLamp(p, 9);
                // фоновый гул: ровная громкость, у игрока в ушах. В тёмных зонах (ламп рядом нет) медленно затихает
                float cur = HUM.getOrDefault(id, 0f);
                cur = lamp != null ? Math.min(1f, cur + 0.15f) : Math.max(0f, cur - 0.07f);
                HUM.put(id, cur);
                if (cur > 0.02f) {
                    to(p, ModSounds.LAMP_HUM, SoundSource.BLOCKS, p.getX(), p.getEyeY(), p.getZ(), 0.45f * cur, 1.0f);
                }
                if (lamp != null) {
                    double d = Math.sqrt(lamp.distSqr(p.blockPosition()));
                    if (d <= 5.5 && !SPIKE.containsKey(id) && r.nextInt(90) == 0) {
                        to(p, ModSounds.LAMP_SPIKE, SoundSource.BLOCKS, lamp.getX() + 0.5, lamp.getY() + 0.5, lamp.getZ() + 0.5, 1.4f, 1.0f);
                        SPIKE.put(id, t + 16);
                    }
                }
            }

            if (t % 20 == 7) {
                UUID fid = FIG.get(id);
                boolean has = false;
                if (fid != null) {
                    Entity e = ((ServerLevel) p.level()).getEntity(fid);
                    has = e != null && e.isAlive();
                    if (!has) FIG.remove(id);
                }
                if (!has && t >= FIG_COOL.getOrDefault(id, 1200L) && r.nextInt(45) == 0) {
                    if (spawnFigure(p)) FIG_COOL.put(id, t + 2400L + r.nextInt(3600));
                }
            }

            Anomaly an = ANOM.get(id);
            if (an != null) {
                if (t >= an.next) {
                    emit(p, an, r);
                    an.left--;
                    an.next = t + (an.kind == 0 ? 140 + r.nextInt(60) : an.kind == 1 ? 100 + r.nextInt(60) : 230 + r.nextInt(80));
                    if (an.left <= 0) ANOM.remove(id);
                }
            } else if (t % 20 == 0 && t >= COOL.getOrDefault(id, 0L) && r.nextInt(40) == 0) {
                Anomaly a = new Anomaly();
                int roll = r.nextInt(100);
                a.kind = roll < 40 ? 0 : roll < 75 ? 1 : 2;
                if (a.kind == 0) {
                    a.left = 1 + r.nextInt(2);
                    a.side = (r.nextBoolean() ? 1 : -1) * (1.2 + r.nextDouble() * 0.7);
                    a.dist = 2.5 + r.nextDouble();
                } else {
                    a.left = a.kind == 2 ? 1 : 1 + r.nextInt(2);
                    a.side = Math.PI + (r.nextDouble() - 0.5) * 1.2;
                    a.dist = 3.5 + r.nextDouble() * 2.0;
                }
                a.next = t + 1;
                ANOM.put(id, a);
                COOL.put(id, t + 900 + r.nextInt(1800));
            }
        }
    }

    /** Тёмная фигура появляется вдали и вне поля зрения, потом сама подходит. */
    private static boolean spawnFigure(ServerPlayer p) {
        ServerLevel level = (ServerLevel) p.level();
        RandomSource r = p.getRandom();
        for (int i = 0; i < 14; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            double dist = 16 + r.nextDouble() * 10;
            int x = Mth.floor(p.getX() + Math.cos(a) * dist);
            int z = Mth.floor(p.getZ() + Math.sin(a) * dist);
            if (!level.hasChunkAt(new BlockPos(x, p.getBlockY(), z))) continue;
            for (int y = p.getBlockY() + 2; y >= p.getBlockY() - 4; y--) {
                BlockPos at = new BlockPos(x, y, z);
                BlockPos below = at.below();
                if (level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir()
                        && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    Vec3 to = new Vec3(x + 0.5, y + 1.6, z + 0.5);
                    boolean visible = level.clip(new ClipContext(p.getEyePosition(), to,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
                    if (visible) break;
                    FigureEntity f = ModEntities.FIGURE.create(level);
                    if (f == null) return false;
                    f.moveTo(x + 0.5, y, z + 0.5, r.nextFloat() * 360.0f, 0.0f);
                    f.setStalking(p.getUUID());
                    level.addFreshEntity(f);
                    FIG.put(p.getUUID(), f.getUUID());
                    return true;
                }
            }
        }
        return false;
    }

    private static void emit(ServerPlayer p, Anomaly an, RandomSource r) {
        double ang = Math.toRadians(p.getYRot()) + an.side;
        double x = p.getX() - Math.sin(ang) * an.dist;
        double z = p.getZ() + Math.cos(ang) * an.dist;
        double y = p.getEyeY() + (an.kind == 0 ? -0.9 : 0.1);
        SoundEvent e = an.kind == 0 ? ModSounds.SCRATCH : an.kind == 1 ? ModSounds.WHISPER : ModSounds.VOICE_CALL;
        float vol = an.kind == 0 ? 0.8f : 0.55f + r.nextFloat() * 0.35f;
        to(p, e, SoundSource.AMBIENT, x, y, z, vol, 0.92f + r.nextFloat() * 0.16f);
    }

    /** Через долю секунды после скачка: если не присел, звенит в ушах. */
    private static void ring(ServerPlayer p) {
        if (p.isShiftKeyDown()) {
            Thirst.thought(p, "I covered my ears just in time.");
            return;
        }
        to(p, ModSounds.EAR_RING, SoundSource.PLAYERS, p.getX(), p.getEyeY(), p.getZ(), 1.0f, 1.0f);
        if (!p.isCreative()) p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false, true));
        Thirst.thought(p, "My ears are ringing...");
    }

    private static BlockPos nearestLamp(ServerPlayer p, int rad) {
        Level level = p.level();
        BlockPos c = p.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                for (int dy = -1; dy <= 7; dy++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    if (!level.hasChunkAt(m)) continue;
                    if (level.getBlockState(m).getBlock() instanceof LampBlock) {
                        double d = m.distSqr(c);
                        if (d < bd) {
                            bd = d;
                            best = m.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }
}
