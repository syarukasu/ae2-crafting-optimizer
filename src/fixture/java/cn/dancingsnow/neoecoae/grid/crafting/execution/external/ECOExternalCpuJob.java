package cn.dancingsnow.neoecoae.grid.crafting.execution.external;

/** What NeoECOAE adds to AE2's (and Advanced AE's) crafting job: whether the player paused it. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public interface ECOExternalCpuJob {
    boolean neoecoae$suspended();

    void neoecoae$suspended(boolean suspended);
}
