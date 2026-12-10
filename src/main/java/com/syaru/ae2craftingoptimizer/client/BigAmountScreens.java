package com.syaru.ae2craftingoptimizer.client;

import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.menu.me.crafting.CraftAmountMenu;
import com.syaru.ae2craftingoptimizer.order.ClientOrders;
import com.syaru.ae2craftingoptimizer.order.OrderAmountMessage;
import com.syaru.ae2craftingoptimizer.order.OrderAmounts;
import com.syaru.ae2craftingoptimizer.order.OrderNetwork;
import java.math.BigInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

/**
 * AE2's craft amount screen with ACO's exact amounts: up to {@link Integer#MAX_VALUE} the order goes
 * through AE2's own packet unchanged; above it, through ACO's channel as the exact BigInteger.
 */
public final class BigAmountScreens {
    private BigAmountScreens() {
    }

    /** Makes the screen's field exact; Enter confirms through the screen as the next button does. */
    public static void init(NumberEntryWidget widget, Runnable confirm) {
        BigAmountWidgets.enable(widget);
        BigAmountWidgets.access(widget).aco$textField().setOnConfirm(confirm);
    }

    /** After AE2's update: puts back an amount the server restored; whether the next button may confirm. */
    public static boolean update(CraftAmountMenu menu, NumberEntryWidget widget, boolean initialized) {
        BigInteger restored = initialized ? ClientOrders.takeRestore(menu.containerId) : null;
        if (restored != null) {
            BigAmountWidgets.setAmount(widget, restored);
        }
        return BigAmountWidgets.amount(widget) != null;
    }

    /** In place of AE2's confirm: sends the exact order, or nothing when the field holds none. */
    public static void confirm(CraftAmountMenu menu, NumberEntryWidget widget) {
        BigInteger amount = BigAmountWidgets.amount(widget);
        if (amount == null) {
            return;
        }
        boolean subtractStored = widget.startsWithEquals();
        boolean autoStart = Screen.hasShiftDown();
        if (!OrderAmounts.beyondVanilla(amount)) {
            menu.confirm(amount.intValue(), subtractStored, autoStart);
        } else if (serverHasAco()) {
            OrderNetwork.toServer(new OrderAmountMessage(menu.containerId, amount, subtractStored, autoStart));
        } else {
            notice();
        }
    }

    private static boolean serverHasAco() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        return listener != null && OrderNetwork.present(listener.getConnection());
    }

    private static void notice() {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(Component.translatable("aco.order.server_missing"), true);
        }
    }
}
