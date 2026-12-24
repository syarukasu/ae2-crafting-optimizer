package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.extendedae.EnergyAccess;
import com.syaru.ae2craftingoptimizer.compat.machines.DrawerLookup;
import com.syaru.ae2craftingoptimizer.compat.machines.HandlerSlots;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEItemKey;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerAttributes;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import java.util.List;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;

public final class StorageCompatFixture {
    private StorageCompatFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        classQueries();
        slots();
        checkGates();
        if (present("com/jaquadro/minecraft/storagedrawers/api/storage/IDrawer")) {
            DrawerCase.run();
        }
        System.out.println("Storage compatibility fixture passed (live slot sizes, class misses, optional gates)");
    }

    private static boolean present(String type) {
        return ClassLoader.getSystemResource(type + ".class") != null;
    }

    private static void checkGates() {
        for (String name : List.of("EnergyCardLookupMixin", "DrawerExtractionMixin", "DrawerPeekMixin",
                "HandlerSlotsMixin", "NetworkExtractionMixin", "GridOrderMixin", "PublicGridListMixin",
                "CompositeStorageViewMixin", "CompositeCacheMixin")) {
            check(!AcoCompatMixinPlugin.compatible(name, s -> null), "unavailable " + name);
            check(!AcoCompatMixinPlugin.compatible(name, s -> new java.io.ByteArrayInputStream(new byte[]{0})),
                    "unknown version " + name);
        }
        // A mapped standalone AE2 jar differs from the SRG jar inspected by the runtime plugin.
        if (present("moakiee/support/EnergyCardRuntime")) {
            check(AcoCompatMixinPlugin.compatible("EnergyCardLookupMixin", ClassLoader::getSystemResourceAsStream),
                    "actual overclocked class");
        }
        if (present("com/lowdragmc/mbd2/common/trait/item/ItemHandlerList")) {
            check(AcoCompatMixinPlugin.compatible("HandlerSlotsMixin", ClassLoader::getSystemResourceAsStream),
                    "actual MBD2 class");
        }
    }

    private static void slots() throws Exception {
        int[] count = {0};
        int[] sizes = {0,1,7,14,52};
        IItemHandler[] handlers = new IItemHandler[sizes.length];
        for (int i = 0; i < handlers.length; i++) {
            final int k = i;
            handlers[i] = BigWorld.proxy(IItemHandler.class, (m, a) -> {
                check(m.getName().equals("getSlots"), "no inventory reads");
                count[0]++;
                return sizes[k];
            });
        }
        check(HandlerSlots.sum(handlers) == 74 && count[0] == 5, "one call per handler");
        sizes[0] = 23;
        check(HandlerSlots.sum(handlers) == 97 && count[0] == 10, "new capacity in same tick");
        check(HandlerSlots.sum(new IItemHandler[0]) == 0, "empty");
        if (present("com/lowdragmc/mbd2/common/trait/item/ItemHandlerList")) {
            Class<?> type = Class.forName("com.lowdragmc.mbd2.common.trait.item.ItemHandlerList");
            IItemHandler actual = (IItemHandler) type.getConstructor(IItemHandler[].class).newInstance((Object) handlers);
            var random = new java.util.Random(169331188L);
            for (int r = 0; r < 2000; r++) {
                sizes[r % sizes.length] = random.nextInt(Integer.MAX_VALUE);
                check(HandlerSlots.sum(handlers) == actual.getSlots(), "exact int sum on real handler " + r);
            }
        }
    }

    private static void classQueries() {
        Parent parent = new Parent();
        Child child = new Child();
        check(!EnergyAccess.noUpgrades(parent) && !EnergyAccess.noUpgrades(child), "inherited public method");
        check(!EnergyAccess.noField(parent, "host") && EnergyAccess.noField(child, "host"), "declared field only");
        check(!EnergyAccess.noMethod(child, "getHost") && EnergyAccess.noMethod(child, "getBlockEntity"),
                "overloads require an exact no-arg getter");
        check(parent.calls == 0 && child.calls == 0, "shape discovery invokes no getter");
        for (int i = 0; i < 1000; i++) {
            check(EnergyAccess.noUpgrades(KEYLESS) && EnergyAccess.noMethod(KEYLESS, "getHost")
                    && EnergyAccess.noMethod(KEYLESS, "getBlockEntity") && EnergyAccess.noField(KEYLESS, "host"),
                    "absent calls stay absent");
            parent.host = i;
            check(!EnergyAccess.noMethod(parent, "getHost") && parent.getHost().equals(i), "no cached return");
        }
        check(!EnergyAccess.noField(child, "unknown") && !EnergyAccess.noMethod(child, "unknown"), "leave other lookups");
    }

    private static final Object KEYLESS = new Object();

    public static class Parent {
        private Object host;
        int calls;
        public Object getUpgrades() { calls++; return null; }
        public Object getHost() { calls++; return host; }
        public Object getBlockEntity(int side) { return null; }
    }

    public static final class Child extends Parent {
    }

    /** The optional classes are loaded only in a test JVM with the real Storage Drawers API. */
    private static final class DrawerCase {
        static void run() {
            var iron = AEItemKey.of(Items.IRON_INGOT);
            var tag = new CompoundTag();
            tag.putString("charge", "unchanged");
            var tagged = AEItemKey.of(Items.IRON_INGOT, tag);
            ItemStack sample = tagged.toStack();
            boolean[] suspended = {false};
            int[] count = {91};
            int[] map = {1, 0};
            IDrawerAttributes attributes = BigWorld.proxy(IDrawerAttributes.class,
                    (m, a) -> m.getName().equals("isSuspended") && suspended[0]);
            IDrawer[] drawers = {drawer(sample, attributes, count), drawer(new ItemStack(Items.GOLD_INGOT), attributes, count)};
            IDrawerGroup group = BigWorld.proxy(IDrawerGroup.class, (m, a) -> switch (m.getName()) {
                case "getAccessibleDrawerSlots" -> map;
                case "getDrawer" -> drawers[(int) a[0]];
                case "getDrawerCount" -> drawers.length;
                case "isGroupValid" -> true;
                default -> throw new AssertionError(m.getName());
            });
            check(DrawerLookup.excludes(group, 0, iron), "virtual slot");
            check(DrawerLookup.excludes(group, 1, iron), "wrong item missed without copying");
            check(!DrawerLookup.excludes(group, 2, iron) && !DrawerLookup.excludes(group, 2, tagged),
                    "same item always reaches AE2 for exact NBT");
            check(!DrawerLookup.excludes(group, 3, iron), "unknown slot delegated");
            map[0] = 0;
            check(!DrawerLookup.excludes(group, 1, tagged), "accessibility changed immediately");
            suspended[0] = true;
            check(DrawerLookup.excludes(group, 1, tagged), "suspended");
            suspended[0] = false;
            count[0] = 0;
            check(DrawerLookup.excludes(group, 1, tagged), "locked zero");
            count[0] = Integer.MAX_VALUE;
            check(!DrawerLookup.excludes(group, 1, tagged), "creative count");
            check(tagged.matches(sample) && sample.getCount() == 1, "prototype not modified");
            System.out.println("  Storage Drawers checks passed: virtual slot, mapping, NBT, suspension and count");
        }

        static IDrawer drawer(ItemStack stack, IDrawerAttributes attributes, int[] count) {
            return BigWorld.proxy(IDrawer.class, (m, a) -> switch (m.getName()) {
                case "isEnabled" -> true;
                case "isEmpty" -> false;
                case "getAttributes" -> attributes;
                case "getStoredItemPrototype" -> stack;
                case "getStoredItemCount" -> count[0];
                default -> throw new AssertionError(m.getName());
            });
        }
    }
}
