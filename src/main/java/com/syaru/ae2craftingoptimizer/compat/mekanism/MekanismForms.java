package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.stacks.AEKey;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.chemical.gas.GasStack;
import mekanism.api.chemical.infuse.InfusionStack;
import mekanism.api.chemical.pigment.PigmentStack;
import mekanism.api.chemical.slurry.SlurryStack;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Mekanism's four chemical handlers of a target's face ({@link FormTanks.Source}), in the order of Applied Mekanistics'
 * form bytes ({@code MekanismKey.GAS} 0 to {@code SLURRY} 3): the four capabilities its external storage looks up on
 * that face and inserts each form's keys into. Loaded only when Mekanism and Applied Mekanistics are installed and
 * their classes passed the structural checks ({@link ChemicalTargets}).
 */
final class MekanismForms implements FormTanks.Source {
    private final ChemicalTanks<?, ?>[] forms = {
        new ChemicalTanks<>(Capabilities.GAS_HANDLER, GasStack.class),
        new ChemicalTanks<>(Capabilities.INFUSION_HANDLER, InfusionStack.class),
        new ChemicalTanks<>(Capabilities.PIGMENT_HANDLER, PigmentStack.class),
        new ChemicalTanks<>(Capabilities.SLURRY_HANDLER, SlurryStack.class)
    };

    @Override
    public boolean bind(BlockEntity block, Direction face) {
        boolean any = false;
        for (ChemicalTanks<?, ?> form : forms) {
            any |= form.bind(block, face);
        }
        return any;
    }

    @Override
    public int form(AEKey key) {
        return key instanceof MekanismKey chemical ? chemical.getForm() : -1;
    }

    @Override
    public int tanks(int form) {
        return forms[form].tanks();
    }

    @Override
    public long amount(int form, int tank) {
        return forms[form].amount(tank);
    }

    @Override
    public long capacity(int form, int tank) {
        return forms[form].capacity(tank);
    }

    @Override
    public boolean holds(int form, int tank, AEKey key) {
        return key instanceof MekanismKey chemical && forms[form].holds(tank, chemical);
    }

    @Override
    public boolean accepts(int form, int tank, AEKey key) {
        return key instanceof MekanismKey chemical && forms[form].accepts(tank, chemical);
    }
}
