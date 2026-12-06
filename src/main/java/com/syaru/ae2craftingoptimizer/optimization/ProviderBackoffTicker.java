package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.networking.ticking.TickRateModulation;

/** AE2本体 PatternProviderLogic 専用の ticker 起床ガード。サーバースレッド専用。 */
public interface ProviderBackoffTicker {
    /** true=処理済み（tick中は記憶、非アクティブは破棄）。false=従来どおり即 alertDevice。 */
    boolean aco$deferWake();

    void aco$enterTick();

    TickRateModulation aco$exitTick(TickRateModulation rate);

    /** Runs after AE2 has processed the current ticker's result. */
    static void runAtNextStart(Runnable task) {
        ServerTickClock.wakeAt(ServerTickClock.currentTick() + 1, task);
    }

    static void markTickerApplied() { Activation.tickerApplied = true; }

    static boolean tickerApplied() { return Activation.tickerApplied; }

    final class Activation {
        private static volatile boolean tickerApplied;
        private Activation() {}
    }
}
