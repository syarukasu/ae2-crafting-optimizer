package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.mixin.AEItemKeyFuzzyMaxCacheMixin;
import com.syaru.ae2craftingoptimizer.runtime.BigWorld;
import com.syaru.ae2craftingoptimizer.runtime.FakeBatchTarget;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.LedgerWorld;
import com.syaru.ae2craftingoptimizer.runtime.bulk.PlainProviders;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.exec.MatrixRowsFixture;
import com.syaru.ae2craftingoptimizer.unified.submit.SubmitProbe;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.IntSupplier;
import jp.main.taikun.insaneae.provider.InsanePatternProviderLogic;
import net.oktawia.crazyae2addons.tracking.TrackingMEStorage;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * The three tick-cost fixes of the 1,200 t Spark profile, each without less work per tick:
 *
 * <ul>
 * <li>{@code AEItemKey.getFuzzySearchMaxValue} runs the item's own {@code getMaxDamage} once per key; every
 * later call answers the same value from the cache (the handlers called in the order Mixin weaves them).</li>
 * <li>The ledger sees through Crazy AE2 Addons' tracking wrapper, several wrappers deep, to a tracked cell. Every
 * update is compared with AE2's own {@code updateCachedStacks} over the same live mounts (values and watcher
 * notifications), and the BigInteger truth and AE2 reconciliation stay at 0 errors. Storage subnets read through
 * a storage bus are covered by {@link SubnetFeedFixture}.</li>
 * <li>{@code StandardSubmit} (and {@code OwnJobs.adopt}, which calls it) runs jobs of InsaneAE's pattern
 * provider and of providers an add-on claims through contract 3 on the v3 engine.</li>
 * </ul>
 *
 * <p>Runs with {@code -Daco.diag=true}.</p>
 */
public final class TickCostFixture {
    private TickCostFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        fuzzyMaxIsComputedOnce();
        inheritedProvider();
        MatrixRowsFixture.verify(new FixtureSupport.Key("matrix_one"), new FixtureSupport.Key("matrix_two"));
        trackingWrappersUnwrapToTheCell();
        standardSubmitTakesInsaneAndSpiProviders();
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "BigInteger truth errors");
        System.out.println("Tick cost fixture passed (reconcile errors 0, BigInteger truth errors 0)");
    }

    // --- 1. AEItemKey fuzzy bound cache -------------------------------------------------------------

    private static void inheritedProvider() {
        ClassNode type = new ClassNode();
        MethodNode method = new MethodNode();
        method.name = "appendHoverText";
        type.methods.add(method);
        check(PlainProviders.inheritsPush(type), "a UI-only extension keeps AE2's push");
        for (String name : new String[]{"pushPattern", "getActiveSides", "isBusy", "getConfigManager",
                "getCraftingLockedReason", "isBlocking", "sendStacksOut"}) {
            method.name = name;
            check(!PlainProviders.inheritsPush(type), "custom " + name + " stays with the provider");
        }
        // InsaneAE's provider: it reads its changed patterns, then answers as AE2.
        type.superName = "appeng/helpers/patternprovider/PatternProviderLogic";
        method.name = "getAvailablePatterns";
        check(!PlainProviders.inheritsPush(type), "a list that returns nothing of AE2's");
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "InsaneProvider", "flushPatternUpdate", "()V", false);
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, type.superName, method.name, "()Ljava/util/List;", false);
        method.visitInsn(Opcodes.ARETURN);
        check(PlainProviders.inheritsPush(type), "AE2's own list, after something else");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitInsn(Opcodes.ARETURN);
        check(!PlainProviders.inheritsPush(type), "another list at times");    }

    private static void fuzzyMaxIsComputedOnce() throws ReflectiveOperationException {
        Method head = AEItemKeyFuzzyMaxCacheMixin.class.getDeclaredMethod("aco$cachedFuzzyMax",
                CallbackInfoReturnable.class);
        Method store = AEItemKeyFuzzyMaxCacheMixin.class.getDeclaredMethod("aco$storeFuzzyMax",
                CallbackInfoReturnable.class);
        head.setAccessible(true);
        store.setAccessible(true);
        for (int bound : new int[] {1561, 0, -1}) {
            AEItemKeyFuzzyMaxCacheMixin key = new AEItemKeyFuzzyMaxCacheMixin() { };
            int[] computed = {0};
            IntSupplier original = () -> {
                computed[0]++;
                return bound;
            };
            for (int call = 0; call < 1000; call++) {
                check(fuzzyMax(key, head, store, original) == bound, "the cached bound is AE2's own: " + bound);
            }
            check(computed[0] == 1, "getMaxDamage ran once for 1000 lookups of one key: " + computed[0]);
        }
        AEItemKeyFuzzyMaxCacheMixin first = new AEItemKeyFuzzyMaxCacheMixin() { };
        AEItemKeyFuzzyMaxCacheMixin second = new AEItemKeyFuzzyMaxCacheMixin() { };
        check(fuzzyMax(first, head, store, () -> 7) == 7 && fuzzyMax(second, head, store, () -> 9) == 9,
                "each key caches its own bound");
        System.out.println("  AEItemKey: fuzzy bound computed once per key (positive, 0 and -1 bounds)");
    }

    /** {@code getFuzzySearchMaxValue} as woven: the HEAD handler may answer; else AE2's body, then RETURN. */
    private static int fuzzyMax(AEItemKeyFuzzyMaxCacheMixin key, Method head, Method store, IntSupplier original)
            throws ReflectiveOperationException {
        CallbackInfoReturnable<Integer> atHead = new CallbackInfoReturnable<>("getFuzzySearchMaxValue", true);
        head.invoke(key, atHead);
        if (atHead.isCancelled()) {
            return atHead.getReturnValue();
        }
        CallbackInfoReturnable<Integer> atReturn =
                new CallbackInfoReturnable<>("getFuzzySearchMaxValue", false, original.getAsInt());
        store.invoke(key, atReturn);
        return atReturn.getReturnValueI();
    }

    // --- 2. Tracking wrappers ---------------------------------------------------

    private static void trackingWrappersUnwrapToTheCell() throws ReflectiveOperationException {
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        MEStorage wrapped = new TrackingMEStorage(new TrackingMEStorage(new TrackingMEStorage(cell)));
        check(CellBinding.unwrap(wrapped) == cell && CellBinding.trackedCell(wrapped) == cell,
                "three tracking wrappers deep, the ledger reaches the cell");
        TrackingMEStorage empty = new TrackingMEStorage(null);
        check(CellBinding.unwrap(empty) == empty && CellBinding.trackedCell(empty) == null,
                "a wrapper without a delegate stays the mount");
        Field busName = CellBinding.class.getDeclaredField("STORAGE_BUS_HANDLER");
        busName.setAccessible(true);
        check(Class.forName((String) busName.get(null)).getSuperclass() == MEInventoryHandler.class,
                "the storage bus handler named is AE2's MEInventoryHandler subclass");
        MEStorage opaque = new DelegatingMEInventory(cell);
        check(CellBinding.trackedCell(new TrackingMEStorage(opaque)) == null,
                "a wrapper the ledger cannot see through (no view) stops the unwrap");
        LedgerWorld world = new LedgerWorld();
        AEKey key = new FixtureSupport.Key("wrapped");
        cell.insert(key, 40, Actionable.MODULATE, null);
        world.network.mount(0, wrapped);
        world.step();
        long polled = Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS);
        long skips = Diag.get(Diag.Counter.LEDGER_CELL_SKIPS);
        long dirty = Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS);
        world.step();
        cell.insert(key, 2, Actionable.MODULATE, null);
        world.step();
        cell.extract(key, 30, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(key) == 12, "published through the wrappers: " + world.host.stacks.get(key));
        check(Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) == polled, "the wrapped cell is never polled");
        check(Diag.get(Diag.Counter.LEDGER_CELL_SKIPS) - skips == 1, "the unchanged update costs O(1)");
        check(Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS) - dirty == 2, "the changed updates read the journal");
        System.out.println("  tracking wrappers: 3 deep to the cell, journal reads, AE2-equal values");
    }

    // --- 3. StandardSubmit providers ------------------------------------------------------------------

    private static void standardSubmitTakesInsaneAndSpiProviders() {
        AEKey out = new BigWorld.Key("std_out", BigWorld.ITEMS, null, 0, 0);
        AEKey in = new BigWorld.Key("std_in", BigWorld.ITEMS, null, 0, 0);
        BigWorld.Input input = new BigWorld.Input(new GenericStack[] {new GenericStack(in, 1)}, 1, null, false);
        BigWorld.Pattern pattern = new BigWorld.Pattern("std", new GenericStack[] {new GenericStack(out, 1)},
                new BigWorld.Input[] {input});
        check(SubmitProbe.standard(new InsanePatternProviderLogic(), pattern), "InsaneAE's provider runs on v3");
        ICraftingProvider foreign = BigWorld.proxy(ICraftingProvider.class, (method, arguments) -> null);
        check(!SubmitProbe.standard(foreign, pattern), "an unknown provider without an adapter stays on the logic");
        AcoV5.registerBatchTarget(new FakeBatchTarget("std_spi", 1, 64));
        check(SubmitProbe.standard(foreign, pattern), "a provider claimed through contract 3 runs on v3");
        check(!SubmitProbe.standard(foreign, null), "an adapter that does not support the pattern claims nothing");
        System.out.println("  standard submit: InsaneAE and contract 3 providers accepted, others left to the logic");
    }
}
