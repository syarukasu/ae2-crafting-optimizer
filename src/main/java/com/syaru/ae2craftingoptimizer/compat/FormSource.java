package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.stacks.AEKey;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The tanks of one target's face by chemical form ({@link FormTanks}), behind which only {@link MekanismForms} names
 * Mekanism's and Applied Mekanistics' types: form {@code f} is the form byte of Applied Mekanistics' key (gas 0,
 * infusion 1, pigment 2, slurry 3), whose handler is Mekanism's capability of that form, the handler Applied
 * Mekanistics' external storage inserts that key into.
 */
interface FormSource {
    /** The chemical forms. */
    int FORMS = 4;

    /** Looks up face {@code face} of {@code block}; whether it shows a handler of any form. */
    boolean bind(BlockEntity block, Direction face);

    /** The form of {@code key}, or -1 for a key of no chemical form. */
    int form(AEKey key);

    /** The tanks the handler of form {@code form} shows; 0 without one. */
    int tanks(int form);

    long amount(int form, int tank);

    long capacity(int form, int tank);

    /** Whether tank {@code tank} of form {@code form} holds some of {@code key} (a key of that form). */
    boolean holds(int form, int tank, AEKey key);

    /** Whether tank {@code tank} of form {@code form} would take {@code key} (the handler's validity check). */
    boolean accepts(int form, int tank, AEKey key);
}
