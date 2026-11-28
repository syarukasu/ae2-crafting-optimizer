package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.storage.CompositeStorage;
import com.google.common.primitives.Ints;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import java.util.Map;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixins;

/** The owner probes the offer and invokes the original commit only after admission. */
public final class MekanismPatternReceipt {
    public enum Outcome { DECLINED_PATH, REJECTED, COMMITTED }

    public interface Target {
        void aco$privateExternalComposite(IActionSource source);
        MEStorage aco$privateExternalStorage();
        IActionSource aco$receiptSource();
    }

    public interface Lanes {
        Map<AEKeyType, MEStorage> aco$receiptLanes();
    }

    public interface ItemHandler {
        IItemHandler aco$receiptHandler();
    }

    public interface Receiver {
        boolean aco$ownsPatternReceipt();
    }

    private MekanismPatternReceipt() {}

    public static Outcome offer(PatternProviderTarget target, KeyCounter[] inputs, IPatternDetails pattern,
            IPatternDetails.PatternInputSink sink) {
        if (!(target instanceof Target privateTarget)
                || !(privateTarget.aco$privateExternalStorage() instanceof CompositeStorage composite)
                || composite.getClass() != CompositeStorage.class || !(composite instanceof Lanes lanes)
                || !(lanes.aco$receiptLanes().get(AEKeyType.items()) instanceof ItemHandler itemLane)
                || !itemLane.getClass().getName().equals("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade")
                || !(itemLane.aco$receiptHandler() instanceof Receiver owner)
                || !owner.aco$ownsPatternReceipt() || !Owners.VERIFIED) return Outcome.DECLINED_PATH;
        var handler = itemLane.aco$receiptHandler();
        for (var input : inputs) {
            var entries = KeyCounterEntryIterator.forCrafting(input);
            while (entries.hasNext()) {
                var entry = entries.next();
                AEKey key = entry.getKey();
                long count = entry.getLongValue();
                // Other lanes retain their original storage callback and source in this same offer.
                boolean accepted = key instanceof AEItemKey item && count > 0
                        ? acceptsItem(handler, item, count)
                        : acceptsLane(lanes, key, count, privateTarget.aco$receiptSource());
                if (!accepted) return Outcome.REJECTED;
            }
        }
        pattern.pushInputsToExternalInventory(inputs, sink);
        return Outcome.COMMITTED;
    }

    private static boolean acceptsLane(Lanes lanes, AEKey key, long count, IActionSource source) {
        var storage = lanes.aco$receiptLanes().get(key.getType());
        return storage != null && storage.insert(key, count, Actionable.SIMULATE, source) != 0;
    }

    private static boolean acceptsItem(IItemHandler handler, AEItemKey item, long count) {
        int offered = Ints.saturatedCast(count);
        var initial = item.toStack(offered);
        var remainder = initial;
        int slots = handler.getSlots();
        for (int slot = 0; slot < slots && !remainder.isEmpty(); slot++) {
            remainder = handler.insertItem(slot, remainder, true);
        }
        return remainder != initial && offered - remainder.getCount() != 0;
    }

    private static final class Owners {
        private static final boolean VERIFIED =
                own("appeng.helpers.patternprovider.PatternProviderTargetCache$1", "ReceiptTargetMixin")
                && own("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade", "ReceiptItemFacadeMixin")
                && compositeOwnsDispatch()
                && Mixins.getMixinsForClass("appeng.me.storage.ExternalStorageFacade").isEmpty();

        private static boolean own(String target, String name) {
            var mixins = Mixins.getMixinsForClass(target);
            return mixins.size() == 1 && mixins.stream().allMatch(mixin ->
                    mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                    && mixin.getClassName().endsWith("." + name));
        }

        private static boolean compositeOwnsDispatch() {
            var mixins = Mixins.getMixinsForClass("appeng.me.storage.CompositeStorage");
            return !mixins.isEmpty() && mixins.stream().allMatch(mixin ->
                    mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                    && switch (mixin.getName()) {
                        case "ReceiptCompositeMixin", "CompositeStorageInventoryCacheMixin",
                                "CompositeStoragePublicationMixin" -> true;
                        default -> false;
                    });
        }
    }
}
