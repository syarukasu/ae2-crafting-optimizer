package com.syaru.ae2craftingoptimizer.api;

/** The storage service of a grid, as versions that change whenever its inventory, or one key of it, changes. */
public interface StorageVersion {
    long aco$storageVersion();

    /**
     * The version of one key ({@code KeyIndex.GLOBAL} id): it changes when that key's amount (published
     * or true) changes, never for other keys; the grid's version where no key is tracked.
     */
    default long aco$keyVersion(int keyId) {
        return aco$storageVersion();
    }
}
