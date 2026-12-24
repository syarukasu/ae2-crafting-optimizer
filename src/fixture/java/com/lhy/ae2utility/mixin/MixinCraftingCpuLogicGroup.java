package com.lhy.ae2utility.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.lhy.ae2utility.card.NbtTearCardThreadLocal;
import com.lhy.ae2utility.card.NbtTearFilter;
import com.lhy.ae2utility.card.NbtTearSimulationEnv;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What comes out of a provider with a card stands for the variant awaited. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class MixinCraftingCpuLogicGroup {
    @Inject(method = "executeCrafting", at = @At("HEAD"))
    private void utility$begin(int most, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        NbtTearSimulationEnv.enter(service);
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"))
    private void utility$end(CallbackInfoReturnable<Integer> cir) {
        NbtTearSimulationEnv.enter(null);
    }

    @Redirect(method = "insert", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/inv/ListCraftingInventory;extract(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"))
    private long utility$awaited(ListCraftingInventory awaited, AEKey what, long amount, Actionable mode) {
        if (NbtTearCardThreadLocal.get() != null) {
            for (var entry : awaited.list) {
                if (NbtTearFilter.matchesUnlockExpected(entry.getKey(), what, NbtTearCardThreadLocal.get())) {
                    return awaited.extract(entry.getKey(), amount, mode);
                }
            }
        }
        return awaited.extract(what, amount, mode);
    }

    @Redirect(method = "insert", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/AEKey;matches(Lappeng/api/stacks/GenericStack;)Z"))
    private boolean utility$ordered(AEKey what, GenericStack ordered) {
        return what.matches(ordered) || NbtTearCardThreadLocal.get() != null && ordered != null
                && NbtTearFilter.matchesUnlockExpected(ordered.what(), what, NbtTearCardThreadLocal.get());
    }
}
