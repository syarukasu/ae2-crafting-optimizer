package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.blockentity.networking.CreativeEnergyCellBlockEntity;
import appeng.blockentity.networking.EnergyCellBlockEntity;
import appeng.me.energy.GridEnergyStorage;
import appeng.me.energy.IEnergyOverlayGridConnection;
import appeng.me.service.EnergyService;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveEnergyAccess;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.ObjectRBTreeSet;
import java.util.Collections;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = EnergyService.class, remap = false)
public abstract class EnergyProviderIteratorMixin implements OrdinaryWaveEnergyAccess {
    @Shadow @Final private SortedSet<IAEPowerStorage> providers;
    @Shadow private boolean ongoingExtractOperation;
    @Shadow private double globalAvailablePower;
    @Shadow private double tickDrainPerTick;
    @Shadow private List<EnergyService> getConnectedServices() { throw new AssertionError(); }
    @Shadow public abstract Collection<IEnergyOverlayGridConnection> getOverlayGridConnections();
    @Unique private static volatile byte aco$ownership;

    @Override
    public long aco$ordinaryWaveEnergyLimit(long energyPerWave, long offeredWaves) {
        if (energyPerWave <= 0 || offeredWaves <= 0 || ongoingExtractOperation || providers.isEmpty()
                || PowerMultiplier.CONFIG.multiply(1) != 1 || !aco$ownsEnergyService()
                || ((Object) this).getClass() != EnergyService.class || !getOverlayGridConnections().isEmpty()) return 0;
        var connected = getConnectedServices();
        if (connected.size() != 1 || connected.get(0) != (Object) this) return 0;
        double exactHeadroom = Math.min(aco$exactIntegerHeadroom(globalAvailablePower, false),
                aco$exactIntegerHeadroom(tickDrainPerTick, true));
        var first = providers.first();
        if (first.getClass() == GridEnergyStorage.class && WavePowerOwners.GRID
                || first.getClass() == EnergyCellBlockEntity.class && WavePowerOwners.CELL
                    && first instanceof EnergyCellWaveAccessor cell && cell.aco$isPowerNoticeQueued()) {
            double stored = first.getAECurrentPower();
            // Stay away from both event thresholds, including the first extraction.
            if (!Double.isFinite(stored) || stored < 1 || first.getAEMaxPower() - stored < 1) return 0;
            exactHeadroom = Math.min(exactHeadroom, stored - 1);
        } else if (first.getClass() != CreativeEnergyCellBlockEntity.class || !WavePowerOwners.CREATIVE) {
            return 0;
        }
        return Math.min(offeredWaves, (long) (Math.max(0, exactHeadroom) / energyPerWave));
    }

    @Unique
    private static double aco$exactIntegerHeadroom(double current, boolean increasing) {
        if (!Double.isFinite(current)) return 0;
        // Integers can be added in one step only while every intermediate retains
        // the smallest binary digit of the existing counter.
        double boundary = 0x1.0p52;
        if (current != Math.rint(current)) {
            long significand = Double.doubleToRawLongBits(current) & 0x000f_ffff_ffff_ffffL;
            if (Math.getExponent(current) >= Double.MIN_EXPONENT) significand |= 1L << 52;
            int exponent = Math.max(Double.MIN_EXPONENT, Math.getExponent(current));
            boundary = Math.scalb(1.0, exponent + 1 + Long.numberOfTrailingZeros(significand));
        }
        if (Math.abs(current) > boundary) return 0;
        return Math.min(0x1.0p52, increasing ? boundary - current : boundary + current);
    }

    private static final class WavePowerOwners {
        private static final String CELL_ACCESS = "ae2_crafting_optimizer.mixins.json:EnergyCellWaveAccessor";
        private static final boolean STORED = pinned("appeng.me.energy.StoredEnergyAmount",
                "ce52396d9220060931ac2f287be45b125156d33b567246f55a70dd0491226ca0", Set.of());
        private static final boolean GRID = STORED && pinned(GridEnergyStorage.class.getName(),
                "fd7f191719ba8f78a5087ad8f3f3b699bc1abfcc5dba830176c9df7ad46a03d5", Set.of());
        private static final boolean CELL = STORED && pinned(EnergyCellBlockEntity.class.getName(),
                "dbecfb580d209a62adde241cce49e76ef067226b4fb1675ac8dba5559307f06f", Set.of(CELL_ACCESS));
        private static final boolean CREATIVE = pinned(CreativeEnergyCellBlockEntity.class.getName(),
                "bc10ce507222da4bbaee6aad9f454020edc922de5c88f2cfacf43575e7af746e", Set.of());

        private static boolean pinned(String name, String sha, Set<String> mixins) {
            return OptionalAddonMixinContracts.matchesClass("ae2", name.replace('.', '/') + ".class", sha)
                    && ScopedTransformOwners.matchesPhysical(name, mixins, mixins);
        }
    }

    @Redirect(method = "extractProviderPower", at = @At(value = "INVOKE",
            target = "Ljava/util/SortedSet;iterator()Ljava/util/Iterator;"), require = 0, allow = 1)
    private Iterator<IAEPowerStorage> aco$avoidUnusedIterator(SortedSet<IAEPowerStorage> providers,
            double requested, Actionable mode) {
        if (OrderedExecutionFeatures.crafting() && providers.getClass() == ObjectRBTreeSet.class
                && (requested == 0.0 || providers.isEmpty()) && aco$ownsEnergyService()) {
            // Only the unused iterator is replaced; native extraction state and accounting still run.
            return Collections.emptyIterator();
        }
        return providers.iterator();
    }

    @Unique
    private static boolean aco$ownsEnergyService() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesSingleWovenMixin("appeng.me.service.EnergyService",
                        "ae2_crafting_optimizer.mixins.json:EnergyProviderIteratorMixin") ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
