package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.util.IConfigManager;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.AdvPatternProviderPorts;
import com.syaru.ae2craftingoptimizer.compat.AdvPortProbe;
import com.syaru.ae2craftingoptimizer.compat.AdvProviderAccess;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipFile;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

/**
 * AdvancedAE's pattern provider as a bulk port ({@link AdvPatternProviderPorts}), against its own
 * {@code pushPattern} called once per copy (transcribed from AdvancedAE 1.3.5's bytecode: send list and
 * gates, round robin {@code %=} targets then {@code ++}, every key taken in part, remainder appended, lock
 * reset, send side set, direction map cleared, send list sent out):
 * <ul>
 *   <li>one target, random inputs and room: the copies taken, the target, the send list (order and side), the
 *       direction map and the round robin equal its own push per copy, partial last copies included;</li>
 *   <li>its round robin after a batch is 1, as {@code %= 1} then {@code ++} leaves it after every copy (not
 *       {@code + copies}), and 0 where its push per copy would end on a call its target refuses (its
 *       {@code %= 1} runs before the target is asked);</li>
 *   <li>two or more targets, a crafting machine, a send list, an inactive node, blocking, a lock, a pattern not
 *       listed, a pattern that is not AE2's processing pattern, a subclass with its own push: its own push;</li>
 *   <li>the fingerprints match the production AdvancedAE jar and fail closed otherwise; the toggles work.</li>
 * </ul>
 */
public final class AdvPatternProviderBulkFixture {
    private static final int CASES = 3_000;
    private static final Direction[] SIDES = Direction.values();
    private static final String PUSH = "AdvPatternProviderPushMixin";
    private static final String ACCESSOR = "AdvPatternProviderAccessor";

    private AdvPatternProviderBulkFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException, IOException {
        FixtureSupport.markBootstrapped();
        Random random = new Random(Long.getLong("aco.bigSeed", 20_261_216L));
        AEKey[] items = keys("adv_item", BigWorld.ITEMS, 6);
        AEKey[] fluids = keys("adv_fluid", BigWorld.FLUIDS, 3);
        IPatternDetails pattern = processingPattern();
        long copies = equalsItsOwnPush(random, items, fluids, pattern);
        roundRobin();
        fallbacks(items, pattern);
        fingerprints();
        options();
        System.out.println("AdvancedAE bulk port fixture passed (" + CASES + " one-target cases, " + copies
                + " copies equal to its own push per copy incl. round robin, direction map and send list; 2+ targets"
                + " and every other gate fall back; fingerprints on the production jar; toggles)");
    }

    private static long equalsItsOwnPush(Random random, AEKey[] items, AEKey[] fluids, IPatternDetails pattern) {
        long total = 0;
        for (int c = 0; c < CASES; c++) {
            CopyInputs copy = inputs(random, items, fluids);
            Adv bulk = new Adv(pattern).add(target(random, copy));
            bulk.roundRobin = random.nextInt(1_000);
            bulk.directionMap = random.nextBoolean() ? new HashMap<>() : null;
            Adv own = bulk.copy();
            long want = 1 + random.nextInt(20_000);
            check(bulk.aco$bulkReady(pattern, 1L), "case " + c + ": one target takes a bulk push");
            long pushed = new ProviderBulk(copy).push(bulk, want, 1L);
            long reference = own.pushCopies(pattern, counters(copy), want);
            String where = "case " + c + " (" + want + " wanted)";
            check(pushed == reference, where + ": " + pushed + " copies pushed, its own push takes " + reference);
            check(bulk.targets.get(0).held.equals(own.targets.get(0).held), where + ": the target holds what it would");
            check(bulk.sendList.equals(own.sendList), where + ": the send list " + bulk.sendList + " vs " + own.sendList);
            check(bulk.sendDirection == own.sendDirection, where + ": the send side");
            check(bulk.directionMap == own.directionMap, where + ": the direction map");
            check(bulk.roundRobin == own.roundRobin, where + ": round robin " + bulk.roundRobin + " vs " + own.roundRobin);
            total += pushed;
        }
        return total;
    }

    private static void roundRobin() {
        check(AdvPortProbe.afterCopies(7, 0L) == 7, "no copy: the round robin stays");
        for (int start : new int[] {0, 1, 5, 999, Integer.MAX_VALUE}) {
            for (long copies : new long[] {1L, 2L, 1_000L, (long) Integer.MAX_VALUE + 2L}) {
                int own = start;
                for (long i = 0; i < Math.min(copies, 3L); i++) {
                    own = own % 1 + 1;
                }
                check(AdvPortProbe.afterCopies(start, copies) == own && own == 1,
                        "after " + copies + " copies from " + start + ": 1, as % 1 then ++ per copy");
            }
        }
    }

    private static void fallbacks(AEKey[] items, IPatternDetails pattern) {
        check(!new Adv(pattern).add(room(items[0])).add(room(items[0])).aco$bulkReady(pattern, 1L),
                "two targets: its own push (its round robin differs from AE2's)");
        check(!new Adv(pattern).aco$bulkReady(pattern, 1L), "no target: its own push");
        Adv machine = new Adv(pattern).add(room(items[0]));
        machine.machine = EnumSet.of(Direction.DOWN);
        check(!machine.aco$bulkReady(pattern, 1L), "a crafting machine beside: its own push");
        check(!ready(pattern, items[0], adv -> adv.sendList.add(new GenericStack(items[1], 1))), "a send list: its own push");
        check(!ready(pattern, items[0], adv -> adv.active = false), "an inactive node: its own push");
        check(!ready(pattern, items[0], adv -> adv.blocking = true), "blocking: its own push");
        check(!ready(pattern, items[0], adv -> adv.lockReason = LockCraftingMode.LOCK_UNTIL_RESULT), "a lock: its own push");
        check(!ready(pattern, items[0], adv -> adv.lockMode = LockCraftingMode.LOCK_UNTIL_PULSE), "a lock mode: its own push");
        Adv other = new Adv(pattern).add(room(items[0]));
        check(!other.aco$bulkReady(new BigWorld.Pattern("adv_other", new GenericStack[] {new GenericStack(items[2], 1)},
                new BigWorld.Input[0]), 1L), "not AE2's processing pattern (AdvancedAE's directional ones): its own push");
        check(other.resolutions == 0, "a pattern it keeps for its own push resolves no target");
        check(ready(pattern, items[0], adv -> { }), "the plain case takes the bulk push");
        check(!AdvPortProbe.keepsPush(Adv.class) && !AdvPortProbe.keepsPush(Object.class),
                "a class that is not AdvancedAE's provider keeps its own push");
    }

    /** Whether the provider takes a bulk push after {@code change}; one that does not resolves no target. */
    private static boolean ready(IPatternDetails pattern, AEKey key, java.util.function.Consumer<Adv> change) {
        Adv adv = new Adv(pattern).add(room(key));
        change.accept(adv);
        boolean ready = adv.aco$bulkReady(pattern, 1L);
        check(ready || adv.resolutions == 0, "a provider that keeps its own push resolves no target");
        return ready;
    }

    private static void fingerprints() throws IOException {
        String jar = System.getProperty("aco.advancedAeJar");
        check(jar != null && Files.isRegularFile(Path.of(jar)), "production AdvancedAE jar given: " + jar);
        try (ZipFile zip = new ZipFile(jar)) {
            Function<String, InputStream> production = name -> open(zip, name);
            check(AcoCompatMixinPlugin.compatible(PUSH, production), "push fingerprints match AdvancedAE 1.3.5");
            check(AcoCompatMixinPlugin.compatible(ACCESSOR, production), "accessor fingerprints match AdvancedAE 1.3.5");
            Function<String, InputStream> changed = name -> name.endsWith("AdvPatternProviderLogic.class")
                    ? flipped(open(zip, name)) : open(zip, name);
            check(!AcoCompatMixinPlugin.compatible(PUSH, changed), "a changed provider class turns it off");
        }
        check(!AcoCompatMixinPlugin.compatible(PUSH, name -> null), "AdvancedAE absent: off");
        check(!AcoCompatMixinPlugin.compatible(PUSH, ClassLoader::getSystemResourceAsStream),
                "other bytes (official names of the development jar) fail closed");
    }

    private static void options() throws IOException {
        Path config = Files.createTempFile("aco-adv", ".properties");
        try {
            check(AcoCompatMixinPlugin.configured(config, PUSH) && AcoCompatMixinPlugin.configured(config, "advanced_ae"),
                    "on by default");
            Files.writeString(config, PUSH + "=false\n");
            check(!AcoCompatMixinPlugin.configured(config, PUSH), "one line turns it off");
            Files.writeString(config, "advanced_ae=false\n");
            check(!AcoCompatMixinPlugin.configured(config, "advanced_ae"), "the mod switch turns it off");
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static InputStream open(ZipFile zip, String name) {
        try {
            var entry = zip.getEntry(name);
            return entry == null ? null : zip.getInputStream(entry);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static InputStream flipped(InputStream original) {
        try (original) {
            byte[] bytes = original.readAllBytes();
            int at = bytes.length - 40;
            bytes[at] = (byte) (bytes[at] == 0x00 ? 0x01 : 0x00);
            return new ByteArrayInputStream(bytes);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** AE2's processing pattern as a class identity (its fields unread: the inputs come with each push). */
    private static IPatternDetails processingPattern() throws ReflectiveOperationException {
        Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return (IPatternDetails) unsafe.getClass().getMethod("allocateInstance", Class.class)
                .invoke(unsafe, AEProcessingPattern.class);
    }

    private static AEKey[] keys(String name, appeng.api.stacks.AEKeyType type, int count) {
        AEKey[] keys = new AEKey[count];
        for (int i = 0; i < count; i++) {
            keys[i] = new BigWorld.Key(name + i, type, null, 0, 0);
            KeyIndex.GLOBAL.idOf(keys[i]);
        }
        return keys;
    }

    private static CopyInputs inputs(Random random, AEKey[] items, AEKey[] fluids) {
        CopyInputs copy = new CopyInputs();
        int count = 1 + random.nextInt(4);
        for (int i = 0; i < count; i++) {
            boolean fluid = random.nextInt(4) == 0;
            AEKey key = fluid ? fluids[random.nextInt(fluids.length)] : items[random.nextInt(items.length)];
            copy.add(key, fluid ? 250L * (1 + random.nextInt(8)) : 1 + random.nextInt(random.nextBoolean() ? 4 : 400));
        }
        return copy;
    }

    private static KeyCounter[] counters(CopyInputs copy) {
        KeyCounter[] slots = new KeyCounter[copy.size()];
        for (int i = 0; i < copy.size(); i++) {
            slots[i] = new KeyCounter();
            slots[i].add(copy.key(i), copy.amount(i));
        }
        return slots;
    }

    private static BulkWorld.Target target(Random random, CopyInputs copy) {
        BulkWorld.Target target = new BulkWorld.Target(random.nextBoolean());
        for (int i = 0; i < copy.size(); i++) {
            Object slot = target.slot(copy.key(i));
            long amount = copy.amount(i);
            long room = switch (random.nextInt(6)) {
                case 0 -> 0L;
                case 1 -> BulkWorld.INFINITE;
                case 2 -> amount * random.nextInt(2_000);
                case 3 -> random.nextInt(50);
                default -> random.nextInt(1_000_000);
            };
            target.room(slot, Math.max(room, target.room.getLong(slot)));
        }
        return target;
    }

    private static BulkWorld.Target room(AEKey key) {
        return new BulkWorld.Target(false).room(key, BulkWorld.INFINITE);
    }

    /**
     * AdvancedAE's pattern provider: the members its bulk port reads ({@link AdvProviderAccess}), its bulk port
     * as its mixin wires it, and its own {@code pushPattern} for one AE2 processing pattern.
     */
    static final class Adv implements AdvProviderAccess, BulkPort, ICraftingProvider {
        final List<BulkWorld.Target> targets = new ArrayList<>();
        final List<GenericStack> sendList = new ArrayList<>();
        final BulkTargets cache = new BulkTargets();
        final IPatternDetails pattern;
        Direction sendDirection;
        HashMap<AEKey, Direction> directionMap;
        int roundRobin;
        boolean active = true;
        boolean blocking;
        LockCraftingMode lockReason = LockCraftingMode.NONE;
        LockCraftingMode lockMode = LockCraftingMode.NONE;
        Set<Direction> machine = EnumSet.noneOf(Direction.class);
        int resolutions;

        Adv(IPatternDetails pattern) {
            this.pattern = pattern;
        }

        Adv add(BulkWorld.Target target) {
            targets.add(target);
            return this;
        }

        Adv copy() {
            Adv copy = new Adv(pattern);
            for (BulkWorld.Target target : targets) {
                copy.targets.add(target.copy());
            }
            copy.sendList.addAll(sendList);
            copy.sendDirection = sendDirection;
            copy.directionMap = directionMap;
            copy.roundRobin = roundRobin;
            return copy;
        }

        /** Its own push, called until it refuses or {@code copies} went; returns the copies taken. */
        long pushCopies(IPatternDetails details, KeyCounter[] inputs, long copies) {
            long taken = 0;
            while (taken < copies && pushPattern(details, inputs)) {
                taken++;
            }
            return taken;
        }

        /** {@code AdvPatternProviderLogic.pushPattern} for AE2's processing pattern, as AdvancedAE 1.3.5 compiles it. */
        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            if (!sendList.isEmpty() || !active || details != pattern || lockReason != LockCraftingMode.NONE) {
                return false;
            }
            List<Integer> pushTargets = new ArrayList<>();
            for (int i = 0; i < targets.size(); i++) {
                pushTargets.add(i);
            }
            rearrange(pushTargets);
            for (int index : pushTargets) {
                BulkWorld.Target target = targets.get(index);
                if (!(blocking && target.containsPatternInput(keys(inputs))) && acceptsAll(target, inputs)) {
                    pushInto(target, inputs);
                    sendDirection = SIDES[index];
                    directionMap = null;
                    aco$advSendStacksOut();
                    roundRobin++;
                    return true;
                }
            }
            return false;
        }

        /** Its {@code rearrangeRoundRobin}: {@code %=} the targets, then the list rotated by it. */
        private void rearrange(List<Integer> list) {
            if (list.isEmpty()) {
                return;
            }
            roundRobin %= list.size();
            for (int i = 0; i < roundRobin; i++) {
                list.add(list.get(i));
            }
            list.subList(0, roundRobin).clear();
        }

        private static Set<AEKey> keys(KeyCounter[] inputs) {
            Set<AEKey> keys = new java.util.HashSet<>();
            for (KeyCounter slot : inputs) {
                keys.addAll(slot.keySet());
            }
            return keys;
        }

        private static boolean acceptsAll(BulkWorld.Target target, KeyCounter[] inputs) {
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    if (target.insert(row.getKey(), row.getLongValue(), Actionable.SIMULATE) == 0) {
                        return false;
                    }
                }
            }
            return true;
        }

        private void pushInto(BulkWorld.Target target, KeyCounter[] inputs) {
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    long inserted = target.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
                    if (inserted < row.getLongValue()) {
                        aco$advAppendToSendList(row.getKey(), row.getLongValue() - inserted);
                    }
                }
            }
        }

        // --- its bulk port, as AdvPatternProviderPushMixin wires it ---

        @Override
        public boolean aco$bulkReady(IPatternDetails details, long tick) {
            return AdvPortProbe.admits(this, details) && AdvPatternProviderPorts.single(aco$bulkTargets(tick));
        }

        @Override
        public BulkTargets aco$bulkTargets(long tick) {
            return AdvPatternProviderPorts.targets(this, cache, tick);
        }

        @Override
        public int aco$bulkRotation() {
            return AdvPatternProviderPorts.rotation(this);
        }

        @Override
        public boolean aco$bulkBusy() {
            return AdvPatternProviderPorts.busy(this);
        }

        @Override
        public void aco$bulkQueue(AEKey what, long amount, Direction side) {
            AdvPatternProviderPorts.queue(this, what, amount, side);
        }

        @Override
        public void aco$bulkPushed(Direction side, int advance) {
            AdvPatternProviderPorts.pushed(this, side, advance);
        }

        @Override
        public void aco$bulkPushed(Direction side, int advance, long copies) {
            AdvPatternProviderPorts.pushed(this, side, copies);
        }

        @Override
        public void aco$bulkRefused() {
            AdvPatternProviderPorts.refused(this);
        }

        // --- its members ---

        @Override
        public Set<Direction> aco$advActiveSides() {
            resolutions++;
            EnumSet<Direction> sides = EnumSet.noneOf(Direction.class);
            for (int i = 0; i < targets.size(); i++) {
                sides.add(SIDES[i]);
            }
            sides.addAll(machine);
            return sides;
        }

        @Override
        public PatternProviderTarget aco$advFindAdapter(Direction side) {
            return side.ordinal() < targets.size() ? targets.get(side.ordinal()) : null;
        }

        @Override
        public boolean aco$advMachineAt(Direction side) {
            return machine.contains(side);
        }

        @Override
        public void aco$advAppendToSendList(AEKey what, long amount) {
            if (amount > 0) {
                sendList.add(new GenericStack(what, amount));
            }
        }

        /** Its {@code sendStacksOut}: each stack to the send side's target, the rest kept; empty clears the side and map. */
        @Override
        public boolean aco$advSendStacksOut() {
            if (sendDirection == null) {
                check(sendList.isEmpty(), "a send list without a side: AdvancedAE throws here");
                return false;
            }
            PatternProviderTarget target = aco$advFindAdapter(sendDirection);
            boolean any = false;
            for (ListIterator<GenericStack> it = sendList.listIterator(); target != null && it.hasNext();) {
                GenericStack stack = it.next();
                long inserted = target.insert(stack.what(), stack.amount(), Actionable.MODULATE);
                if (inserted >= stack.amount()) {
                    it.remove();
                    any = true;
                } else if (inserted > 0) {
                    it.set(new GenericStack(stack.what(), stack.amount() - inserted));
                    any = true;
                }
            }
            if (sendList.isEmpty()) {
                sendDirection = null;
                directionMap = null;
            }
            return any;
        }

        @Override
        public void aco$advSetSendDirection(Direction side) {
            sendDirection = side;
        }

        @Override
        public void aco$advSetDirectionMap(HashMap<AEKey, Direction> map) {
            directionMap = map;
        }

        @Override
        public int aco$advRoundRobin() {
            return roundRobin;
        }

        @Override
        public void aco$advSetRoundRobin(int index) {
            roundRobin = index;
        }

        @Override
        public IManagedGridNode aco$advMainNode() {
            return (IManagedGridNode) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {IManagedGridNode.class}, (p, m, a) -> {
                        if ("isActive".equals(m.getName())) {
                            return active;
                        }
                        throw new AssertionError(m.getName());
                    });
        }

        @Override
        public AdvPatternProviderLogicHost aco$advHost() {
            return null;
        }

        @Override
        public boolean aco$advBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public boolean aco$advBlocking() {
            return blocking;
        }

        @Override
        public LockCraftingMode aco$advLockReason() {
            return lockReason;
        }

        @Override
        public IConfigManager aco$advConfig() {
            return (IConfigManager) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {IConfigManager.class}, (p, m, a) -> {
                        if ("getSetting".equals(m.getName()) && a[0] == Settings.LOCK_CRAFTING_MODE) {
                            return lockMode;
                        }
                        throw new AssertionError(m.getName());
                    });
        }

        @Override
        public List<IPatternDetails> aco$advPatterns() {
            return new ArrayList<>() {
                private static final long serialVersionUID = 1L;

                @Override
                public boolean contains(Object o) {
                    return o == pattern;
                }
            };
        }

        @Override
        public void aco$advResetCraftingLock() {
            lockReason = LockCraftingMode.NONE;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean isBusy() {
            return !sendList.isEmpty();
        }
    }
}
