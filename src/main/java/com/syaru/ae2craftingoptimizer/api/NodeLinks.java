package com.syaru.ae2craftingoptimizer.api;

import java.util.List;

/** The connections of an AE2 grid node as it holds them, reached through a mixin: never changed here. */
public interface NodeLinks {
    List<?> aco$links();
}
