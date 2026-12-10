package com.syaru.ae2craftingoptimizer.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.client.gui.StackWithBounds;
import appeng.core.localization.GuiText;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.syaru.ae2craftingoptimizer.order.AmountText;
import com.syaru.ae2craftingoptimizer.order.ClientOrders;
import com.syaru.ae2craftingoptimizer.order.PlanEntry;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * AE2's craft confirm screen for a plan beyond AE2's long: the requested amount and bytes in the title,
 * and each row's from-storage, missing and to-craft amounts from the exact summary; Ctrl+C on a row
 * copies its exact digits.
 */
public final class BigConfirmScreens {
    private static final int MISSING_OVERLAY = 0x1AFF0000;

    private BigConfirmScreens() {
    }

    /** The title with the exact requested amount and bytes, or null for one of AE2's own plans. */
    public static Component title(CraftConfirmMenu menu) {
        PlanSummary plan = ClientOrders.plan(menu.containerId);
        if (plan == null || menu.getPlan() == null) {
            return null;
        }
        String requested = AmountText.readable(AmountText.units(plan.requested(), plan.what().getAmountPerUnit()));
        String bytes = AmountText.readable(new BigDecimal(plan.bytes()));
        return GuiText.CraftingPlan.text(Component.translatable("aco.order.plan", requested, bytes));
    }

    /** A cell's lines from the exact row, or null to keep AE2's. */
    public static List<Component> description(CraftingPlanSummaryEntry entry) {
        PlanEntry row = row(entry.getWhat());
        return row == null ? null : lines(row, AmountFormat.SLOT);
    }

    /** A cell's tooltip from the exact row, or null to keep AE2's. */
    public static List<Component> tooltip(CraftingPlanSummaryEntry entry) {
        PlanEntry row = row(entry.getWhat());
        if (row == null) {
            return null;
        }
        List<Component> lines = new ArrayList<>(AEKeyRendering.getTooltip(row.what()));
        lines.addAll(lines(row, AmountFormat.FULL));
        lines.add(Component.translatable("aco.order.copy").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    /** A cell's overlay from the exact row (red while anything is missing), or null to keep AE2's. */
    public static Integer overlay(CraftingPlanSummaryEntry entry) {
        PlanEntry row = row(entry.getWhat());
        return row == null ? null : row.missing().signum() > 0 ? MISSING_OVERLAY : 0;
    }

    /** Ctrl+C over a row of an exact plan: copies its exact amounts; whether it did. */
    public static boolean copy(int keyCode, StackWithBounds hovered) {
        PlanEntry row = hovered == null || !Screen.isCopy(keyCode) ? null : row(hovered.stack().what());
        if (row == null) {
            return false;
        }
        String text = row.what().getDisplayName().getString() + ": stored " + AmountText.exact(row.stored())
                + ", missing " + AmountText.exact(row.missing()) + ", craft " + AmountText.exact(row.craft());
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        return true;
    }

    private static PlanEntry row(AEKey key) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? null : ClientOrders.row(minecraft.player.containerMenu.containerId, key);
    }

    private static List<Component> lines(PlanEntry row, AmountFormat format) {
        GuiText[] labels = {GuiText.FromStorage, GuiText.Missing, GuiText.ToCraft};
        BigInteger[] amounts = {row.stored(), row.missing(), row.craft()};
        List<Component> lines = new ArrayList<>(labels.length);
        for (int i = 0; i < labels.length; i++) {
            if (amounts[i].signum() > 0) {
                lines.add(labels[i].text(text(row.what(), amounts[i], format)));
            }
        }
        return lines;
    }

    /** AE2's own text while the amount fits a long; past it, the display units in short or readable form. */
    private static Object text(AEKey key, BigInteger amount, AmountFormat format) {
        if (amount.bitLength() < Long.SIZE) {
            return key.formatAmount(amount.longValue(), format);
        }
        BigDecimal units = AmountText.units(amount, key.getAmountPerUnit());
        if (format != AmountFormat.FULL) {
            return AmountText.compact(units);
        }
        return AmountText.wholeDigits(units) <= AmountText.WHOLE_DIGITS ? AmountText.readable(units)
                : Component.translatable("aco.order.digits", AmountText.readable(units), AmountText.wholeDigits(units));
    }
}
