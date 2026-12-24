package com.syaru.ae2craftingoptimizer.compat.mekanism;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.util.Objects;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/**
 * The tanks of one chemical form of a target's face ({@link MekanismForms}), as Mekanism's handler of that form shows
 * them: the handler Applied Mekanistics' external storage inserts that form's keys into. A key's one-unit stack for the
 * handler's validity check is made once and kept per key (eight at most), so a read allocates nothing.
 */
final class ChemicalTanks<C extends Chemical<C>, S extends ChemicalStack<C>> {
    /** The most keys whose stacks are kept at once. */
    static final int PROBES = 256;
    private final Capability<? extends IChemicalHandler<C, S>> capability;
    private final Class<S> stacks;
    /** The validity check's stack of each key seen (the key's one unit), made once. */
    private final Object2ObjectOpenHashMap<MekanismKey, Object> probes = new Object2ObjectOpenHashMap<>();
    private IChemicalHandler<C, S> handler;

    ChemicalTanks(Capability<? extends IChemicalHandler<C, S>> capability, Class<S> stacks) {
        this.capability = capability;
        this.stacks = stacks;
    }

    /** Looks up the form's handler on face {@code face} of {@code block}; whether there is one. */
    boolean bind(BlockEntity block, Direction face) {
        LazyOptional<? extends IChemicalHandler<C, S>> found = block.getCapability(capability, face);
        handler = found.isPresent() ? found.orElseThrow(IllegalStateException::new) : null;
        return handler != null;
    }

    int tanks() {
        return handler == null ? 0 : Math.max(handler.getTanks(), 0);
    }

    long amount(int tank) {
        return handler.getChemicalInTank(tank).getAmount();
    }

    long capacity(int tank) {
        return handler.getTankCapacity(tank);
    }

    /** Whether the tank holds the key's chemical, as Applied Mekanistics compares its keys (the chemical alone). */
    boolean holds(int tank, MekanismKey key) {
        S held = handler.getChemicalInTank(tank);
        return !held.isEmpty() && Objects.equals(held.getType(), key.getStack().getType());
    }

    boolean accepts(int tank, MekanismKey key) {
        Object probe = probe(key);
        return stacks.isInstance(probe) && handler.isValid(tank, stacks.cast(probe));
    }

    /** One unit of the key's chemical, made once per key (equal keys share it). */
    private Object probe(MekanismKey key) {
        Object probe = probes.get(key);
        if (probe == null) {
            if (probes.size() >= PROBES) {
                probes.clear();
            }
            probe = key.withAmount(1L);
            probes.put(key, probe);
        }
        return probe;
    }

    /** How many keys' stacks are kept (for fixtures). */
    int kept() {
        return probes.size();
    }
}
