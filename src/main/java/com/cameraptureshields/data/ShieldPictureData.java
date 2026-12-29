package com.cameraptureshields.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import me.chrr.camerapture.item.PictureItem;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

import java.util.UUID;

public record ShieldPictureData(
        UUID pictureId,
        String creator,
        long timestamp,
        float offsetX,
        float offsetY,
        float zoom,
        int rotation,
        boolean fullFace
) {
    public static final float MIN_ZOOM = 0.2f;
    public static final float MAX_ZOOM = 8.0f;
    public static final float MAX_OFFSET = 3.0f;
    public static final int MAX_CREATOR_LENGTH = 64;

    public static final Codec<ShieldPictureData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.AUTHLIB_CODEC.fieldOf("picture_id").forGetter(ShieldPictureData::pictureId),
            Codec.STRING.optionalFieldOf("creator", "").forGetter(ShieldPictureData::creator),
            Codec.LONG.optionalFieldOf("timestamp", 0L).forGetter(ShieldPictureData::timestamp),
            Codec.FLOAT.optionalFieldOf("offset_x", 0.0f).forGetter(ShieldPictureData::offsetX),
            Codec.FLOAT.optionalFieldOf("offset_y", 0.0f).forGetter(ShieldPictureData::offsetY),
            Codec.FLOAT.optionalFieldOf("zoom", 1.0f).forGetter(ShieldPictureData::zoom),
            Codec.INT.optionalFieldOf("rotation", 0).forGetter(ShieldPictureData::rotation),
            Codec.BOOL.optionalFieldOf("full_face", false).forGetter(ShieldPictureData::fullFace)
    ).apply(instance, ShieldPictureData::new));

    // Compact, bounded binary StreamCodec (avoids NBT packet overhead and exploit filters).
    public static final StreamCodec<ByteBuf, ShieldPictureData> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ShieldPictureData decode(ByteBuf buf) {
            UUID pictureId = UUIDUtil.STREAM_CODEC.decode(buf);
            String creator = ByteBufCodecs.stringUtf8(MAX_CREATOR_LENGTH).decode(buf);
            long timestamp = ByteBufCodecs.VAR_LONG.decode(buf);
            float offsetX = buf.readFloat();
            float offsetY = buf.readFloat();
            float zoom = buf.readFloat();
            int rotation = ByteBufCodecs.VAR_INT.decode(buf);
            boolean fullFace = buf.readBoolean();
            return new ShieldPictureData(pictureId, creator, timestamp, offsetX, offsetY, zoom, rotation, fullFace);
        }

        @Override
        public void encode(ByteBuf buf, ShieldPictureData data) {
            UUIDUtil.STREAM_CODEC.encode(buf, data.pictureId);
            String safeCreator = data.creator == null ? "" :
                    (data.creator.length() > MAX_CREATOR_LENGTH ? data.creator.substring(0, MAX_CREATOR_LENGTH) : data.creator);
            ByteBufCodecs.stringUtf8(MAX_CREATOR_LENGTH).encode(buf, safeCreator);
            ByteBufCodecs.VAR_LONG.encode(buf, data.timestamp);
            buf.writeFloat(sanitizeFinite(data.offsetX, -MAX_OFFSET, MAX_OFFSET, 0.0f));
            buf.writeFloat(sanitizeFinite(data.offsetY, -MAX_OFFSET, MAX_OFFSET, 0.0f));
            buf.writeFloat(sanitizeFinite(data.zoom, MIN_ZOOM, MAX_ZOOM, 1.0f));
            ByteBufCodecs.VAR_INT.encode(buf, Math.floorMod(data.rotation, 4));
            buf.writeBoolean(data.fullFace);
        }
    };

    public static ShieldPictureData defaultFor(PictureItem.PictureData pictureData) {
        String creator = pictureData.creator() == null ? "" : pictureData.creator();
        if (creator.length() > MAX_CREATOR_LENGTH) {
            creator = creator.substring(0, MAX_CREATOR_LENGTH);
        }
        return new ShieldPictureData(
                pictureData.id(),
                creator,
                pictureData.timestamp(),
                0.0f,
                0.0f,
                1.0f,
                0,
                false
        );
    }

    public ShieldPictureData withTransform(float offsetX, float offsetY, float zoom, int rotation, boolean fullFace) {
        return new ShieldPictureData(
                this.pictureId,
                this.creator,
                this.timestamp,
                sanitizeFinite(offsetX, -MAX_OFFSET, MAX_OFFSET, 0.0f),
                sanitizeFinite(offsetY, -MAX_OFFSET, MAX_OFFSET, 0.0f),
                sanitizeFinite(zoom, MIN_ZOOM, MAX_ZOOM, 1.0f),
                Math.floorMod(rotation, 4),
                fullFace
        );
    }

    public ShieldPictureData sanitizedKeepingIdentity(ShieldPictureData trustedIdentity) {
        return trustedIdentity.withTransform(
                this.offsetX,
                this.offsetY,
                this.zoom,
                this.rotation,
                this.fullFace
        );
    }

    private static float sanitizeFinite(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Mth.clamp(value, min, max);
    }
}
