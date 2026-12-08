package com.syaru.ae2craftingoptimizer.api;

/** A CPU inventory that counts the inserts which can raise its stock. */
public interface InsertVersioned {
    /** Increments on every MODULATE insert of a positive amount except a reinjection of own inputs. */
    long aco$insertVersion();
}
