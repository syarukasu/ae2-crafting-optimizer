package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import java.util.UUID;
import net.minecraft.world.level.Level;

/**
 * NeoECOAE's crafting providers (its pattern bus, its bulk storage, and those other mods register with it): they take
 * many crafts of a pattern in one batch, which NeoECOAE's own hook on an AE2 CPU's push loop hands them, counted as one
 * operation of the CPU, and send what they make straight to the craft they made it for. ACO hands them the same batches
 * through NeoECOAE's public interface. No class of the mod is loaded without it, and one whose interface is another is
 * left to run its crafts itself ({@link #knows}).
 */
public final class EcoCrafting {
    static final String MOD = "cn.dancingsnow.neoecoae.";
    private static final boolean ACTIVE = ForeignMixins.ecoLoop() && EcoShapes.known();

    private EcoCrafting() {
    }

    /** One craft: its pattern, what each slot takes, what it makes and leaves, and its power. */
    public record Copy(IPatternDetails details, KeyCounter[] inputs, KeyCounter outputs, KeyCounter containers, double power) {
    }

    /** Where a craft runs: the network's energy, the CPU's level, and the id of the craft (null: none NeoECOAE finds). */
    public record Place(IEnergyService energy, Level level, UUID jobId) {
    }

    /** Whether {@code provider} is one of NeoECOAE's, and ACO hands it what NeoECOAE's own loop would. */
    public static boolean knows(ICraftingProvider provider) {
        return ACTIVE && provider.getClass().getName().startsWith(MOD);
    }

    /** Whether {@code provider} takes batches that count as one operation. */
    public static boolean batches(ICraftingProvider provider) {
        return ACTIVE && EcoLinks.batches(provider);
    }

    /** {@code provider} as the craft {@code jobId} pushes into it: one that asks whose craft it is, is told. */
    public static ICraftingProvider forJob(ICraftingProvider provider, UUID jobId) {
        return ACTIVE && jobId != null ? EcoLinks.forJob(provider, jobId) : provider;
    }

    /** A batch of up to {@code most} crafts out of {@code held}, or null where {@code provider} takes none now. */
    public static EcoBatch prepare(ICraftingProvider provider, Copy copy, ListCraftingInventory held, long most, Place place) {
        return ACTIVE ? EcoLinks.prepare(provider, copy, held, most, place) : null;
    }

    /** Whether the player paused the craft of the CPU's job {@code held} with NeoECOAE's button. */
    public static boolean paused(Object held) {
        return ACTIVE && held != null && EcoLinks.paused(held);
    }

    /** Pauses it, as NeoECOAE does where nobody knows whether a batch was taken; whether it could. */
    public static boolean pause(Object held) {
        return ACTIVE && held != null && EcoLinks.pause(held);
    }
}
