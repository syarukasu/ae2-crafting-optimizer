package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.audit.AuditedMixinsCases;
import com.syaru.ae2craftingoptimizer.runtime.audit.MixinTouchCases;
import com.syaru.ae2craftingoptimizer.runtime.target.PushPartsCases;

/**
 * 3.0.3 AE2 parity without needless fallbacks: the audited foreign planning mixins pass only as read, ACO orders
 * plan, run and report their emitted items as AE2's job does, and the push, power and return paths equal AE2's.
 */
public final class ParityFixture {
    private ParityFixture() {
    }

    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        AuditedMixinsCases.run();
        MixinTouchCases.run();
        JobParityCases.run();
        com.syaru.ae2craftingoptimizer.unified.plan.NormalStockCases.run();
        com.syaru.ae2craftingoptimizer.unified.plan.HeldReadCases.run();
        com.syaru.ae2craftingoptimizer.unified.plan.PlanningTermsCases.run();
        com.syaru.ae2craftingoptimizer.runtime.bulk.FactoryProvidersCases.run();
        PushPartsCases.run();
        System.out.println("Parity fixture passed");
    }
}
