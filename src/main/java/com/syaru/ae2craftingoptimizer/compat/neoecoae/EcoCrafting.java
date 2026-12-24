package com.syaru.ae2craftingoptimizer.compat.neoecoae;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.compat.shape.ClassShape;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.service.MixinService;

/**
 * NeoECOAE's crafting providers (its pattern bus, its bulk storage, and those other mods register with it): they take
 * many crafts of a pattern in one batch, which NeoECOAE's own hook on an AE2 CPU's push loop hands them, counted as one
 * operation of the CPU, and send what they make straight to the craft they made it for. ACO hands them the same batches
 * through NeoECOAE's public interface. No class of the mod is loaded without it, and one whose interface is another is
 * left to run its crafts itself ({@link #knows}).
 */
public final class EcoCrafting {
    static final String MOD = "cn.dancingsnow.neoecoae.";
    private static final boolean ACTIVE = ForeignMixins.ecoLoop() && Shapes.known();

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

    /** The part of NeoECOAE's interface {@link EcoCrafting} calls, as 20.5.11 and 20.5.12 have it. */
    private static final class Shapes {
        private static final String ECO = "cn/dancingsnow/neoecoae/";
        private static final String FACADE = ECO + "api/me/ECOFastPathFacade";
        private static final String PROVIDER = "Lappeng/api/networking/crafting/ICraftingProvider;";
        private static final String PARALLEL = "L" + ECO + "api/me/provider/ECOParallelCraftingProvider;";
        private static final String COUNTER = "Lappeng/api/stacks/KeyCounter;";
        private static final String BATCH = "Lappeng/api/crafting/IPatternDetails;[" + COUNTER + COUNTER + COUNTER
                + "Lappeng/crafting/inv/ListCraftingInventory;JDLappeng/api/networking/energy/IEnergyService;"
                + "Lnet/minecraft/world/level/Level;Ljava/util/UUID;)L" + FACADE + "$PreparedBatch;";
        private static final String STACKS = "()Ljava/util/List;";
        private static final List<ClassShape> READ = List.of(
                new ClassShape(FACADE)
                        .method("supportsNativeProvider", "(" + PROVIDER + ")Z")
                        .method("prepare", "(" + PROVIDER + BATCH)
                        .method("prepareParallel", "(" + PARALLEL + BATCH),
                new ClassShape(FACADE + "$PreparedBatch")
                        .method("craftCount", "()J")
                        .method("inputTotal", STACKS)
                        .method("outputs", STACKS)
                        .method("remainders", STACKS)
                        .method("submit", "(L" + FACADE + "$EnergyAccount;)Z"),
                new ClassShape(ECO + "api/me/provider/ECOParallelCraftingProviders")
                        .method("find", "(Ljava/lang/Object;)" + PARALLEL),
                new ClassShape(ECO + "api/me/provider/ECOJobAwareCraftingProvider")
                        .method("pushPattern", "(Lappeng/api/crafting/IPatternDetails;[" + COUNTER + "Ljava/util/UUID;)Z"),
                new ClassShape(ECO + "grid/crafting/execution/external/ECOExternalCpuJob")
                        .method("neoecoae$suspended", "()Z")
                        .method("neoecoae$suspended", "(Z)V"));

        private Shapes() {
        }

        /** Whether the NeoECOAE there is has that interface. */
        static boolean known() {
            return ClassShape.problem(READ, name -> MixinService.getService().getResourceAsStream(name)).isEmpty();
        }
    }
}
