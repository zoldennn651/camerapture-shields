package com.cameraptureshields;

import com.cameraptureshields.data.ShieldEditManager;
import com.cameraptureshields.data.ShieldPictureData;
import com.cameraptureshields.net.CancelShieldEditPayload;
import com.cameraptureshields.net.OpenShieldEditorPayload;
import com.cameraptureshields.net.SaveShieldEditPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

public class CameraptureShields implements ModInitializer {
    public static final String MOD_ID = "camerapture_shields";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final DataComponentType<ShieldPictureData> SHIELD_PICTURE = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            id("shield_picture"),
            DataComponentType.<ShieldPictureData>builder()
                    .persistent(ShieldPictureData.CODEC)
                    .networkSynchronized(ShieldPictureData.STREAM_CODEC)
                    .build()
    );

    public static final DataComponentType<UUID> PENDING_EDIT_TOKEN = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            id("pending_edit_token"),
            DataComponentType.<UUID>builder()
                    .persistent(UUIDUtil.AUTHLIB_CODEC)
                    .networkSynchronized(UUIDUtil.STREAM_CODEC)
                    .build()
    );

    private int pruneTicker;

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(
                OpenShieldEditorPayload.TYPE,
                OpenShieldEditorPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                SaveShieldEditPayload.TYPE,
                SaveShieldEditPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                CancelShieldEditPayload.TYPE,
                CancelShieldEditPayload.STREAM_CODEC
        );

        ServerPlayNetworking.registerGlobalReceiver(SaveShieldEditPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        ShieldEditManager.applyEdit(context.player(), payload.editToken(), payload.updatedData())
                )
        );

        ServerPlayNetworking.registerGlobalReceiver(CancelShieldEditPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        ShieldEditManager.cancelEdit(context.player(), payload.editToken())
                )
        );

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                ShieldEditManager.onPlayerJoin(handler.player)
        );

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                ShieldEditManager.onDisconnect(handler.player)
        );

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ShieldEditManager.tick(server);
            if (++this.pruneTicker >= 200) {
                this.pruneTicker = 0;
                ShieldEditManager.pruneExpired(server);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> ShieldEditManager.clearAll());

        // Allow washing a picture off a shield using a water cauldron, matching vanilla banner washing.
        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
            if (player.isSpectator() || player.isShiftKeyDown()) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof ShieldItem) || !stack.has(SHIELD_PICTURE)) {
                return InteractionResult.PASS;
            }
            BlockState state = level.getBlockState(hitResult.getBlockPos());
            if (!state.is(Blocks.WATER_CAULDRON)) {
                return InteractionResult.PASS;
            }
            if (!level.mayInteract(player, hitResult.getBlockPos())) {
                return InteractionResult.PASS;
            }
            if (state.getValue(LayeredCauldronBlock.LEVEL) <= 0) {
                return InteractionResult.PASS;
            }
            if (!level.isClientSide()) {
                stack.remove(SHIELD_PICTURE);
                stack.remove(PENDING_EDIT_TOKEN);
                LayeredCauldronBlock.lowerFillLevel(state, level, hitResult.getBlockPos());
                level.playSound(null, hitResult.getBlockPos(), SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.7f, 1.1f);
            }
            return InteractionResult.SUCCESS;
        });

        LOGGER.info("Camerapture Shields initialized");
    }
}
