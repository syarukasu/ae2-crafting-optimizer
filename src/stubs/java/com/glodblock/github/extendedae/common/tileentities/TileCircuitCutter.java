package com.glodblock.github.extendedae.common.tileentities;

import appeng.helpers.externalstorage.GenericStackInv;
import appeng.util.inv.AppEngInternalInventory;

/** ExtendedAE 1.20.1 compile-only signatures. */
public abstract class TileCircuitCutter {
    public abstract AppEngInternalInventory getInput();
    public abstract AppEngInternalInventory getOutput();
    public abstract GenericStackInv getTank();
}
