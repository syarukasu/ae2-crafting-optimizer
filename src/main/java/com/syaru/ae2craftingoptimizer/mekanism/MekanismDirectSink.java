package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.ExternalStorageFacade;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/** Ordinary AE2 insertion against two receiver-owned live lanes, without an external storage search. */
public final class MekanismDirectSink implements DirectPushRouter.Sink {
    public record Face(MekanismRegistrationRoutes routes, Direction side, Capability<?> chemicalCapability,
            LazyOptional<?> item, LazyOptional<?> chemical) {}

    public interface Owner {
        Face aco$openDirectFace(Direction side, Capability<?> capability);
        boolean aco$directFaceLive(Face face);
    }

    private final Owner owner;
    private final Face face;
    private final int chemicalForm;
    private final MEStorage item;
    private final MEStorage chemical;

    private MekanismDirectSink(Owner owner, Face face, int chemicalForm, MEStorage item, MEStorage chemical) {
        this.owner = owner;
        this.face = face;
        this.chemicalForm = chemicalForm;
        this.item = item;
        this.chemical = chemical;
    }

    public static MekanismDirectSink bind(BlockEntity entity, Direction side, KeyCounter[] inputs) {
        int form = inputForm(inputs);
        if (form < 0) return null;
        if (!(entity instanceof Owner owner)) {
            DirectPushRouter.count("directPush.noMekanismOwner");
            return null;
        }
        var capability = form == 0 ? Capabilities.GAS_HANDLER : Capabilities.INFUSION_HANDLER;
        var face = owner.aco$openDirectFace(side, capability);
        if (face == null) return null;
        Object item = face.item().orElse(null);
        var chemical = MekanismChemicalAdmission.directLane(form, face.chemical().orElse(null));
        if (!(item instanceof ProxyItemHandler handler) || item.getClass() != ProxyItemHandler.class || chemical == null) {
            DirectPushRouter.count("directPush.unownedLane");
            return null;
        }
        return new MekanismDirectSink(owner, face, form, ExternalStorageFacade.of(handler), chemical);
    }

    private static int inputForm(KeyCounter[] inputs) {
        int form = -1;
        boolean item = false;
        for (var slot : inputs) {
            if (slot == null || slot.getClass() != KeyCounter.class) return -1;
            for (var row : slot) {
                if (row.getLongValue() <= 0) return -1;
                if (row.getKey() instanceof AEItemKey) {
                    item = true;
                } else {
                    int next = MekanismChemicalAdmission.keyForm(row.getKey());
                    if (next < 0 || next > 1 || (form >= 0 && next != form)) return -1;
                    form = next;
                }
            }
        }
        return item ? form : -1;
    }

    @Override public boolean isLive() { return owner.aco$directFaceLive(face); }
    @Override public boolean matches(KeyCounter[] inputs) { return inputForm(inputs) == chemicalForm; }
    @Override public boolean supports(AEKey key) {
        return key instanceof AEItemKey || MekanismChemicalAdmission.keyForm(key) == chemicalForm;
    }

    @Override public long preview(AEKey key, long amount, IActionSource source) {
        var storage = lane(key);
        long read = MekanismPatternReceipt.inspectLiveLane(storage, key, amount);
        if (read != MekanismPatternReceipt.USE_NATIVE_LANE) {
            DirectPushRouter.count(key instanceof AEItemKey ? "directPush.itemLiveRead" : "directPush.chemicalLiveRead");
            return read;
        }
        DirectPushRouter.count("directPush.nativeSimulation");
        return storage.insert(key, amount, Actionable.SIMULATE, source);
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return lane(key).insert(key, amount, mode, source);
    }

    private MEStorage lane(AEKey key) { return key instanceof AEItemKey ? item : chemical; }
}
