package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBlockTarget;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * {@code /aco stuck} in chat: per job what holds it up, each with its providers and machines; the steps that only wait for
 * their inputs are counted last, and listed for one job alone. A click on a block's coordinates puts the command that goes
 * there into the chat line.
 */
final class StuckReport {
    private static final int MOST_STEPS = 10;
    private static final int MOST_BLOCKS = 4;

    private StuckReport() {
    }

    /** Every job of a grid; the number of steps that hold one up. */
    static int grid(List<AcoStallDiagnostic<AEKey>> found, Consumer<Component> chat) {
        return report(found, false, chat);
    }

    /** One job, with the steps that wait for their inputs. */
    static int job(List<AcoStallDiagnostic<AEKey>> found, Consumer<Component> chat) {
        return report(found, true, chat);
    }

    private static int report(List<AcoStallDiagnostic<AEKey>> found, boolean inputs, Consumer<Component> chat) {
        if (found.isEmpty()) {
            chat.accept(Component.literal("no ACO job there is held up"));
            return 0;
        }
        int held = 0;
        for (int from = 0; from < found.size();) {
            int to = from + 1;
            while (to < found.size() && found.get(to).jobId().equals(found.get(from).jobId())) {
                to++;
            }
            held += job(found.subList(from, to), inputs, chat);
            from = to;
        }
        return held;
    }

    private static int steps(List<AcoStallDiagnostic<AEKey>> steps, Consumer<Component> chat) {
        for (AcoStallDiagnostic<AEKey> step : steps.subList(0, Math.min(MOST_STEPS, steps.size()))) {
            chat.accept(line(step));
        }
        if (steps.size() > MOST_STEPS) {
            chat.accept(Component.literal("  ... and " + (steps.size() - MOST_STEPS) + " more"));
        }
        return steps.size();
    }

    private static int job(List<AcoStallDiagnostic<AEKey>> entries, boolean inputs, Consumer<Component> chat) {
        AcoStallDiagnostic<AEKey> first = entries.get(0);
        chat.accept(Component.literal("job " + first.jobId() + " cpu " + first.cpuSlotId() + ": ").append(name(first.targetKey()))
                .withStyle(ChatFormatting.GOLD));
        List<AcoStallDiagnostic<AEKey>> held = new ArrayList<>();
        List<AcoStallDiagnostic<AEKey>> waiting = new ArrayList<>();
        for (AcoStallDiagnostic<AEKey> entry : entries) {
            (entry.reason() == AcoStallReason.WAITING_INPUT ? waiting : held).add(entry);
        }
        steps(held, chat);
        if (inputs) {
            steps(waiting, chat);
        } else if (!waiting.isEmpty()) {
            chat.accept(Component.literal("  " + waiting.size() + " step(s) wait for their inputs").withStyle(ChatFormatting.GRAY));
        }
        return held.size();
    }

    private static Component line(AcoStallDiagnostic<AEKey> step) {
        MutableComponent line = Component.literal("  ").append(Component.literal(step.reason().name())
                .withStyle(step.reason() == AcoStallReason.WAITING_INPUT ? ChatFormatting.GRAY : ChatFormatting.RED));
        line.append(" ").append(name(step.waitingKey())).append(" x " + step.remaining());
        List<AcoBlockTarget> blocks = step.locations();
        for (AcoBlockTarget block : blocks.subList(0, Math.min(MOST_BLOCKS, blocks.size()))) {
            line.append("\n    ").append(place(block));
        }
        return blocks.size() > MOST_BLOCKS ? line.append("\n    ... and " + (blocks.size() - MOST_BLOCKS) + " more") : line;
    }

    private static Component place(AcoBlockTarget block) {
        MutableComponent place = Component.literal("provider ").append(at(block.dimensionId(), block.providerX(),
                block.providerY(), block.providerZ()));
        if (!block.hasTarget()) {
            return place.append(block.facing().isEmpty() ? "" : " " + block.facing() + ": nothing to push into");
        }
        return place.append(" " + block.facing() + " to ").append(at(block.dimensionId(), block.targetX(), block.targetY(),
                block.targetZ()));
    }

    private static Component at(String dimension, int x, int y, int z) {
        String position = x + " " + y + " " + z;
        String go = "/execute in " + dimension + " run tp @s " + position;
        return Component.literal("[" + position + "]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, go))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(dimension + "\n" + go))));
    }

    private static Component name(AEKey key) {
        return key == null ? Component.literal("(unknown)") : key.getDisplayName();
    }
}
