package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CompositeStorage.class, remap = false)
public interface ReceiptCompositeMixin extends MekanismPatternReceipt.Lanes {
    @Override @Accessor("storages")
    Map<AEKeyType, MEStorage> aco$receiptLanes();
}
