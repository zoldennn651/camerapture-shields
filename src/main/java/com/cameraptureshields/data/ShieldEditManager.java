package com.cameraptureshields.data;

import com.cameraptureshields.CameraptureShields;
import com.cameraptureshields.net.OpenShieldEditorPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;

import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class ShieldEditManager {
    private static final long SESSION_TIMEOUT_MS = 10L * 60L * 1000L;
    private static final Map<UUID, PendingSession> SESSIONS = new ConcurrentHashMap<>();
    private static final Queue<PendingOpen> PENDING_OPENS = new ConcurrentLinkedQueue<>();

    private ShieldEditManager() {
    }

    public static void beginSession(
            ServerPlayer player,
            UUID editToken,
            ShieldPictureData initialData,
            ItemStack originalShield,
            ItemStack originalPicture,
            int xpSpent
    ) {
        // Clean any stale previous session for this player before opening a new one.
        PendingSession prev = SESSIONS.remove(player.getUUID());
        if (prev != null) {
            stripEditToken(player, prev.editToken());
        }

        ItemStack cleanOriginalShield = originalShield.copy();
        cleanOriginalShield.remove(CameraptureShields.PENDING_EDIT_TOKEN);

        PendingSession session = new PendingSession(
                editToken,
                initialData,
                cleanOriginalShield,
                originalPicture.copyWithCount(1),
                Math.max(0, xpSpent),
                System.currentTimeMillis()
        );
        SESSIONS.put(player.getUUID(), session);

        // Always defer via server tick queue (NEVER server.execute, which runs synchronously on the
        // server thread right inside onTake before AbstractContainerMenu.doClick sets carried!).
        PENDING_OPENS.add(new PendingOpen(player.getUUID(), editToken, session));
    }

    public static void tick(MinecraftServer server) {
        PendingOpen open;
        while ((open = PENDING_OPENS.poll()) != null) {
            ServerPlayer player = server.getPlayerList().getPlayer(open.playerId());
            if (player == null || player.hasDisconnected() || !player.isAlive()) {
                SESSIONS.remove(open.playerId(), open.session());
                if (player != null) {
                    stripEditToken(player, open.editToken());
                }
                continue;
            }

            // Ensure session is still the active one for this player.
            if (SESSIONS.get(open.playerId()) != open.session()) {
                continue;
            }

            // Close the anvil cleanly after doClick has finished: moves any cursor-carried shield
            // into player inventory and returns any leftover input items.
            player.closeContainer();

            int slot = findTokenSlot(player.getInventory(), open.editToken());
            if (slot < 0) {
                SESSIONS.remove(open.playerId(), open.session());
                continue;
            }

            if (ServerPlayNetworking.canSend(player, OpenShieldEditorPayload.TYPE)) {
                ServerPlayNetworking.send(player, new OpenShieldEditorPayload(open.editToken(), open.session().initialData()));
            } else {
                SESSIONS.remove(open.playerId(), open.session());
                stripEditToken(player, open.editToken());
            }
        }
    }

    public static void applyEdit(ServerPlayer player, UUID editToken, ShieldPictureData submittedData) {
        PendingSession session = SESSIONS.get(player.getUUID());
        if (session == null || !session.editToken().equals(editToken)) {
            return;
        }
        if (!SESSIONS.remove(player.getUUID(), session)) {
            return;
        }

        int slot = findTokenSlot(player.getInventory(), editToken);
        if (slot < 0 || !player.isAlive() || player.hasDisconnected()) {
            return;
        }

        ItemStack stack = player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof ShieldItem)) {
            stack.remove(CameraptureShields.PENDING_EDIT_TOKEN);
            return;
        }

        ShieldPictureData safeData = submittedData.sanitizedKeepingIdentity(session.initialData());
        stack.set(CameraptureShields.SHIELD_PICTURE, safeData);
        stack.remove(CameraptureShields.PENDING_EDIT_TOKEN);
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();

        player.level().playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.UI_LOOM_TAKE_RESULT,
                SoundSource.PLAYERS,
                0.8f,
                1.0f
        );
    }

    public static void cancelEdit(ServerPlayer player, UUID editToken) {
        PendingSession session = SESSIONS.get(player.getUUID());
        if (session == null || !session.editToken().equals(editToken)) {
            return;
        }
        if (!SESSIONS.remove(player.getUUID(), session)) {
            return;
        }

        int slot = findTokenSlot(player.getInventory(), editToken);
        if (slot < 0 || !player.isAlive() || player.hasDisconnected()) {
            return;
        }

        ItemStack stack = player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof ShieldItem)
                || player.containerMenu != player.inventoryMenu
                || stack.getDamageValue() != session.originalShield().getDamageValue()
                || isExpired(session)) {
            stack.remove(CameraptureShields.PENDING_EDIT_TOKEN);
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
            return;
        }

        player.getInventory().setItem(slot, session.originalShield().copy());
        if (!session.originalPicture().isEmpty()) {
            player.getInventory().placeItemBackInInventory(session.originalPicture().copy(), Prediction.PREDICTED);
        }
        if (session.xpSpent() > 0 && !player.hasInfiniteMaterials()) {
            player.giveExperienceLevels(session.xpSpent());
        }
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    public static void onPlayerJoin(ServerPlayer player) {
        stripAllEditTokens(player);
    }

    public static void onDisconnect(ServerPlayer player) {
        PendingSession session = SESSIONS.remove(player.getUUID());
        if (session != null) {
            stripEditToken(player, session.editToken());
        }
    }

    public static void pruneExpired(MinecraftServer server) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        SESSIONS.entrySet().removeIf(entry -> {
            PendingSession session = entry.getValue();
            if (now - session.createdAtMs() > SESSION_TIMEOUT_MS) {
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player != null) {
                    stripEditToken(player, session.editToken());
                }
                return true;
            }
            return false;
        });
    }

    public static void clearAll() {
        SESSIONS.clear();
        PENDING_OPENS.clear();
    }

    private static boolean isExpired(PendingSession session) {
        return System.currentTimeMillis() - session.createdAtMs() > SESSION_TIMEOUT_MS;
    }

    private static void stripEditToken(ServerPlayer player, UUID editToken) {
        int slot = findTokenSlot(player.getInventory(), editToken);
        if (slot >= 0) {
            player.getInventory().getItem(slot).remove(CameraptureShields.PENDING_EDIT_TOKEN);
            player.getInventory().setChanged();
        }
    }

    private static void stripAllEditTokens(ServerPlayer player) {
        Inventory inv = player.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.has(CameraptureShields.PENDING_EDIT_TOKEN)) {
                stack.remove(CameraptureShields.PENDING_EDIT_TOKEN);
                changed = true;
            }
        }
        if (changed) {
            inv.setChanged();
            player.inventoryMenu.broadcastChanges();
        }
    }

    public static int findTokenSlot(Inventory inventory, UUID editToken) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                UUID token = stack.get(CameraptureShields.PENDING_EDIT_TOKEN);
                if (editToken.equals(token)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private record PendingOpen(UUID playerId, UUID editToken, PendingSession session) {
    }

    private record PendingSession(
            UUID editToken,
            ShieldPictureData initialData,
            ItemStack originalShield,
            ItemStack originalPicture,
            int xpSpent,
            long createdAtMs
    ) {
    }
}
