package com.cameraptureshields.client;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.client.gui.ShieldPictureEditorScreen;
import com.cameraptureshields.data.ShieldPictureData;
import com.cameraptureshields.net.OpenShieldEditorPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ShieldItem;

import java.util.UUID;

public class CameraptureShieldsClient implements ClientModInitializer {
    private static volatile PendingClientOpen pendingOpen;

    @Override
    public void onInitializeClient() {
        // Queue opening for END_CLIENT_TICK so ClientboundContainerClosePacket (processed by
        // minecraft.packetProcessor() during the tick) finishes closing AnvilScreen first.
        ClientPlayNetworking.registerGlobalReceiver(OpenShieldEditorPayload.TYPE, (payload, context) ->
                pendingOpen = new PendingClientOpen(payload.editToken(), payload.initialData(), 0)
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            PendingClientOpen open = pendingOpen;
            if (open == null) {
                return;
            }
            if (client.player == null || client.level == null) {
                pendingOpen = null;
                return;
            }
            // Wait up to 4 ticks if AnvilScreen is still waiting for its close packet.
            if (client.gui.screen() instanceof AnvilScreen && open.waitedTicks() < 4) {
                pendingOpen = new PendingClientOpen(open.editToken(), open.initialData(), open.waitedTicks() + 1);
                return;
            }
            pendingOpen = null;
            client.gui.setScreen(new ShieldPictureEditorScreen(open.editToken(), open.initialData()));
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> pendingOpen = null);

        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            if (!(stack.getItem() instanceof ShieldItem)) {
                return;
            }
            ShieldPictureData data = stack.get(CameraptureShields.SHIELD_PICTURE);
            if (data == null || data.creator().isEmpty()) {
                return;
            }
            lines.add(Component.translatable(
                    "tooltip.camerapture_shields.picture_by",
                    Component.literal(data.creator()).withStyle(ChatFormatting.GRAY)
            ).withStyle(ChatFormatting.DARK_GRAY));
        });
    }

    private record PendingClientOpen(UUID editToken, ShieldPictureData initialData, int waitedTicks) {
    }
}
