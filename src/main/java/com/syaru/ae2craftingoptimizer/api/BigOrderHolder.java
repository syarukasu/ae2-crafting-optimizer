package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.big.OrderStack;

/** A crafting CPU that carries big orders. */
public interface BigOrderHolder {
    OrderStack aco$bigOrders();
}
