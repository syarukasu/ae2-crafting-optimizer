package com.syaru.ae2craftingoptimizer.compat.gtceu;

import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler;
import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The changes of what the input slots and tanks of a GTCEu machine hold, heard as the machine's own recipe logic hears of them
 * ({@code addChangedListener}). One count for each machine, listening from the first push into it on.
 */
final class GtContents {
    private static final Map<MetaMachine, Changes> HEARD = Collections.synchronizedMap(new WeakHashMap<>());

    private GtContents() {
    }

    static Changes of(MetaMachine machine) {
        return HEARD.computeIfAbsent(machine, GtContents::listen);
    }

    private static Changes listen(MetaMachine machine) {
        Changes changes = new Changes();
        for (MachineTrait trait : machine.getTraits()) {
            if (trait instanceof NotifiableItemStackHandler items && items.getCapabilityIO().support(IO.IN)) {
                items.addChangedListener(changes::note);
            } else if (trait instanceof NotifiableFluidTank fluids && fluids.getCapabilityIO().support(IO.IN)) {
                fluids.addChangedListener(changes::note);
            }
        }
        return changes;
    }
}
