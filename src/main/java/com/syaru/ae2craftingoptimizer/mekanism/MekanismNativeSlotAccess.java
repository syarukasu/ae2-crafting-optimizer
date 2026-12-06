package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.MekanismSlotMethodWitness;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.inventory.IMekanismInventory;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import mekanism.common.inventory.slot.BasicInventorySlot;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ForgeConfigSpec;

public final class MekanismNativeSlotAccess {
    public static final Object USE_NATIVE_PERMISSION = new Object();
    private static final ClassValue<Boolean> NATIVE_INSERT = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getInventorySlot", int.class, Direction.class)
                        .getDeclaringClass() == IMekanismInventory.class
                        && type.getMethod("insertItem", int.class, ItemStack.class, Direction.class, Action.class)
                        .getDeclaringClass() == IMekanismInventory.class;
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                return false;
            }
        }
    };

    private MekanismNativeSlotAccess() {}

    public static boolean usesNativeInsert(Class<?> type) { return NATIVE_INSERT.get(type); }

    public static IInventorySlot inputSlot(ConfigInventorySlotHolder holder, Direction side, int index) {
        return slotAt(holder.getInventorySlots(side), index);
    }

    public static IInventorySlot slotAt(List<IInventorySlot> slots, int index) {
        return index >= 0 && index < slots.size() ? slots.get(index) : null;
    }

    public interface Admission {
        ItemStack aco$inspectInsertion(ItemStack stack);
        int aco$directInputRoom(ItemStack stack);
        void aco$watchContents(Runnable listener);
        void aco$unwatchContents(Runnable listener);
        boolean aco$internalOnly();
    }

    public interface DirectSlots {
        List<IInventorySlot> aco$liveInputSlots();
    }

    public static boolean ownsLiveSlot(IInventorySlot slot) {
        return slot instanceof Admission && DirectSlotOwners.OWNED.get(slot.getClass());
    }

    public static boolean optimizerEnabled() {
        return MekanismSlotMethodWitness.usesOptimizer() && OptimizerConfig.ENABLED.get();
    }

    private static final class OptimizerConfig {
        static final ForgeConfigSpec.BooleanValue ENABLED = read();

        private static ForgeConfigSpec.BooleanValue read() {
            try {
                var owner = Class.forName("com.mekanismoptimizer.core.MekanismOptimizerConfig");
                var field = owner.getField("ENABLE_ADDON_OPTIMIZATIONS");
                return field.get(null) instanceof ForgeConfigSpec.BooleanValue value ? value : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    public static ItemStack insertThroughOwnedSlot(IInventorySlot slot, ItemStack stack, Action action) {
        if (slot == null) return stack;
        if (action == Action.SIMULATE && OrderedExecutionFeatures.crafting() && slot instanceof Admission admission
                && AdmissionOwners.OWNED.get(slot.getClass())) {
            return admission.aco$inspectInsertion(stack);
        }
        return slot.insertItem(stack, action, AutomationType.EXTERNAL);
    }

    private static boolean inheritsBasicAdmission(Class<?> type) throws NoSuchMethodException {
        return type.getMethod("insertItem", ItemStack.class, Action.class, AutomationType.class)
                .getDeclaringClass() == BasicInventorySlot.class
                && type.getMethod("isItemValid", ItemStack.class).getDeclaringClass() == BasicInventorySlot.class;
    }

    private static final class DirectSlotOwners {
        private static final ClassValue<Boolean> OWNED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return MekanismSlotMethodWitness.verified() && inheritsBasicAdmission(type)
                            && (!MekanismSlotMethodWitness.usesOptimizer() || OptimizerConfig.ENABLED != null);
                } catch (NoSuchMethodException | RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
    }

    private static final class AdmissionOwners {
        private static final String BASE = "mekanism.common.inventory.slot.BasicInventorySlot";
        private static final String MIXIN = "ae2_crafting_optimizer.mixins.json:MekanismNativeSlotAdmissionMixin";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("mekanism",
                BASE.replace('.', '/') + ".class",
                "dd99378675582f46a17ee4cff5b756be4697d5b398cf92f0a208d692b05a8dff")
                && OptionalAddonMixinContracts.matchesClass("mekanism", "mekanism/api/Action.class",
                        "8e7be031f865eea414cce3913d512d00489b1750606a5a218d5d8feb2803a248")
                && ScopedTransformOwners.matchesPhysical(Action.class.getName(), Set.of(), Set.of())
                && ScopedTransformOwners.matchesSingleWovenMixin(BASE, MIXIN);
        private static final ClassValue<Boolean> OWNED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                if (!VERIFIED) return false;
                try {
                    return inheritsBasicAdmission(type)
                            && (type == BasicInventorySlot.class
                            || ScopedTransformOwners.matchesPhysical(type.getName(), Set.of(), Set.of()));
                } catch (NoSuchMethodException | RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
    }

    public interface Face {
        IInventorySlot aco$selectInputSlot(Direction side, int index);
        List<IInventorySlot> aco$directInputSlots(Direction side);
        default Object aco$tryFactoryInputSlot(TileEntityMekanism factory, Direction side, int index) {
            return USE_NATIVE_PERMISSION;
        }
    }

    public interface Receiver {
        ItemHandlerManager aco$verifiedItemManager();
        default Direction aco$cachedDirection() { return null; }
    }

    public interface Manager {
        IHolder aco$itemHolder();
    }

    /** Attached only at the original factory inventory-helper call site. */
    public record FactoryFacing(TileEntityMekanism factory, Supplier<Direction> nativeFacing) implements Supplier<Direction> {
        @Override public Direction get() { return nativeFacing.get(); }
    }
}
