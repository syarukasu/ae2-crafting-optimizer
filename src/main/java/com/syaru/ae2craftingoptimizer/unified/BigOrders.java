package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuHostLocator;
import appeng.menu.me.crafting.CraftAmountMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.syaru.ae2craftingoptimizer.api.BigConfirmMenu;
import com.syaru.ae2craftingoptimizer.order.OrderAmountMessage;
import java.math.BigInteger;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server side of an order beyond AE2's int from the craft amount screen, as AE2's
 * {@code CraftAmountMenu.confirm} does for an int: {@code =} subtracts what storage holds, then the confirm
 * menu opens and plans the whole amount with ACO's planner ({@link BigConfirmFlow}).
 */
public final class BigOrders {
    private BigOrders() {
    }

    public static void confirm(ServerPlayer player, OrderAmountMessage message) {
        CraftAmountMenu menu = amountMenu(player, message.containerId());
        GenericStack target = menu == null ? null : menu.getWhatToCraft();
        IGrid grid = target == null ? null : BigConfirmFlow.grid(menu);
        if (grid == null) {
            return;
        }
        BigInteger amount = message.subtractStored()
                ? lacking(grid, target.what(), message.amount()) : message.amount();
        if (amount.signum() <= 0) {
            menu.getHost().returnToMainMenu(player, menu);
            return;
        }
        open(player, menu, new BigConfirm(target.what(), amount), message.autoStart());
    }

    private static CraftAmountMenu amountMenu(ServerPlayer player, int containerId) {
        return player.containerMenu instanceof CraftAmountMenu menu && menu.containerId == containerId ? menu : null;
    }

    /** {@code wanted} less what the grid's storage holds of {@code what}; zero or less when it holds enough. */
    private static BigInteger lacking(IGrid grid, AEKey what, BigInteger wanted) {
        long stored = grid.getStorageService().getCachedInventory().get(what);
        return wanted.subtract(BigInteger.valueOf(Math.max(0, stored)));
    }

    private static void open(ServerPlayer player, CraftAmountMenu menu, BigConfirm order, boolean autoStart) {
        MenuHostLocator locator = menu.getLocator();
        if (locator == null || !MenuOpener.open(CraftConfirmMenu.TYPE, player, locator)) {
            return;
        }
        if (player.containerMenu instanceof CraftConfirmMenu confirm && confirm instanceof BigConfirmMenu big) {
            confirm.setAutoStart(autoStart);
            big.aco$begin(order);
        }
    }
}
