package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;

/** What a tree node makes, how many per request unit, and whether the network emits it. */
record Template(AEKey what, BigInteger amount, boolean emit) {
}
