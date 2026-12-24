package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import java.lang.reflect.Proxy;
import java.util.Optional;
import net.minecraft.world.item.Items;

/**
 * A normal order reads the network as AE2's {@code NetworkCraftingSimulationState} does for its requester: nothing
 * without an action source, the cached inventory as it is, or a simulated extraction per key.
 */
public final class NormalStockCases {
    private NormalStockCases() {
    }

    public static void run() {
        AEKey stone = AEItemKey.of(Items.STONE);
        AEKey dirt = AEItemKey.of(Items.DIRT);
        AEKey cobble = AEItemKey.of(Items.COBBLESTONE);
        KeyCounter cached = new KeyCounter();
        cached.add(stone, 100);
        cached.add(dirt, 7);
        cached.add(cobble, 40);
        int[] simulations = new int[1];
        MEStorage inventory = proxy(MEStorage.class, (name, args) -> {
            check("extract".equals(name) && args[2] == Actionable.SIMULATE, "only simulated extracts: " + name);
            simulations[0]++;
            AEKey key = (AEKey) args[0];
            long asked = (Long) args[1];
            return key == dirt ? 0L : key == stone ? asked / 2 : asked;
        });
        IStorageService storage = proxy(IStorageService.class, (name, args) -> switch (name) {
            case "getCachedInventory" -> cached;
            case "getInventory" -> inventory;
            default -> throw new AssertionError("unexpected storage call " + name);
        });
        IGrid grid = proxy(IGrid.class, (name, args) -> {
            check("getStorageService".equals(name), "unexpected grid call " + name);
            return storage;
        });
        IGrid untouched = proxy(IGrid.class, (name, args) -> {
            throw new AssertionError("no action source: the network is not read");
        });
        IActionSource source = proxy(IActionSource.class, (name, args) -> Optional.empty());
        check(new NormalStock(false, null).read(untouched).isEmpty(), "no action source: nothing in stock");
        check(new NormalStock(false, source).read(grid, false) == cached, "the cached inventory as it is");
        KeyCounter simulated = new NormalStock(true, source).read(grid, true);
        check(simulated.get(stone) == 50L && simulated.get(cobble) == 40L && simulated.get(dirt) == 0L
                && simulated.size() == 2 && simulations[0] == 3, "what each key would give, keys giving none left out");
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
