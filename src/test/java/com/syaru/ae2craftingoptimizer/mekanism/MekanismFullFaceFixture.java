package com.syaru.ae2craftingoptimizer.mekanism;

import java.lang.reflect.Proxy;
import java.util.List;
import mekanism.api.inventory.IInventorySlot;

/** Exercises the live admission proof without creating a level or a machine. */
public final class MekanismFullFaceFixture {
    public static void main(String[] args) {
        var full = slot(false, 64, 64);
        var partial = slot(false, 63, 64);
        var output = slot(true, 0, 64);
        var unknown = slot(false, 64, 64);
        var unsupportedLimit = slot(false, 64, 0);
        require(provesFull(List.of(full, output), unknown, unsupportedLimit), "empty internal-only output is ignored");
        require(!provesFull(List.of(output), unknown, unsupportedLimit), "output-only face cannot enter backoff");
        require(!provesFull(List.of(full, partial, output), unknown, unsupportedLimit), "one open input prevents backoff");
        require(!provesFull(List.of(full, unknown), unknown, unsupportedLimit), "unowned slot prevents backoff");
        require(!provesFull(List.of(full, unsupportedLimit), unknown, unsupportedLimit), "unverified capacity prevents backoff");
        require(!provesFull(List.of(slot(false, 64, 0)), unknown, unsupportedLimit), "nonpositive capacity prevents backoff");
        System.out.println("Mekanism full-face proof passed: mixed output, open input and unknown ownership");
    }

    private static boolean provesFull(List<IInventorySlot> slots, IInventorySlot unknown, IInventorySlot unsupported) {
        return MekanismDirectSink.allInputsFull(slots, null, slot -> slot != unknown, slot -> slot != unsupported);
    }

    private static IInventorySlot slot(boolean internalOnly, int count, int limit) {
        return (IInventorySlot) Proxy.newProxyInstance(IInventorySlot.class.getClassLoader(),
                new Class<?>[] {IInventorySlot.class, MekanismNativeSlotAccess.Admission.class},
                (self, method, args) -> switch (method.getName()) {
                    case "aco$internalOnly" -> internalOnly;
                    case "getLimit" -> limit;
                    case "getCount" -> count;
                    default -> throw new AssertionError("Unexpected call: " + method.getName());
                });
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
