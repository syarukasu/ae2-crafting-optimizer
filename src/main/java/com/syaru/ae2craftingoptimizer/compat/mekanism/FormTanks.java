package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.ExtraTanks;
import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A target's chemical tanks for the capacity model ({@link ExtraTanks}): the keys of the copy that have a chemical form
 * are its tank keys when there are two or more of them ({@link #prepare}), and the tanks shown are those of the forms
 * among them, form by form. Each form has a handler of its own, but one tank may hold any form, one at a time (Mekanism's
 * merged chemical tank, shown empty by every form's handler while it is empty): with keys of two forms or more, every
 * empty tank counts as one another key may take first ({@link #emptiesShared}), so a batch goes only into tanks that
 * already hold its key. The tanks of each form are read through the handler once per read, nothing allocated once a key
 * was seen.
 */
final class FormTanks implements ExtraTanks {
    private final Source source;
    /** The forms read for the copy readied last (a bit per form), none when it has fewer than two chemical keys. */
    private int forms;
    /** Where each form's tanks begin among the tanks shown; the last entry is their count. */
    private final int[] starts = new int[Source.FORMS + 1];

    FormTanks(Source source) {
        this.source = source;
    }

    @Override
    public boolean bind(BlockEntity block, Direction face) {
        forms = 0;
        Arrays.fill(starts, 0);
        return source.bind(block, face);
    }

    @Override
    public int prepare(CopyInputs inputs) {
        int keys = 0;
        int seen = 0;
        for (int key = 0; key < inputs.size(); key++) {
            int form = source.form(inputs.key(key));
            if (form >= 0) {
                keys++;
                seen |= 1 << form;
            }
        }
        forms = keys > 1 ? seen : 0;
        lay();
        return forms == 0 ? 0 : keys;
    }

    /** Where each read form's tanks begin. */
    private void lay() {
        for (int form = 0; form < Source.FORMS; form++) {
            starts[form + 1] = starts[form] + ((forms & 1 << form) != 0 ? source.tanks(form) : 0);
        }
    }

    @Override
    public boolean tankKey(AEKey key) {
        int form = source.form(key);
        return form >= 0 && (forms & 1 << form) != 0;
    }

    @Override
    public boolean emptiesShared() {
        return Integer.bitCount(forms) > 1;
    }

    @Override
    public int tanks() {
        return starts[Source.FORMS];
    }

    @Override
    public long tankAmount(int tank) {
        int form = formOf(tank);
        return source.amount(form, tank - starts[form]);
    }

    @Override
    public long tankCapacity(int tank) {
        int form = formOf(tank);
        return source.capacity(form, tank - starts[form]);
    }

    @Override
    public boolean tankHolds(int tank, AEKey key) {
        int form = formOf(tank);
        return source.form(key) == form && source.holds(form, tank - starts[form], key);
    }

    @Override
    public boolean tankAccepts(int tank, AEKey key) {
        int form = formOf(tank);
        return source.form(key) == form && source.accepts(form, tank - starts[form], key);
    }

    /** The form whose tanks tank {@code tank} is among. */
    private int formOf(int tank) {
        int form = 0;
        while (tank >= starts[form + 1]) {
            form++;
        }
        return form;
    }

    /**
     * The tanks of one target's face by chemical form ({@link FormTanks}), behind which only {@link MekanismForms}
     * names Mekanism's and Applied Mekanistics' types: form {@code f} is the form byte of Applied Mekanistics' key (gas
     * 0, infusion 1, pigment 2, slurry 3), whose handler is Mekanism's capability of that form, the handler Applied
     * Mekanistics' external storage inserts that key into.
     */
    interface Source {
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
}
