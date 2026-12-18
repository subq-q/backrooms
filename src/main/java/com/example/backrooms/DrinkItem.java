package com.example.backrooms;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** Бутылка: kind 0 = миндальная вода (гидратация +8 и немного еды), kind 1 = жидкая боль (смерть). */
public class DrinkItem extends Item {
    private final int kind;

    public DrinkItem(Properties properties, int kind) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide) level.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.GLASS_DRINKING, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.0f);
        return ItemUtils.startUsingInstantly(level, player, hand);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 32;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        boolean creative = entity instanceof Player pl && pl.getAbilities().instabuild;
        if (!level.isClientSide && entity instanceof ServerPlayer sp) {
            if (kind == 1) {
                if (!creative) Thirst.pain(sp);
                else Thirst.thought(sp, "Liquid Pain. Something tells me not to.");
            } else {
                Thirst.add(sp, 8f);
                sp.getFoodData().eat(2, 0.3f);
                Thirst.thought(sp, "Almond water. It is almost sweet.");
            }
        }
        if (creative) return stack;
        stack.shrink(1);
        if (stack.isEmpty()) return new ItemStack(Items.GLASS_BOTTLE);
        if (entity instanceof Player pl) pl.getInventory().add(new ItemStack(Items.GLASS_BOTTLE));
        return stack;
    }
}
