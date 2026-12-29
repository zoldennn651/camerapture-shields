package com.cameraptureshields.net;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.data.ShieldPictureData;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record OpenShieldEditorPayload(UUID editToken, ShieldPictureData initialData) implements CustomPacketPayload {
    public static final Type<OpenShieldEditorPayload> TYPE =
            new Type<>(CameraptureShields.id("open_shield_editor"));

    public static final StreamCodec<ByteBuf, OpenShieldEditorPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, OpenShieldEditorPayload::editToken,
            ShieldPictureData.STREAM_CODEC, OpenShieldEditorPayload::initialData,
            OpenShieldEditorPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
