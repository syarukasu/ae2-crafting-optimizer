package com.syaru.ae2craftingoptimizer.unified.returns;

import appeng.api.networking.IGrid;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * {@code /aco returns} lists the items ended jobs could not store ({@link ReturnStore});
 * {@code /aco returns claim <id> <pos>} stores one entry into the grid at {@code pos}, which is tried
 * first from then on for what that grid cannot take yet.
 */
public final class ReturnCommand {
    private static final int SHOWN_KEYS = 3;

    private ReturnCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("aco").requires(source -> source.hasPermission(2))
                .then(Commands.literal("returns").executes(ReturnCommand::list)
                        .then(Commands.literal("claim").then(Commands.argument("id", IntegerArgumentType.integer(1))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ReturnCommand::claim))))));
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        int count = 0;
        for (ReturnEntry entry : ReturnStores.active().entries()) {
            String line = "#" + entry.id() + " in " + entry.dimension().location() + near(entry) + ": "
                    + describe(entry.items()) + (entry.held() ? " (held for an order that is starting)" : "");
            context.getSource().sendSuccess(() -> Component.literal(line), false);
            count++;
        }
        int total = count;
        context.getSource().sendSuccess(() -> Component.literal(total + " entr" + (total == 1 ? "y" : "ies")
                + " waiting to be returned"), false);
        return total;
    }

    private static String near(ReturnEntry entry) {
        long[] positions = entry.positions();
        return positions.length == 0 ? "" : " near " + BlockPos.of(positions[0]).toShortString();
    }

    private static String describe(BigCountTable items) {
        StringBuilder text = new StringBuilder();
        int[] shown = {0};
        items.forEachNonZero(id -> {
            if (shown[0]++ < SHOWN_KEYS) {
                text.append(shown[0] > 1 ? ", " : "").append(items.getBig(id)).append(" x ")
                        .append(KeyIndex.GLOBAL.keyOf(id));
            }
        });
        int more = items.nonZeroCount() - SHOWN_KEYS;
        return more > 0 ? text + " and " + more + " more kind(s)" : text.toString();
    }

    private static int claim(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
        IGrid grid = GridLookup.at(source.getLevel(), pos);
        if (grid == null) {
            source.sendFailure(Component.literal("no grid at that position"));
            return 0;
        }
        int id = IntegerArgumentType.getInteger(context, "id");
        ReturnEntry entry = ReturnStores.active().claim(id, grid, source.getLevel().dimension(), pos);
        if (entry == null) {
            source.sendFailure(Component.literal("no return entry #" + id));
            return 0;
        }
        int left = entry.items().nonZeroCount();
        String message = left == 0 ? "#" + id + " returned in full"
                : "#" + id + ": the grid took what it could; left: " + describe(entry.items());
        source.sendSuccess(() -> Component.literal(message), true);
        return 1;
    }
}
