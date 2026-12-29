package com.cameraptureshields.net;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.data.ShieldPictureData;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record SaveShieldEditPayload(UUID editToken, ShieldPictureData updatedData) implements CustomPacketPayload {
    public static final Type<SaveShieldEditPayload> TYPE =
            new Type<>(CameraptureShields.id("save_shield_edit"));

    public static final StreamCodec<ByteBuf, SaveShieldEditPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SaveShieldEditPayload::editToken,
            ShieldPictureData.STREAM_CODEC, SaveShieldEditPayload::updatedData,
            SaveShieldEditPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
