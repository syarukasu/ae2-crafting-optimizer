package com.syaru.ae2craftingoptimizer.compat;

/** The pre-cache ExtendedAE matrix consumes AE2 crafting rows synchronously and never stores them. */
public interface MatrixInputs {
    String PROVIDER = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixPattern";

    static boolean reusable(Object provider) {
        return provider instanceof MatrixInputs && PROVIDER.equals(provider.getClass().getName());
    }
}
