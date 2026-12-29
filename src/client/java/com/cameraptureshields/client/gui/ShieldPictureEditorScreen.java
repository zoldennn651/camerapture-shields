package com.cameraptureshields.client.gui;

import com.cameraptureshields.data.ShieldCropMath;
import com.cameraptureshields.data.ShieldPictureData;
import com.cameraptureshields.net.CancelShieldEditPayload;
import com.cameraptureshields.net.SaveShieldEditPayload;
import com.mojang.blaze3d.platform.InputConstants;
import me.chrr.camerapture.picture.ClientPictureStore;
import me.chrr.camerapture.picture.RemotePicture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.LoadingDotsText;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.lwjgl.sdl.SDLScancode;

import java.util.UUID;

public class ShieldPictureEditorScreen extends Screen {
    private static final Identifier SHIELD_TEXTURE =
            Identifier.withDefaultNamespace("textures/entity/shield/shield_base_nopattern.png");
    private static final Component HINT_DRAG = Component.translatable("screen.camerapture_shields.editor.hint_drag");
    private static final Component HINT_SCROLL = Component.translatable("screen.camerapture_shields.editor.hint_scroll");
    private static final Component HINT_KEYS = Component.translatable("screen.camerapture_shields.editor.hint_keys");
    private static final Component FETCHING_TEXT = Component.translatable("text.camerapture.fetching_picture");
    private static final Component FAILED_TEXT = Component.translatable("text.camerapture.fetching_failed");

    // Classic vanilla Minecraft container panel geometry (clean stone bevels, zero bloat).
    private static final int PANEL_W = 316;
    private static final int PANEL_H = 228;

    private static final int VIEWPORT_REL_X = 8;
    private static final int VIEWPORT_REL_Y = 18;
    private static final int VIEWPORT_W = 162;
    private static final int VIEWPORT_H = 202;

    // 8x crisp integer pixel scale of vanilla 12x22 shield front plate -> 96x176 px.
    private static final int PIXEL_SCALE = 8;
    private static final int SHIELD_DRAW_W = 12 * PIXEL_SCALE;
    private static final int SHIELD_DRAW_H = 22 * PIXEL_SCALE;

    private static final int CTRL_REL_X = 176;
    private static final int CTRL_W = 132;

    private static final float LOG_MIN_ZOOM = (float) Math.log(ShieldPictureData.MIN_ZOOM);
    private static final float LOG_MAX_ZOOM = (float) Math.log(ShieldPictureData.MAX_ZOOM);
    private static final float SNAP_RADIUS_PX = 3.0f;

    private final UUID editToken;
    private final ShieldPictureData initialData;
    private final RemotePicture picture;

    private float offsetX;
    private float offsetY;
    private float rawOffsetX;
    private float rawOffsetY;
    private float zoom;
    private int rotation;
    private boolean fullFace;

    private boolean dragging;
    private boolean snappedX;
    private boolean snappedY;
    private boolean decisionSent;

    private int panelX;
    private int panelY;
    private int viewportX;
    private int viewportY;
    private int shieldX;
    private int shieldY;

    private ZoomSlider zoomSlider;
    private Button borderButton;

    public ShieldPictureEditorScreen(UUID editToken, ShieldPictureData initialData) {
        super(Component.translatable("screen.camerapture_shields.editor.title"));
        this.editToken = editToken;
        this.initialData = initialData;
        this.offsetX = initialData.offsetX();
        this.offsetY = initialData.offsetY();
        this.zoom = initialData.zoom();
        this.rotation = initialData.rotation();
        this.fullFace = initialData.fullFace();
        this.picture = ClientPictureStore.getInstance().ensureRemotePicture(initialData.pictureId());
    }

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;
        this.viewportX = this.panelX + VIEWPORT_REL_X;
        this.viewportY = this.panelY + VIEWPORT_REL_Y;
        this.shieldX = this.viewportX + (VIEWPORT_W - SHIELD_DRAW_W) / 2;
        this.shieldY = this.viewportY + (VIEWPORT_H - SHIELD_DRAW_H) / 2;

        int ctrlX = this.panelX + CTRL_REL_X;
        int halfW = (CTRL_W - 4) / 2;

        // Row 1: [-] [Zoom Slider] [+]
        int row1Y = this.panelY + 18;
        addRenderableWidget(Button.builder(Component.literal("-"), btn -> stepZoom(1.0f / 1.15f))
                .bounds(ctrlX, row1Y, 20, 20)
                .build());

        this.zoomSlider = addRenderableWidget(new ZoomSlider(
                ctrlX + 22, row1Y, CTRL_W - 44, 20, zoomToSlider(this.zoom)
        ));

        addRenderableWidget(Button.builder(Component.literal("+"), btn -> stepZoom(1.15f))
                .bounds(ctrlX + CTRL_W - 20, row1Y, 20, 20)
                .build());

        // Row 2: Fit / Fill
        int row2Y = this.panelY + 42;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.fit"),
                        btn -> applyFit()
                )
                .bounds(ctrlX, row2Y, halfW, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.fill"),
                        btn -> applyFill()
                )
                .bounds(ctrlX + halfW + 4, row2Y, halfW, 20)
                .build());

        // Row 3: Center / Rotate 90°
        int row3Y = this.panelY + 66;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.center"),
                        btn -> centerImage()
                )
                .bounds(ctrlX, row3Y, halfW, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.rotate"),
                        btn -> rotateClockwise()
                )
                .bounds(ctrlX + halfW + 4, row3Y, halfW, 20)
                .build());

        // Row 4: Shield Rim On/Off
        int row4Y = this.panelY + 90;
        this.borderButton = addRenderableWidget(Button.builder(
                        borderLabel(),
                        btn -> {
                            this.fullFace = !this.fullFace;
                            btn.setMessage(borderLabel());
                            clampOffsets();
                        }
                )
                .bounds(ctrlX, row4Y, CTRL_W, 20)
                .build());

        // Row 5: Reset
        int row5Y = this.panelY + 114;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.reset"),
                        btn -> resetTransform()
                )
                .bounds(ctrlX, row5Y, CTRL_W, 20)
                .build());

        // Bottom: Done / Cancel
        int applyY = this.panelY + PANEL_H - 48;
        int cancelY = this.panelY + PANEL_H - 26;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.apply"),
                        btn -> confirmAndClose()
                )
                .bounds(ctrlX, applyY, CTRL_W, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.camerapture_shields.editor.cancel"),
                        btn -> cancelAndClose()
                )
                .bounds(ctrlX, cancelY, CTRL_W, 20)
                .build());
    }

    private Component borderLabel() {
        return Component.translatable(this.fullFace
                ? "screen.camerapture_shields.editor.border_off"
                : "screen.camerapture_shields.editor.border_on");
    }

    private void stepZoom(float factor) {
        float newZoom = Mth.clamp(this.zoom * factor, ShieldPictureData.MIN_ZOOM, ShieldPictureData.MAX_ZOOM);
        if (newZoom != this.zoom) {
            this.zoom = newZoom;
            clampOffsets();
            syncSliderFromZoom();
        }
    }

    private void applyFit() {
        if (this.picture.getStatus() == RemotePicture.Status.SUCCESS) {
            this.zoom = Mth.clamp(
                    ShieldCropMath.computeFitZoom(this.picture.getWidth(), this.picture.getHeight(), this.rotation, this.fullFace),
                    ShieldPictureData.MIN_ZOOM,
                    ShieldPictureData.MAX_ZOOM
            );
        } else {
            this.zoom = 1.0f;
        }
        this.offsetX = 0.0f;
        this.offsetY = 0.0f;
        syncSliderFromZoom();
    }

    private void applyFill() {
        this.zoom = 1.0f;
        this.offsetX = 0.0f;
        this.offsetY = 0.0f;
        syncSliderFromZoom();
    }

    private void centerImage() {
        this.offsetX = 0.0f;
        this.offsetY = 0.0f;
    }

    private void rotateClockwise() {
        this.rotation = (this.rotation + 1) & 3;
        clampOffsets();
    }

    private void resetTransform() {
        this.offsetX = 0.0f;
        this.offsetY = 0.0f;
        this.zoom = 1.0f;
        this.rotation = 0;
        this.fullFace = false;
        if (this.borderButton != null) {
            this.borderButton.setMessage(borderLabel());
        }
        syncSliderFromZoom();
    }

    private void syncSliderFromZoom() {
        if (this.zoomSlider != null) {
            this.zoomSlider.setSliderValueQuietly(zoomToSlider(this.zoom));
        }
    }

    private ShieldPictureData currentData() {
        return this.initialData.withTransform(this.offsetX, this.offsetY, this.zoom, this.rotation, this.fullFace);
    }

    private int canvasX() {
        return this.fullFace ? this.shieldX : this.shieldX + PIXEL_SCALE;
    }

    private int canvasY() {
        return this.fullFace ? this.shieldY : this.shieldY + PIXEL_SCALE;
    }

    private int canvasW() {
        return this.fullFace ? SHIELD_DRAW_W : 10 * PIXEL_SCALE;
    }

    private int canvasH() {
        return this.fullFace ? SHIELD_DRAW_H : 20 * PIXEL_SCALE;
    }

    private float maxOffsetX() {
        if (this.picture.getStatus() != RemotePicture.Status.SUCCESS) {
            return 1.5f;
        }
        ShieldCropMath.ImageBox box = ShieldCropMath.computeImageBox(
                this.picture.getWidth(),
                this.picture.getHeight(),
                currentData()
        );
        return Math.max(0.45f, box.drawW() * 0.5f + 0.45f);
    }

    private float maxOffsetY() {
        if (this.picture.getStatus() != RemotePicture.Status.SUCCESS) {
            return 1.5f;
        }
        ShieldCropMath.ImageBox box = ShieldCropMath.computeImageBox(
                this.picture.getWidth(),
                this.picture.getHeight(),
                currentData()
        );
        return Math.max(0.45f, box.drawH() * 0.5f + 0.45f);
    }

    private void clampOffsets() {
        float limitX = maxOffsetX();
        float limitY = maxOffsetY();
        this.offsetX = Mth.clamp(this.offsetX, -limitX, limitX);
        this.offsetY = Mth.clamp(this.offsetY, -limitY, limitY);
    }

    private boolean isInsideViewport(double mouseX, double mouseY) {
        return mouseX >= this.viewportX + 1
                && mouseX < this.viewportX + VIEWPORT_W - 1
                && mouseY >= this.viewportY + 1
                && mouseY < this.viewportY + VIEWPORT_H - 1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && isInsideViewport(event.x(), event.y())) {
            if (doubleClick) {
                centerImage();
                this.dragging = false;
                return true;
            }
            this.dragging = true;
            this.rawOffsetX = this.offsetX;
            this.rawOffsetY = this.offsetY;
            this.snappedX = false;
            this.snappedY = false;
            this.setFocused(null);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && this.dragging) {
            this.dragging = false;
            this.snappedX = false;
            this.snappedY = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (this.dragging && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.rawOffsetX += (float) (dragX / canvasW());
            this.rawOffsetY += (float) (dragY / canvasH());

            float limitX = maxOffsetX();
            float limitY = maxOffsetY();
            this.rawOffsetX = Mth.clamp(this.rawOffsetX, -limitX, limitX);
            this.rawOffsetY = Mth.clamp(this.rawOffsetY, -limitY, limitY);

            boolean allowSnap = this.minecraft == null || !this.minecraft.hasShiftDown();
            float snapX = SNAP_RADIUS_PX / canvasW();
            float snapY = SNAP_RADIUS_PX / canvasH();

            if (allowSnap && Math.abs(this.rawOffsetX) <= snapX) {
                this.offsetX = 0.0f;
                this.snappedX = true;
            } else {
                this.offsetX = this.rawOffsetX;
                this.snappedX = false;
            }

            if (allowSnap && Math.abs(this.rawOffsetY) <= snapY) {
                this.offsetY = 0.0f;
                this.snappedY = true;
            } else {
                this.offsetY = this.rawOffsetY;
                this.snappedY = false;
            }

            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (isInsideViewport(mouseX, mouseY) && verticalAmount != 0.0) {
            float oldZoom = this.zoom;
            float factor = (float) Math.pow(1.12, verticalAmount);
            float newZoom = Mth.clamp(oldZoom * factor, ShieldPictureData.MIN_ZOOM, ShieldPictureData.MAX_ZOOM);

            if (newZoom != oldZoom) {
                float relX = ((float) mouseX - canvasX()) / canvasW() - 0.5f;
                float relY = ((float) mouseY - canvasY()) / canvasH() - 0.5f;
                float ratio = newZoom / oldZoom;
                this.offsetX = relX - (relX - this.offsetX) * ratio;
                this.offsetY = relY - (relY - this.offsetY) * ratio;
                this.zoom = newZoom;
                clampOffsets();
                syncSliderFromZoom();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        float step = this.minecraft != null && this.minecraft.hasShiftDown() ? 0.05f : 0.01f;
        int key = event.key();
        if (key == SDLScancode.SDL_SCANCODE_LEFT) {
            this.offsetX -= step;
            clampOffsets();
            return true;
        } else if (key == SDLScancode.SDL_SCANCODE_RIGHT) {
            this.offsetX += step;
            clampOffsets();
            return true;
        } else if (key == SDLScancode.SDL_SCANCODE_UP) {
            this.offsetY -= step;
            clampOffsets();
            return true;
        } else if (key == SDLScancode.SDL_SCANCODE_DOWN) {
            this.offsetY += step;
            clampOffsets();
            return true;
        } else if (key == SDLScancode.SDL_SCANCODE_R) {
            rotateClockwise();
            return true;
        } else if (key == SDLScancode.SDL_SCANCODE_RETURN || key == SDLScancode.SDL_SCANCODE_KP_ENTER) {
            confirmAndClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        drawVanillaPanel(graphics, this.panelX, this.panelY, PANEL_W, PANEL_H);
        drawVanillaInsetBox(graphics, this.viewportX, this.viewportY, VIEWPORT_W, VIEWPORT_H);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        // Classic vanilla container header (#404040 without shadow on #C6C6C6 stone panel).
        graphics.text(this.font, this.title, this.panelX + 8, this.panelY + 6, 0xFF404040, false);

        // Compact plain hints between Reset and Done buttons.
        int ctrlX = this.panelX + CTRL_REL_X;
        int hintY = this.panelY + 140;
        graphics.text(this.font, HINT_DRAG, ctrlX, hintY, 0xFF555555, false);
        graphics.text(this.font, HINT_SCROLL, ctrlX, hintY + 11, 0xFF555555, false);
        graphics.text(this.font, HINT_KEYS, ctrlX, hintY + 22, 0xFF555555, false);

        renderShieldPreview(graphics, mouseX, mouseY);
    }

    private void renderShieldPreview(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int vx0 = this.viewportX + 1;
        int vy0 = this.viewportY + 1;
        int vx1 = this.viewportX + VIEWPORT_W - 1;
        int vy1 = this.viewportY + VIEWPORT_H - 1;

        drawShieldBase(graphics);

        RemotePicture.Status status = this.picture.getStatus();
        if (status == RemotePicture.Status.FETCHING) {
            String dots = LoadingDotsText.get(System.currentTimeMillis());
            int midX = this.viewportX + VIEWPORT_W / 2;
            int midY = this.viewportY + VIEWPORT_H / 2;
            graphics.centeredText(this.font, FETCHING_TEXT, midX, midY - this.font.lineHeight, 0xFFFFFFFF);
            graphics.centeredText(this.font, dots, midX, midY + 1, 0xFFA0A0A0);
            return;
        }
        if (status == RemotePicture.Status.ERROR) {
            int midX = this.viewportX + VIEWPORT_W / 2;
            int midY = this.viewportY + VIEWPORT_H / 2;
            graphics.centeredText(this.font, FAILED_TEXT, midX, midY - this.font.lineHeight / 2, 0xFFFF5555);
            return;
        }

        int imgW = this.picture.getWidth();
        int imgH = this.picture.getHeight();
        if (imgW <= 0 || imgH <= 0) {
            return;
        }

        int cx = canvasX();
        int cy = canvasY();
        int cw = canvasW();
        int ch = canvasH();

        ShieldCropMath.ImageBox box = ShieldCropMath.computeImageBox(imgW, imgH, currentData());
        float drawX = cx + box.left() * cw;
        float drawY = cy + box.top() * ch;
        float drawW = box.drawW() * cw;
        float drawH = box.drawH() * ch;

        // 1. Dimmed overflow of the photo around the shield so the player sees what gets cropped.
        graphics.enableScissor(vx0, vy0, vx1, vy1);
        drawRotatedPicture(graphics, drawX, drawY, drawW, drawH, 0x55FFFFFF);
        // Subtle 1px frame around full photo bounds when hovering or dragging.
        if (this.dragging || isInsideViewport(mouseX, mouseY)) {
            int bx = Math.round(drawX);
            int by = Math.round(drawY);
            int bw = Math.max(1, Math.round(drawW));
            int bh = Math.max(1, Math.round(drawH));
            graphics.outline(bx, by, bw, bh, 0x55FFFFFF);
        }
        graphics.disableScissor();

        // 2. Opaque shield base (so wood planks stay clean if the image is zoomed out).
        drawShieldBase(graphics);

        // 3. Full-opacity picture clipped strictly to the shield canvas.
        graphics.enableScissor(cx, cy, cx + cw, cy + ch);
        drawRotatedPicture(graphics, drawX, drawY, drawW, drawH, 0xFFFFFFFF);
        graphics.disableScissor();

        // 4. Vanilla iron rim on top when Rim is enabled.
        if (!this.fullFace) {
            drawShieldIronRim(graphics);
        }

        // 5. Crisp pixel guides: active crop frame + center snap lines while dragging.
        if (this.dragging) {
            graphics.outline(cx - 1, cy - 1, cw + 2, ch + 2, 0xCCFFFFFF);
            if (this.snappedX) {
                int midX = cx + cw / 2;
                graphics.fill(midX, cy, midX + 1, cy + ch, 0xAAFFFF55);
            }
            if (this.snappedY) {
                int midY = cy + ch / 2;
                graphics.fill(cx, midY, cx + cw, midY + 1, 0xAAFFFF55);
            }
        } else if (isInsideViewport(mouseX, mouseY)) {
            graphics.outline(cx - 1, cy - 1, cw + 2, ch + 2, 0x66FFFFFF);
        }
    }

    private void drawShieldBase(GuiGraphicsExtractor graphics) {
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                SHIELD_TEXTURE,
                this.shieldX, this.shieldY,
                1.0f, 1.0f,
                SHIELD_DRAW_W, SHIELD_DRAW_H,
                12, 22,
                64, 64,
                0xFFFFFFFF
        );
    }

    private void drawShieldIronRim(GuiGraphicsExtractor graphics) {
        graphics.blit(
                RenderPipelines.GUI_TEXTURED, SHIELD_TEXTURE,
                this.shieldX, this.shieldY,
                1.0f, 1.0f,
                12 * PIXEL_SCALE, PIXEL_SCALE,
                12, 1, 64, 64, 0xFFFFFFFF
        );
        graphics.blit(
                RenderPipelines.GUI_TEXTURED, SHIELD_TEXTURE,
                this.shieldX, this.shieldY + 21 * PIXEL_SCALE,
                1.0f, 22.0f,
                12 * PIXEL_SCALE, PIXEL_SCALE,
                12, 1, 64, 64, 0xFFFFFFFF
        );
        graphics.blit(
                RenderPipelines.GUI_TEXTURED, SHIELD_TEXTURE,
                this.shieldX, this.shieldY + PIXEL_SCALE,
                1.0f, 2.0f,
                PIXEL_SCALE, 20 * PIXEL_SCALE,
                1, 20, 64, 64, 0xFFFFFFFF
        );
        graphics.blit(
                RenderPipelines.GUI_TEXTURED, SHIELD_TEXTURE,
                this.shieldX + 11 * PIXEL_SCALE, this.shieldY + PIXEL_SCALE,
                12.0f, 2.0f,
                PIXEL_SCALE, 20 * PIXEL_SCALE,
                1, 20, 64, 64, 0xFFFFFFFF
        );
    }

    private void drawRotatedPicture(
            GuiGraphicsExtractor graphics,
            float drawX,
            float drawY,
            float drawW,
            float drawH,
            int argbColor
    ) {
        int rot = Math.floorMod(this.rotation, 4);
        float centerX = drawX + drawW * 0.5f;
        float centerY = drawY + drawH * 0.5f;
        float unrotW = (rot % 2 == 0) ? drawW : drawH;
        float unrotH = (rot % 2 == 0) ? drawH : drawW;

        int w = Math.max(1, Math.round(unrotW));
        int h = Math.max(1, Math.round(unrotH));
        int localX = -w / 2;
        int localY = -h / 2;

        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX, centerY);
        if (rot != 0) {
            graphics.pose().rotate((float) (rot * Math.PI * 0.5));
        }
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                this.picture.getTextureIdentifier(),
                localX, localY,
                0.0f, 0.0f,
                w, h,
                w, h,
                w, h,
                argbColor
        );
        graphics.pose().popMatrix();
    }

    private static void drawVanillaPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x + 2, y, x + w - 2, y + 1, 0xFF000000);
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, 0xFF000000);
        g.fill(x, y + 2, x + 1, y + h - 2, 0xFF000000);
        g.fill(x + w - 1, y + 2, x + w, y + h - 2, 0xFF000000);
        g.fill(x + 1, y + 1, x + 2, y + 2, 0xFF000000);
        g.fill(x + w - 2, y + 1, x + w - 1, y + 2, 0xFF000000);
        g.fill(x + 1, y + h - 2, x + 2, y + h - 1, 0xFF000000);
        g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, 0xFF000000);

        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFFC6C6C6);

        g.fill(x + 2, y + 1, x + w - 3, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 2, x + 3, y + h - 3, 0xFFFFFFFF);

        g.fill(x + 3, y + h - 3, x + w - 2, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 2, 0xFF555555);

        g.fill(x + w - 3, y + 1, x + w - 2, y + 3, 0xFFC6C6C6);
        g.fill(x + w - 2, y + 2, x + w - 1, y + 3, 0xFFC6C6C6);
        g.fill(x + 1, y + h - 3, x + 3, y + h - 2, 0xFFC6C6C6);
        g.fill(x + 2, y + h - 2, x + 3, y + h - 1, 0xFFC6C6C6);
    }

    private static void drawVanillaInsetBox(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w - 1, y + 1, 0xFF373737);
        g.fill(x, y, x + 1, y + h - 1, 0xFF373737);
        g.fill(x + 1, y + h - 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + w - 1, y, x + w, y + 1, 0xFF8B8B8B);
        g.fill(x, y + h - 1, x + 1, y + h, 0xFF8B8B8B);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF1F1F1F);
    }

    private void confirmAndClose() {
        if (!this.decisionSent) {
            this.decisionSent = true;
            if (ClientPlayNetworking.canSend(SaveShieldEditPayload.TYPE)) {
                ClientPlayNetworking.send(new SaveShieldEditPayload(this.editToken, currentData()));
            }
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }

    private void cancelAndClose() {
        if (!this.decisionSent) {
            this.decisionSent = true;
            if (ClientPlayNetworking.canSend(CancelShieldEditPayload.TYPE)) {
                ClientPlayNetworking.send(new CancelShieldEditPayload(this.editToken));
            }
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }

    @Override
    public void onClose() {
        cancelAndClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static double zoomToSlider(float zoom) {
        float clamped = Mth.clamp(zoom, ShieldPictureData.MIN_ZOOM, ShieldPictureData.MAX_ZOOM);
        return Mth.clamp((Math.log(clamped) - LOG_MIN_ZOOM) / (LOG_MAX_ZOOM - LOG_MIN_ZOOM), 0.0, 1.0);
    }

    private static float sliderToZoom(double slider) {
        double clamped = Mth.clamp(slider, 0.0, 1.0);
        return (float) Math.exp(LOG_MIN_ZOOM + clamped * (LOG_MAX_ZOOM - LOG_MIN_ZOOM));
    }

    private final class ZoomSlider extends AbstractSliderButton {
        private boolean suppressApply;

        public ZoomSlider(int x, int y, int width, int height, double initialSliderValue) {
            super(x, y, width, height, Component.empty(), initialSliderValue);
            updateMessage();
        }

        public void setSliderValueQuietly(double newValue) {
            this.suppressApply = true;
            this.value = Mth.clamp(newValue, 0.0, 1.0);
            updateMessage();
            this.suppressApply = false;
        }

        @Override
        protected void updateMessage() {
            int pct = Math.round(sliderToZoom(this.value) * 100.0f);
            setMessage(Component.translatable("screen.camerapture_shields.editor.zoom", pct));
        }

        @Override
        protected void applyValue() {
            if (this.suppressApply) {
                return;
            }
            ShieldPictureEditorScreen.this.zoom = sliderToZoom(this.value);
            ShieldPictureEditorScreen.this.clampOffsets();
        }
    }
}
