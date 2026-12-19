package com.example.backrooms;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/**
 * Тёмная фигура. Бесшумно идёт к игроку, останавливается вдалеке и стоит, глядя на него. Безвредна.
 * Стоит игроку посмотреть на неё, или подойти ближе, или ударить её, как она растворяется.
 */
public class FigureEntity extends Mob {
    private UUID watched;
    private int life;
    private int seen;

    public FigureEntity(EntityType<? extends FigureEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.setSilent(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MOVEMENT_SPEED, 0.2)
                .add(Attributes.FOLLOW_RANGE, 48.0);
    }

    public void setStalking(UUID player) {
        this.watched = player;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide) vanish();
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide || !(this.level() instanceof ServerLevel sl)) return;
        ServerPlayer p = watched == null ? null : sl.getServer().getPlayerList().getPlayer(watched);
        life++;
        if (p == null || !p.isAlive() || p.level() != this.level() || life > 2400) {
            vanish();
            return;
        }
        double d = this.distanceTo(p);
        boolean los = p.hasLineOfSight(this);
        this.getLookControl().setLookAt(p, 30.0f, 30.0f);
        Vec3 look = p.getViewVector(1.0f);
        Vec3 to = new Vec3(getX() - p.getX(), getEyeY() - p.getEyeY(), getZ() - p.getZ()).normalize();
        if (los && look.dot(to) > 0.9) {
            seen++;
            if (seen >= 4) {
                vanish();
                return;
            }
        } else {
            seen = 0;
        }
        if (d < 7.0) {
            vanish();
            return;
        }
        if (life % 10 == 0) {
            if (d > 15.0 || !los) this.getNavigation().moveTo(p, 1.0);
            else this.getNavigation().stop();
        }
    }

    private void vanish() {
        if (this.isRemoved()) return;
        if (this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.0, getZ(), 14, 0.25, 0.7, 0.25, 0.01);
        }
        this.discard();
    }
}
