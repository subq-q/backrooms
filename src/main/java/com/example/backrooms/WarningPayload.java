package com.example.backrooms;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер просит клиента показать окно предупреждения; enabled = включён ли Эффект Изоляции. */
public record WarningPayload(boolean enabled) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WarningPayload> TYPE = new CustomPacketPayload.Type<>(Backrooms.id("warning"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WarningPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, WarningPayload::enabled, WarningPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
