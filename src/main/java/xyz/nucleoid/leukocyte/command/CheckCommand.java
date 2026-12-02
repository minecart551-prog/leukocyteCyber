package xyz.nucleoid.leukocyte.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import xyz.nucleoid.leukocyte.Leukocyte;
import xyz.nucleoid.leukocyte.build.LeukocyteBuild;
import xyz.nucleoid.leukocyte.roles.PermissionAccessor;
import xyz.nucleoid.stimuli.EventSource;

import java.util.ArrayList;

import static net.minecraft.server.command.CommandManager.literal;

/**
 * Player-facing location checks:
 * /buildcheck  - the build area(s) the player is standing in.
 * /regioncheck - the authorities (and the shapes of theirs) covering the player, highest priority first.
 */
public final class CheckCommand {
    private CheckCommand() {
    }

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(
            literal("buildcheck")
                .executes(CheckCommand::buildCheck)
        );

        dispatcher.register(
            literal("regioncheck")
                .requires(source -> PermissionAccessor.INSTANCE.hasPermission(source, "leukocyte.commands", 4))
                .executes(CheckCommand::regionCheck)
        );
    }

    private static int buildCheck(CommandContext<ServerCommandSource> context) {
        var source = context.getSource();
        var player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("This command can only be run by a player."));
            return 0;
        }

        var build = LeukocyteBuild.get(source.getServer().getOverworld());
        var dimension = player.getWorld().getRegistryKey();
        var pos = player.getBlockPos();

        var names = new ArrayList<String>();
        for (var area : build.getAreas()) {
            if (area.dimension().equals(dimension) && area.contains(pos)) {
                names.add(area.name());
            }
        }

        if (names.isEmpty()) {
            source.sendFeedback(() -> Text.literal("You are not standing in a build area."), false);
            return Command.SINGLE_SUCCESS;
        }

        source.sendFeedback(() -> {
            MutableText text = Text.literal("Build area:");
            for (String name : names) {
                text.append("\n  ").append(Text.literal(name).formatted(Formatting.AQUA));
            }
            return text;
        }, false);

        return Command.SINGLE_SUCCESS;
    }

    private static int regionCheck(CommandContext<ServerCommandSource> context) {
        var source = context.getSource();
        var player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("This command can only be run by a player."));
            return 0;
        }

        var leukocyte = Leukocyte.get(source.getServer());
        var eventSource = EventSource.forEntity(player);

        // getAuthorities() iterates highest level first, so that is already the hierarchy order.
        // Shape filters are used directly instead of Authority#getEventFilter so that being an
        // operator or an active builder (both bypass protection) does not hide the result.
        var lines = new ArrayList<MutableText>();
        for (var authority : leukocyte.getAuthorities()) {
            var matchingShapes = new ArrayList<String>();
            for (var entry : authority.getShapes().entries) {
                if (entry.enabled() && entry.shape().asEventFilter().accepts(eventSource)) {
                    matchingShapes.add(entry.name());
                }
            }

            if (matchingShapes.isEmpty()) {
                continue;
            }

            MutableText line = Text.literal(authority.getKey()).formatted(Formatting.AQUA)
                .append(Text.literal(" - shapes: ").formatted(Formatting.GRAY));
            for (int i = 0; i < matchingShapes.size(); i++) {
                if (i > 0) {
                    line.append(Text.literal(", ").formatted(Formatting.GRAY));
                }
                line.append(Text.literal(matchingShapes.get(i)).formatted(Formatting.WHITE));
            }
            lines.add(line);
        }

        if (lines.isEmpty()) {
            source.sendFeedback(
                () -> Text.literal("No authorities cover your current position."), false);
            return Command.SINGLE_SUCCESS;
        }

        source.sendFeedback(() -> {
            MutableText text = Text.literal("Authorities covering your position:");
            for (int i = 0; i < lines.size(); i++) {
                text.append("\n ").append(Text.literal((i + 1) + ". ").formatted(Formatting.GRAY))
                    .append(lines.get(i));
            }
            return text;
        }, false);

        return Command.SINGLE_SUCCESS;
    }
}
