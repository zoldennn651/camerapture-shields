package com.cameraptureshields.client.mixin;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.data.ShieldCropMath;
import com.cameraptureshields.data.ShieldPictureData;
import com.mojang.blaze3d.vertex.PoseStack;
import me.chrr.camerapture.picture.ClientPictureStore;
import me.chrr.camerapture.picture.RemotePicture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShieldSpecialRenderer.class)
public class ShieldSpecialRendererMixin {
    @Inject(method = "submit(Lnet/minecraft/core/component/DataComponentMap;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V", at = @At("TAIL"))
    private void cameraptureShields$renderPictureOnShield(
            @Nullable DataComponentMap components,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            int overlay,
            boolean hasFoil,
            int outlineColor,
            CallbackInfo ci
    ) {
        if (components == null) {
            return;
        }

        ShieldPictureData data = components.get(CameraptureShields.SHIELD_PICTURE);
        if (data == null) {
            return;
        }

        RemotePicture picture = ClientPictureStore.getInstance().getServerPicture(data.pictureId());
        if (picture == null || picture.getStatus() != RemotePicture.Status.SUCCESS) {
            return;
        }

        ShieldCropMath.ClippedQuad quad = ShieldCropMath.computeClippedQuad(
                picture.getWidth(),
                picture.getHeight(),
                data
        );
        if (quad == null) {
            return;
        }

        float halfW = (data.fullFace() ? 6.0f : 5.0f) / 16.0f;
        float halfH = (data.fullFace() ? 11.0f : 10.0f) / 16.0f;
        float xMin = -halfW + quad.left() * (halfW * 2.0f);
        float xMax = -halfW + quad.right() * (halfW * 2.0f);
        float yMin = -halfH + quad.top() * (halfH * 2.0f);
        float yMax = -halfH + quad.bottom() * (halfH * 2.0f);
        // Slightly proud of ShieldModel's plate front face (z = -2/16) to eliminate z-fighting.
        float z = -2.02f / 16.0f;

        BannerPatternLayers bannerLayers = components.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY);
        int order = bannerLayers.layers().size() + 3;

        RenderType renderType = hasFoil
                ? RenderTypes.entitySolidGlint(picture.getTextureIdentifier())
                : RenderTypes.entityCutoutCull(picture.getTextureIdentifier());

        collector.order(order).submitCustomGeometry(poseStack, renderType, (pose, buffer) -> {
            Matrix4f mat = pose.pose();
            // Matches ShieldModel plate NORTH face winding order (TR -> TL -> BL -> BR, normal -Z).
            buffer.addVertex(mat, xMax, yMin, z)
                    .setColor(0xFFFFFFFF)
                    .setUv(quad.uTR(), quad.vTR())
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, 0.0f, 0.0f, -1.0f);
            buffer.addVertex(mat, xMin, yMin, z)
                    .setColor(0xFFFFFFFF)
                    .setUv(quad.uTL(), quad.vTL())
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, 0.0f, 0.0f, -1.0f);
            buffer.addVertex(mat, xMin, yMax, z)
                    .setColor(0xFFFFFFFF)
                    .setUv(quad.uBL(), quad.vBL())
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, 0.0f, 0.0f, -1.0f);
            buffer.addVertex(mat, xMax, yMax, z)
                    .setColor(0xFFFFFFFF)
                    .setUv(quad.uBR(), quad.vBR())
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, 0.0f, 0.0f, -1.0f);
        });
    }
}
