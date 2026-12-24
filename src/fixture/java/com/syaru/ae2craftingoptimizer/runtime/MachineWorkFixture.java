package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.machines.CutterInputs;
import com.syaru.ae2craftingoptimizer.compat.machines.CompatSelectionFixture;
import com.syaru.ae2craftingoptimizer.runtime.target.InventoryProbe;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.util.inv.AppEngInternalInventory;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Compare the ordinary inscriber's output simulation and inventory iteration against stock AE2. */
public final class MachineWorkFixture {
    private MachineWorkFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        if (ClassLoader.getSystemResource("mekanism/common/tile/component/config/ConfigInfo.class") != null) {
            CompatSelectionFixture.outputs();
        }
        slots();
        simulations();
        optional();
        owners();
        System.out.println("Machine fixture passed (mutable slots, 2000 simulations, absent and changed add-ons, config)");
    }

    private static void slots() {
        AppEngInternalInventory inventory = new AppEngInternalInventory(10);
        var raw = NonNullList.withSize(10, ItemStack.EMPTY);
        for (int slot = 0; slot < 10; slot++) {
            var sample = new ItemStack(Items.IRON_INGOT, 15);
            raw.set(slot, sample);
            inventory.setItemDirect(slot, sample);
            check(!inventory.isEmpty() && !InventoryProbe.empty(raw), "occupied " + slot);
            sample.shrink(15);
            check(inventory.isEmpty() && InventoryProbe.empty(raw), "emptied in place " + slot);
        }
    }

    private static void simulations() {
        Random random = new Random(4124);
        var inventory = new AppEngInternalInventory(2);
        check(!InventoryProbe.canSimulate(null, inventory), "uncached task stays with AE2");
        check(!InventoryProbe.knownOutput(null), "unrelated inventory has no inscriber filter");
        for (int i = 0; i < 2000; i++) {
            int limit = 1 + random.nextInt(64);
            inventory.setMaxStackSize(1, limit);
            var stored = new ItemStack(i % 3 == 0 ? Items.DIAMOND : Items.IRON_INGOT, random.nextInt(65));
            var result = new ItemStack(Items.IRON_INGOT, 1 + random.nextInt(64));
            if (i % 7 == 0) {
                result.getOrCreateTag().putString("stamp", "ink");
            }
            var before = result.copy();
            inventory.setItemDirect(1, stored);
            var inSlot = stored.copy();
            boolean reference = inventory.insertItem(1, result.copy(), true).isEmpty();
            check(InventoryProbe.simulatedFit(result, inventory) == reference, "output capacity " + i);
            check(ItemStack.matches(result, before), "simulated output untouched");
            check(ItemStack.matches(inventory.getStackInSlot(1), inSlot), "stored stack untouched");
        }
    }

    private static void optional() throws Exception {
        var file = Files.createTempFile("aco-machine", ".properties");
        try {
            Files.writeString(file, "extendedae=false\n");
            check(!AcoCompatMixinPlugin.configured(file, "extendedae"), "extendedae can be turned off");
            check(AcoCompatMixinPlugin.configured(file, "ae2_overclocked"), "overclock still active");
            Files.writeString(file, "extendedae=true\nae2_overclocked=false\n");
            check(AcoCompatMixinPlugin.configured(file, "extendedae"), "extendedae can be turned on");
            check(!AcoCompatMixinPlugin.configured(file, "ae2_overclocked"), "overclock can be turned off");
        } finally {
            Files.deleteIfExists(file);
        }
        for (String mixin : new String[] {"CutterInputsMixin", "ExtendedInscriberWorkMixin", "CutterLookupMixin",
                "OverclockFilterMixin"}) {
            check(!AcoCompatMixinPlugin.compatible(mixin, n -> null), "optional mod absent");
            check(!AcoCompatMixinPlugin.compatible(mixin, n -> new ByteArrayInputStream(new byte[] {1})), "changed class");
            boolean oc = ClassLoader.getSystemResource("moakiee/mixin/MixinCircuitCutterOverclock.class") != null;
            if (ClassLoader.getSystemResource("com/glodblock/github/extendedae/recipe/CircuitCutterRecipe.class") != null
                    && (oc || !mixin.equals("CutterLookupMixin") && !mixin.equals("OverclockFilterMixin"))) {
                check(AcoCompatMixinPlugin.compatible(mixin, ClassLoader::getSystemResourceAsStream), "installed " + mixin);
            }
        }
    }

    private static void owners() throws Exception {
        check(CutterInputs.Owner.declaring(Object.class) == Object.class, "unrelated class unchanged");
        String context = "com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter$CutterRecipeContext";
        ClassLoader loader = MachineWorkFixture.class.getClassLoader();
        if (loader.getResource(context.replace('.', '/') + ".class") != null) {
            Class<?> type = Class.forName(context, false, loader);
            check(CutterInputs.Owner.declaring(type) == type.getField("currentRecipe").getDeclaringClass(), "same field");
            check(CutterInputs.Owner.method(type, "findRecipe", new Class<?>[0]) == type.getMethod("findRecipe").getDeclaringClass(), "same method");
            check(CutterInputs.Owner.method(type, "findRecipe", new Class<?>[] {String.class}) == type, "overload unchanged");
            check(CutterInputs.Owner.method(type, "testRecipe", new Class<?>[0]) == type, "other name unchanged");
        }
    }
}
