package com.cameraptureshields.net;

import com.cameraptureshields.CameraptureShields;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record CancelShieldEditPayload(UUID editToken) implements CustomPacketPayload {
    public static final Type<CancelShieldEditPayload> TYPE =
            new Type<>(CameraptureShields.id("cancel_shield_edit"));

    public static final StreamCodec<ByteBuf, CancelShieldEditPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, CancelShieldEditPayload::editToken,
            CancelShieldEditPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
