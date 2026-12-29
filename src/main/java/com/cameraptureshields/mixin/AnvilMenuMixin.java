package com.cameraptureshields.mixin;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.data.ShieldEditManager;
import com.cameraptureshields.data.ShieldPictureData;
import me.chrr.camerapture.Camerapture;
import me.chrr.camerapture.item.PictureItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin extends ItemCombinerMenu {
    @Shadow
    private int repairItemCountCost;

    @Shadow
    @Nullable
    private String itemName;

    @Shadow
    @Final
    private DataSlot cost;

    @Shadow
    private boolean onlyRenaming;

    @Unique
    private boolean cameraptureShields$isPictureRecipe;

    @Unique
    @Nullable
    private UUID cameraptureShields$pendingEditToken;

    @Unique
    @Nullable
    private ShieldPictureData cameraptureShields$pendingData;

    protected AnvilMenuMixin(
            @Nullable MenuType<?> menuType,
            int containerId,
            Inventory inventory,
            ContainerLevelAccess access,
            ItemCombinerMenuSlotDefinition slotDefinition
    ) {
        super(menuType, containerId, inventory, access, slotDefinition);
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void cameraptureShields$createPictureShieldResult(CallbackInfo ci) {
        ItemStack primary = this.inputSlots.getItem(0);
        ItemStack secondary = this.inputSlots.getItem(1);

        if (primary.isEmpty()
                || primary.getCount() != 1
                || !(primary.getItem() instanceof ShieldItem)
                || secondary.isEmpty()
                || !secondary.is(Camerapture.PICTURE)) {
            this.cameraptureShields$isPictureRecipe = false;
            this.cameraptureShields$pendingEditToken = null;
            this.cameraptureShields$pendingData = null;
            return;
        }

        PictureItem.PictureData picData = PictureItem.getPictureData(secondary);
        if (picData == null || picData.id() == null) {
            this.cameraptureShields$isPictureRecipe = false;
            this.cameraptureShields$pendingEditToken = null;
            this.cameraptureShields$pendingData = null;
            return;
        }

        this.cameraptureShields$isPictureRecipe = true;
        this.onlyRenaming = false;
        this.repairItemCountCost = 1;

        ItemStack result = primary.copy();
        ShieldPictureData existing = primary.get(CameraptureShields.SHIELD_PICTURE);
        ShieldPictureData shieldData = (existing != null && picData.id().equals(existing.pictureId()))
                ? existing
                : ShieldPictureData.defaultFor(picData);
        result.set(CameraptureShields.SHIELD_PICTURE, shieldData);

        if (!this.player.level().isClientSide()) {
            UUID token = UUID.randomUUID();
            result.set(CameraptureShields.PENDING_EDIT_TOKEN, token);
            this.cameraptureShields$pendingEditToken = token;
            this.cameraptureShields$pendingData = shieldData;
        } else {
            result.remove(CameraptureShields.PENDING_EDIT_TOKEN);
            this.cameraptureShields$pendingEditToken = null;
            this.cameraptureShields$pendingData = shieldData;
        }

        int xpCost = 1;
        if (this.itemName != null && !StringUtil.isBlank(this.itemName)) {
            if (!this.itemName.equals(primary.getHoverName().getString())) {
                result.set(DataComponents.CUSTOM_NAME, Component.literal(this.itemName));
                xpCost += 1;
            }
        } else if (this.itemName != null && primary.has(DataComponents.CUSTOM_NAME)) {
            result.remove(DataComponents.CUSTOM_NAME);
            xpCost += 1;
        }

        this.resultSlots.setItem(0, result);
        this.cost.set(xpCost);
        this.broadcastChanges();
        ci.cancel();
    }

    @Inject(method = "onTake", at = @At("HEAD"))
    private void cameraptureShields$onTakePictureShield(Player player, ItemStack stack, CallbackInfo ci) {
        if (!this.cameraptureShields$isPictureRecipe || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        // Read from menu fields rather than `stack`: on Shift-Click (QUICK_MOVE), ItemCombinerMenu
        // empties `stack` via moveItemStackTo BEFORE calling slot.onTake(player, stack), so
        // stack.get(...) returns null for emptied stacks.
        UUID editToken = this.cameraptureShields$pendingEditToken;
        ShieldPictureData initialData = this.cameraptureShields$pendingData;
        if (editToken == null || initialData == null) {
            return;
        }

        ItemStack originalShield = this.inputSlots.getItem(0);
        ItemStack originalPicture = this.inputSlots.getItem(1);
        if (originalShield.isEmpty() || originalPicture.isEmpty()) {
            return;
        }

        int xpSpent = serverPlayer.hasInfiniteMaterials() ? 0 : Math.max(0, this.cost.get());

        this.cameraptureShields$pendingEditToken = null;
        this.cameraptureShields$pendingData = null;

        ShieldEditManager.beginSession(
                serverPlayer,
                editToken,
                initialData,
                originalShield,
                originalPicture,
                xpSpent
        );
    }
}
