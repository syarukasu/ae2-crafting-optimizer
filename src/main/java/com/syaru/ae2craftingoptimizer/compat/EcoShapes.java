package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;
import org.spongepowered.asm.service.MixinService;

/** The part of NeoECOAE's interface {@link EcoCrafting} calls, as 20.5.11 and 20.5.12 have it. */
final class EcoShapes {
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

    private EcoShapes() {
    }

    /** Whether the NeoECOAE there is has that interface. */
    static boolean known() {
        return ClassShape.problem(READ, name -> MixinService.getService().getResourceAsStream(name)).isEmpty();
    }
}
