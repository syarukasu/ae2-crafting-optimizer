package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.me.storage.NetworkStorage;

/** An observed native empty read for the currently mounted bus and this exact grid. */
public interface ObservedSelfBus {
    boolean aco$stillReadsOwnGrid(NetworkStorage root);
}
