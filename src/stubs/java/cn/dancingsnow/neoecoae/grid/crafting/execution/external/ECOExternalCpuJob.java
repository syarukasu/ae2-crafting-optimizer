package cn.dancingsnow.neoecoae.grid.crafting.execution.external;

/** What NeoECOAE adds to AE2's (and Advanced AE's) crafting job: whether the player paused it. Compile-only signature of NeoECOAE 20.5.12. Never bundled. */
public interface ECOExternalCpuJob {
    boolean neoecoae$suspended();

    void neoecoae$suspended(boolean suspended);
}
