package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageMounts;
import appeng.api.storage.MEStorage;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import java.lang.reflect.Proxy;
import java.util.Optional;
import net.minecraft.world.item.Items;

/**
 * What an order that is starting is planned again on, over AE2's own storage service, which reads its stock once a tick:
 * the items held for the order count once, though something looked at the network earlier in the tick (issue 341).
 */
public final class HeldReadCases {
    private static final long STOCK = 1_000L;
    private final AEKey iron = AEItemKey.of(Items.IRON_INGOT);
    private final StorageService service = new StorageService();
    private final IActionSource source = proxy(IActionSource.class, (name, args) -> Optional.empty());
    private long cells = STOCK;

    private HeldReadCases() {
        MEStorage cell = proxy(MEStorage.class, (name, args) -> switch (name) {
            case "insert" -> insert((Long) args[1], (Actionable) args[2]);
            case "extract" -> extract((Long) args[1], (Actionable) args[2]);
            case "getAvailableStacks" -> list((KeyCounter) args[0]);
            case "isPreferredStorageFor" -> false;
            default -> null;
        });
        service.addGlobalStorageProvider((IStorageMounts mounts) -> mounts.mount(cell, 0));
        service.onServerEndTick();
    }

    public static void run() {
        new HeldReadCases().countsOnce(STOCK);
        new HeldReadCases().countsOnce(300L);
    }

    private void countsOnce(long taken) {
        check(service.getCachedInventory().get(iron) == STOCK, "a terminal looks at the network first");
        IGrid grid = proxy(IGrid.class, (name, args) -> "getStorageService".equals(name) ? service : null);
        HeldStock held = new HeldStock(grid, null, source);
        check(held.take(iron, taken) && cells == STOCK - taken, "held");
        NormalStock stock = new NormalStock(false, source, null, held);
        long read = stock.read(grid, false).get(iron);
        check(read + held.amount(iron) == STOCK, "held " + held.amount(iron) + " and read " + read + " of " + STOCK);
        held.giveBack();
        check(cells == STOCK, "all back");
    }

    private long insert(long amount, Actionable mode) {
        cells += mode == Actionable.MODULATE ? amount : 0L;
        return amount;
    }

    private long extract(long amount, Actionable mode) {
        long taken = Math.min(cells, amount);
        cells -= mode == Actionable.MODULATE ? taken : 0L;
        return taken;
    }

    private Object list(KeyCounter out) {
        out.add(iron, cells);
        return null;
    }

    private interface Answer {
        Object answer(String name, Object[] args);
    }

    private static <T> T proxy(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, args) ->
                switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    case "toString" -> type.getSimpleName();
                    default -> answer.answer(method.getName(), args);
                }));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
