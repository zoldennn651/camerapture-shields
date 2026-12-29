package com.cameraptureshields.data;

import org.jetbrains.annotations.Nullable;

/**
 * Shared crop, pan, zoom and rotation math used identically by both the 3D shield renderer
 * and the 2D Minecraft editor screen so the preview matches the rendered shield pixel-for-pixel.
 */
public final class ShieldCropMath {
    public static final float SHIELD_FULL_W = 12.0f;
    public static final float SHIELD_FULL_H = 22.0f;
    public static final float SHIELD_INNER_W = 10.0f;
    public static final float SHIELD_INNER_H = 20.0f;

    private ShieldCropMath() {
    }

    public static float canvasWidth(boolean fullFace) {
        return fullFace ? SHIELD_FULL_W : SHIELD_INNER_W;
    }

    public static float canvasHeight(boolean fullFace) {
        return fullFace ? SHIELD_FULL_H : SHIELD_INNER_H;
    }

    /**
     * Returns the zoom factor (relative to cover = 1.0) at which the entire image fits
     * inside the target shield canvas without cropping.
     */
    public static float computeFitZoom(int imgW, int imgH, int rotation, boolean fullFace) {
        if (imgW <= 0 || imgH <= 0) {
            return 1.0f;
        }
        int rot = Math.floorMod(rotation, 4);
        float effW = (rot % 2 == 0) ? imgW : imgH;
        float effH = (rot % 2 == 0) ? imgH : imgW;
        float cw = canvasWidth(fullFace);
        float ch = canvasHeight(fullFace);
        float coverScale = Math.max(cw / effW, ch / effH);
        float fitScale = Math.min(cw / effW, ch / effH);
        return fitScale / coverScale;
    }

    /**
     * Computes the unclipped image rectangle in normalized target-canvas coordinates ([0,1] x [0,1]).
     */
    public static ImageBox computeImageBox(int imgW, int imgH, ShieldPictureData data) {
        int rot = Math.floorMod(data.rotation(), 4);
        float effW = (rot % 2 == 0) ? imgW : imgH;
        float effH = (rot % 2 == 0) ? imgH : imgW;
        float cw = canvasWidth(data.fullFace());
        float ch = canvasHeight(data.fullFace());

        float coverScale = Math.max(cw / effW, ch / effH);
        float drawW = (effW * coverScale / cw) * data.zoom();
        float drawH = (effH * coverScale / ch) * data.zoom();

        float left = 0.5f + data.offsetX() - drawW * 0.5f;
        float top = 0.5f + data.offsetY() - drawH * 0.5f;
        return new ImageBox(left, top, left + drawW, top + drawH, drawW, drawH);
    }

    /**
     * Clips the transformed image against the target canvas [0,1] x [0,1] and computes the
     * exact original texture UV coordinates for each of the four clipped quad corners.
     */
    @Nullable
    public static ClippedQuad computeClippedQuad(int imgW, int imgH, ShieldPictureData data) {
        if (imgW <= 0 || imgH <= 0) {
            return null;
        }
        ImageBox box = computeImageBox(imgW, imgH, data);
        if (box.drawW() <= 1e-6f || box.drawH() <= 1e-6f) {
            return null;
        }

        float clipLeft = Math.max(0.0f, box.left());
        float clipRight = Math.min(1.0f, box.right());
        float clipTop = Math.max(0.0f, box.top());
        float clipBottom = Math.min(1.0f, box.bottom());

        if (clipRight <= clipLeft || clipBottom <= clipTop) {
            return null;
        }

        float ru0 = (clipLeft - box.left()) / box.drawW();
        float ru1 = (clipRight - box.left()) / box.drawW();
        float rv0 = (clipTop - box.top()) / box.drawH();
        float rv1 = (clipBottom - box.top()) / box.drawH();

        int rot = Math.floorMod(data.rotation(), 4);
        return switch (rot) {
            case 1 -> new ClippedQuad(
                    clipLeft, clipTop, clipRight, clipBottom,
                    rv0, 1.0f - ru0,
                    rv0, 1.0f - ru1,
                    rv1, 1.0f - ru1,
                    rv1, 1.0f - ru0
            );
            case 2 -> new ClippedQuad(
                    clipLeft, clipTop, clipRight, clipBottom,
                    1.0f - ru0, 1.0f - rv0,
                    1.0f - ru1, 1.0f - rv0,
                    1.0f - ru1, 1.0f - rv1,
                    1.0f - ru0, 1.0f - rv1
            );
            case 3 -> new ClippedQuad(
                    clipLeft, clipTop, clipRight, clipBottom,
                    1.0f - rv0, ru0,
                    1.0f - rv0, ru1,
                    1.0f - rv1, ru1,
                    1.0f - rv1, ru0
            );
            default -> new ClippedQuad(
                    clipLeft, clipTop, clipRight, clipBottom,
                    ru0, rv0,
                    ru1, rv0,
                    ru1, rv1,
                    ru0, rv1
            );
        };
    }

    public record ImageBox(float left, float top, float right, float bottom, float drawW, float drawH) {
    }

    public record ClippedQuad(
            float left, float top, float right, float bottom,
            float uTL, float vTL,
            float uTR, float vTR,
            float uBR, float vBR,
            float uBL, float vBL
    ) {
    }
}
