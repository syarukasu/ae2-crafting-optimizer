package com.syaru.ae2craftingoptimizer.api;

import appeng.api.storage.MEStorage;
import java.util.List;
import java.util.NavigableMap;

/** The mounted inventories of a network storage. */
public interface MountTable {
    NavigableMap<Integer, List<MEStorage>> aco$mounts();

    boolean aco$mountsInUse();

    /** Bumped on every mount and unmount. */
    int aco$mountGeneration();
}
