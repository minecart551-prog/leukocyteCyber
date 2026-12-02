package xyz.nucleoid.leukocyte.build;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import xyz.nucleoid.leukocyte.integration.ArmourersWorkshopIntegration;
import xyz.nucleoid.leukocyte.item.ToolItems;

import java.util.*;

public final class BuildModeManager {
    private static final Map<UUID, ActiveBuilder> activeBuilders = new HashMap<>();
    private static int tickCounter = 0;

    public record ActiveBuilder(
        UUID uuid,
        BuildArea buildArea,
        BlockPos returnPos,
        RegistryKey<World> returnWorld,
        GameMode savedGameMode
    ) {}

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(BuildModeManager::onServerTick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            BuildModeManager.onPlayerJoin(handler.player);
        });
        // Drop the in-memory builder when a player disconnects. Their session stays
        // persisted in BuildModeState and is restored on rejoin, but the live registry
        // must only hold online players so isInBuildMode() stays accurate.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            activeBuilders.remove(handler.player.getUuid());
        });
    }

    private static void onServerTick(MinecraftServer server) {
        tickCounter++;
        if (tickCounter % 20 != 0) return;

        var overworld = server.getOverworld();
        var build = LeukocyteBuild.get(overworld);
        var blocked = build.getGlobalBlockedItems();
        var limitedAllowed = build.getLimitedAllowedItems();

        for (var entry : activeBuilders.entrySet()) {
            var player = server.getPlayerManager().getPlayer(entry.getKey());
            var builder = entry.getValue();

            if (player == null) continue;

            var liveArea = build.getArea(builder.buildArea().name());
            boolean limited = liveArea != null
                ? liveArea.limitedMode()
                : builder.buildArea().limitedMode();
            if (!blocked.isEmpty() || limited) {
                var inventory = player.getInventory();
                for (int i = 0; i < inventory.size(); i++) {
                    var stack = inventory.getStack(i);
                    if (!stack.isEmpty()) {
                        String itemId = net.minecraft.registry.Registries.ITEM.getId(stack.getItem()).toString();
                        // The global blacklist always wins; in a limited area anything that is not
                        // on the allowed list is cleared as well. Leukocyte's own tools (a stick
                        // and a blaze rod) are always kept so the GUI stays usable, unless an
                        // admin has explicitly blacklisted their base item.
                        boolean tool = ToolItems.isAnyLeukocyteTool(stack);
                        if (blocked.contains(itemId)
                            || (!tool && limited && !limitedAllowed.contains(itemId))) {
                            inventory.setStack(i, ItemStack.EMPTY);
                        }
                    }
                }
            }

            var currentWorld = player.getWorld().getRegistryKey();
            var expectedWorld = builder.buildArea().dimension();

            if (!currentWorld.equals(expectedWorld) || !builder.buildArea().contains(player.getBlockPos())) {
                var targetWorld = server.getWorld(expectedWorld);
                if (targetWorld != null) {
                    var center = builder.buildArea().center();
                    player.teleport(targetWorld, center.getX() + 0.5, center.getY(), center.getZ() + 0.5,
                        player.getYaw(), player.getPitch());
                    player.sendMessage(Text.literal("§cYou left the build area! Teleported back."), true);
                }
            }
        }
    }

    public static void verifyAndEnter(ServerPlayerEntity player, BuildArea area) {
        if (activeBuilders.containsKey(player.getUuid())) {
            player.sendMessage(Text.literal("§cYou are already in build mode!"), false);
            return;
        }

        var server = player.getServer();
        var build = LeukocyteBuild.get(server.getOverworld());
        String playerName = player.getName().getString();

        // A name on this area's *enabled* whitelist is an explicit grant from an admin, so it
        // outranks both gates below: the global block list, and the Mojang account check that
        // rejects cracked/offline accounts. This is what lets a globally blocked player, or a
        // cracked player, enter an area that has deliberately whitelisted them. When the
        // whitelist is off, or the name is missing from it, this stays false and both gates
        // behave exactly as before.
        boolean whitelistedHere = area.whitelistEnabled() && area.whitelist().contains(playerName);

        if (build.getGlobalBlockedPlayers().contains(playerName) && !whitelistedHere) {
            player.sendMessage(Text.literal("§cYou are blocked from using build mode!"), false);
            return;
        }

        if (area.whitelistEnabled() && !area.whitelist().contains(playerName)) {
            player.sendMessage(Text.literal("§cYou are not in the whitelist for this build area!"), false);
            return;
        }

        if (player.hasPermissionLevel(4) || build.isCrackedWhitelisted(playerName) || whitelistedHere) {
            enterBuildModeVerified(player, area);
            return;
        }

        // Only players with no enabled-whitelist entry ever reach account verification — a
        // whitelisted name already returned above, which is precisely what lets a cracked
        // account into the areas that have listed it.
        var uuid = player.getUuid();
        AccountVerifier.verify(playerName).thenAccept(result -> server.execute(() -> {
            var online = server.getPlayerManager().getPlayer(uuid);
            if (online == null) return;
            if (activeBuilders.containsKey(uuid)) return;

            switch (result) {
                case OFFICIAL -> enterBuildModeVerified(online, area);
                case CRACKED -> online.sendMessage(Text.literal("§cYou are not whitelisted"), false);
                case UNKNOWN -> online.sendMessage(
                    Text.literal("§cCould not verify your account with Mojang. Please try again."), false);
            }
        }));
    }

    private static boolean enterBuildModeVerified(ServerPlayerEntity player, BuildArea area) {
        // Every way into build mode funnels through here, so this is the one place the check
        // belongs: putting it in verifyAndEnter would let the async account-verification path
        // slip past it.
        if (ArmourersWorkshopIntegration.hasCosmetics(player)) {
            player.sendMessage(Text.literal(
                "§cRemove your Armourer's Workshop cosmetics before entering build mode!"), false);
            return false;
        }

        var returnPos = player.getBlockPos().mutableCopy();
        var returnWorld = player.getWorld().getRegistryKey();
        var savedGameMode = player.interactionManager.getGameMode();

        var builder = new ActiveBuilder(player.getUuid(), area, returnPos, returnWorld, savedGameMode);
        activeBuilders.put(player.getUuid(), builder);

        saveBuilder(player.getServer(), builder);

        player.changeGameMode(GameMode.CREATIVE);

        xyz.nucleoid.leukocyte.network.ServerBuildPacketHandler.sendBuildData(player);
        xyz.nucleoid.leukocyte.network.ServerBuildPacketHandler.sendBuildModeStatus(player, true);

        var center = area.center();
        var targetWorld = player.getServer().getWorld(area.dimension());
        if (targetWorld != null) {
            player.teleport(targetWorld, center.getX() + 0.5, center.getY(), center.getZ() + 0.5,
                player.getYaw(), player.getPitch());
        }

        player.sendMessage(Text.literal("§aBuild mode enabled!"), false);
        player.sendMessage(Text.literal("§7Area: §f" + area.name()), false);
        if (area.limitedMode()) {
            player.sendMessage(Text.literal("§7Mode: §cLimited build mode"), false);
        }
        player.sendMessage(Text.literal("§7Type §f/exit §7to leave."), false);

        return true;
    }

    public static boolean exitBuildMode(ServerPlayerEntity player) {
        return exitBuildModeByUUID(player.getServer(), player.getUuid());
    }

    private static boolean exitBuildModeByUUID(MinecraftServer server, UUID uuid) {
        var builder = activeBuilders.remove(uuid);
        if (builder != null) {
            removeBuilder(server, uuid);
        }

        var player = server.getPlayerManager().getPlayer(uuid);
        if (player == null) return builder != null;

        // Always force survival, even when no builder is registered. A player who rejoins
        // while their build session is not being restored (Mojang verification
        // UNKNOWN/CRACKED, or an admin who was creative beforehand) inherits creative from
        // playerdata, and /exit would otherwise be a silent no-op leaving them stuck there.
        // Deliberately unconditional: /exit is the escape hatch.
        player.changeGameMode(GameMode.SURVIVAL);

        if (builder == null) {
            player.sendMessage(Text.literal("§aYou are now in survival."), false);
            return false;
        }

        player.getInventory().clear();
        var cosmeticsCleared = ArmourersWorkshopIntegration.clearCosmetics(player);
        xyz.nucleoid.leukocyte.network.ServerBuildPacketHandler.sendBuildModeStatus(player, false);

        var returnWorld = server.getWorld(builder.returnWorld());
        if (returnWorld != null) {
            player.teleport(returnWorld,
                builder.returnPos().getX() + 0.5,
                builder.returnPos().getY(),
                builder.returnPos().getZ() + 0.5,
                player.getYaw(), player.getPitch());
        }

        player.sendMessage(Text.literal("§aBuild mode disabled. Inventory cleared."), false);
        if (cosmeticsCleared) {
            player.sendMessage(Text.literal("§7Armourer's Workshop cosmetics removed."), false);
        }

        return true;
    }

    public static void onPlayerJoin(ServerPlayerEntity player) {
        var overworld = player.getServer().getOverworld();
        var state = BuildModeState.get(overworld);
        var saved = state.getBuilder(player.getUuid());
        if (saved == null) return;

        var server = player.getServer();
        var uuid = player.getUuid();
        var build = LeukocyteBuild.get(overworld);
        String playerName = player.getName().getString();

        if (player.hasPermissionLevel(4) || build.isCrackedWhitelisted(playerName)) {
            restoreBuilder(player, saved);
            return;
        }

        AccountVerifier.verify(playerName).thenAccept(result -> server.execute(() -> {
            var online = server.getPlayerManager().getPlayer(uuid);
            if (online == null) return;

            switch (result) {
                case OFFICIAL -> restoreBuilder(online, saved);
                case CRACKED -> {
                    state.removeBuilder(uuid);
                    online.sendMessage(Text.literal("§cYou are not whitelisted"), false);
                }
                case UNKNOWN -> online.sendMessage(
                    Text.literal("§cCould not verify your account with Mojang. Use /build to retry."), false);
            }
        }));
    }

    private static void restoreBuilder(ServerPlayerEntity player, BuildModeState.SavedBuilder saved) {
        var builder = new ActiveBuilder(
            saved.uuid(),
            saved.buildArea(),
            saved.returnPos(),
            saved.returnWorld(),
            saved.savedGameMode()
        );
        activeBuilders.put(player.getUuid(), builder);

        player.changeGameMode(GameMode.CREATIVE);
        xyz.nucleoid.leukocyte.network.ServerBuildPacketHandler.sendBuildData(player);
        xyz.nucleoid.leukocyte.network.ServerBuildPacketHandler.sendBuildModeStatus(player, true);

        var center = builder.buildArea().center();
        var targetWorld = player.getServer().getWorld(builder.buildArea().dimension());
        if (targetWorld != null) {
            player.teleport(targetWorld, center.getX() + 0.5, center.getY(), center.getZ() + 0.5,
                player.getYaw(), player.getPitch());
        }

        player.sendMessage(Text.literal("§aBuild mode restored!"), false);
        player.sendMessage(Text.literal("§7Area: §f" + builder.buildArea().name()), false);
        if (builder.buildArea().limitedMode()) {
            player.sendMessage(Text.literal("§7Mode: §cLimited build mode"), false);
        }
        player.sendMessage(Text.literal("§7Type §f/exit §7to leave."), false);
    }

    private static void saveBuilder(MinecraftServer server, ActiveBuilder builder) {
        var overworld = server.getOverworld();
        var state = BuildModeState.get(overworld);
        state.addBuilder(builder);
    }

    private static void removeBuilder(MinecraftServer server, UUID uuid) {
        var overworld = server.getOverworld();
        var state = BuildModeState.get(overworld);
        state.removeBuilder(uuid);
    }

    public static boolean isInBuildMode(UUID uuid) {
        return activeBuilders.containsKey(uuid);
    }

    public static ActiveBuilder getBuilder(UUID uuid) {
        return activeBuilders.get(uuid);
    }

    public static String getItemRestrictionReason(PlayerEntity player, String itemId) {
        return getItemRestrictionReason(player, itemId, false);
    }

    // Stack-aware variant so the build and shape tools (vanilla stick/blaze rod) are not
    // stripped by limited mode. An explicit blacklist entry for the base item still wins.
    public static String getItemRestrictionReason(PlayerEntity player, ItemStack stack) {
        if (stack.isEmpty()) return null;
        String itemId = net.minecraft.registry.Registries.ITEM.getId(stack.getItem()).toString();
        return getItemRestrictionReason(player, itemId, ToolItems.isAnyLeukocyteTool(stack));
    }

    // Returns null when the item is usable by this builder, otherwise a short reason that
    // callers can turn into a player-facing message. The global block list is checked first so
    // it always overrides the limited-mode allowed list.
    private static String getItemRestrictionReason(PlayerEntity player, String itemId, boolean tool) {
        var builder = activeBuilders.get(player.getUuid());
        if (builder == null) return null;

        var server = player.getServer();
        if (server == null) return null;

        var build = LeukocyteBuild.get(server.getOverworld());
        if (build.getGlobalBlockedItems().contains(itemId)) {
            return "blocked in build mode";
        }

        var liveArea = build.getArea(builder.buildArea().name());
        boolean limited = liveArea != null
            ? liveArea.limitedMode()
            : builder.buildArea().limitedMode();
        if (!tool && limited && !build.getLimitedAllowedItems().contains(itemId)) {
            return "not allowed in limited build mode";
        }

        return null;
    }

    public static boolean isItemRestricted(PlayerEntity player, String itemId) {
        return getItemRestrictionReason(player, itemId) != null;
    }

    public static Collection<ActiveBuilder> getActiveBuilders() {
        return activeBuilders.values();
    }

    public static boolean isInsideBuildArea(PlayerEntity player) {
        var builder = activeBuilders.get(player.getUuid());
        if (builder == null) return false;
        return builder.buildArea().dimension().equals(player.getWorld().getRegistryKey())
            && builder.buildArea().contains(player.getBlockPos());
    }

    public static boolean isBlockInBuildArea(PlayerEntity player, BlockPos blockPos) {
        var builder = activeBuilders.get(player.getUuid());
        if (builder == null) return false;
        return builder.buildArea().dimension().equals(player.getWorld().getRegistryKey())
            && builder.buildArea().contains(blockPos);
    }
}
