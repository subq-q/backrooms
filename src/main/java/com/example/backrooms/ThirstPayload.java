package com.example.backrooms;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер сообщает клиенту уровень гидратации в десятых долях (0..200); -1 = полоску не показывать. */
public record ThirstPayload(int tenths) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ThirstPayload> TYPE = new CustomPacketPayload.Type<>(Backrooms.id("thirst"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ThirstPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, ThirstPayload::tenths, ThirstPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
