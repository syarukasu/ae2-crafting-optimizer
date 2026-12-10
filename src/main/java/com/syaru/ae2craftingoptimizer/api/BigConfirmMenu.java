package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.unified.BigConfirm;

/** AE2's craft confirm menu, which ACO lets plan and start an order beyond AE2's int. */
public interface BigConfirmMenu {
    /** Plans {@code order} in this menu (server) in place of AE2's own job. */
    void aco$begin(BigConfirm order);
}
