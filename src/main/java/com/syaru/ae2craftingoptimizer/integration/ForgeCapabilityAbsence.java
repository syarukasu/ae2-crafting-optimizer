package com.syaru.ae2craftingoptimizer.integration;

import appeng.capabilities.Capabilities;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityDispatcher;
import net.minecraftforge.common.capabilities.CapabilityProvider;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

/** Checks the existing Forge attachments without invoking capability suppliers. */
public final class ForgeCapabilityAbsence {
    private ForgeCapabilityAbsence() {}

    public static boolean excludes(BlockEntity entity, Capability<?> capability) {
        return ForgeProvider.excludes(entity, capability, false);
    }

    public static boolean excludesOnDirectRoute(BlockEntity entity, Capability<?> capability) {
        return ForgeProvider.excludes(entity, capability, true);
    }

    private record ProviderFields(VarHandle lazy, VarHandle initialized, VarHandle valid, VarHandle dispatcher,
            boolean hasEjectHook) {}
    private record DispatcherFields(VarHandle providers, VarHandle compiled) {}

    private static final class ForgeProvider {
        private static final ProviderFields PROVIDER = providerFields();

        static boolean excludes(BlockEntity tile, Capability<?> capability, boolean direct) {
            var current = PROVIDER;
            if (current == null) {
                if (direct) DirectPushRouter.count("directPush.forgeAttachmentAccessUnavailable");
                return false;
            }
            if ((boolean) current.lazy().get(tile) && !(boolean) current.initialized().get(tile)) {
                if (direct) DirectPushRouter.count("directPush.forgeAttachmentNotInitialized");
                return false;
            }
            if (current.hasEjectHook() && (!direct || !EjectHooks.noEndpoints())) {
                if (direct) DirectPushRouter.count("directPush.forgeEjectRegistrations");
                return false;
            }
            Object dispatcher = current.dispatcher().get(tile);
            if (dispatcher == null || !(boolean) current.valid().get(tile)) return true;
            boolean excluded = ForgeDispatcher.excludes((CapabilityDispatcher) dispatcher, capability, direct);
            if (direct && !excluded) DirectPushRouter.count("directPush.forgeDispatcherUndeclared");
            return excluded;
        }

        private static ProviderFields providerFields() {
            try {
                var owner = CapabilityProvider.class;
                // Verify the actual inherited fallback. Other methods woven into BlockEntity are irrelevant here.
                String hash = "91d7ff7fd801cbbd2f2db9da73b522660a9f449aca0a5c6ff7b90155116d483b";
                if (BlockEntity.class.getMethod("getCapability", Capability.class, Direction.class)
                                .getDeclaringClass() != owner) return null;
                boolean hasEjectHook = !nativeForge(owner, hash);
                if (hasEjectHook && (!Boolean.getBoolean("aco.measure.directPushRouter")
                        || !EjectHooks.matches(owner, hash))) {
                    DirectPushRouter.count("directPush.forgeAttachmentOwnerUnproven");
                    return null;
                }
                var access = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
                return new ProviderFields(access.findVarHandle(owner, "isLazy", boolean.class),
                        access.findVarHandle(owner, "initialized", boolean.class),
                        access.findVarHandle(owner, "valid", boolean.class),
                        access.findVarHandle(owner, "capabilities", CapabilityDispatcher.class), hasEjectHook);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                DirectPushRouter.count("directPush.forgeAttachmentReflectionUnavailable");
                return null;
            }
        }
    }

    private static final class EjectHooks {
        private static final String INDEX = "com.moakiee.thunderbolt.core.eject.EjectEndpointIndex";
        private static final MethodHandle EMPTY = locate();

        static boolean matches(Class<?> owner, String hash) {
            if (EMPTY == null) return false;
            if (ForgeCapabilityLookupWitness.verifiedEjectRoute()) return true;
            var mixins = Set.of("ending_library.mixins.json:capability.CapabilityProviderMixin",
                    "thunderbolt.mixins.json:platform.eject.EjectCapabilityMixin");
            return OptionalAddonMixinContracts.matchesClass("forge", owner.getName().replace('.', '/') + ".class", hash)
                    && OptionalAddonMixinContracts.matchesClass("ending_library",
                            "com/mega/endinglib/mixin/capability/CapabilityProviderMixin.class",
                            "0826c04ac98677e617fc45cb42d586cda7b4ac11a8274b312e14bcb9ca81daef")
                    && OptionalAddonMixinContracts.matchesClass("thunderbolt",
                            "com/moakiee/thunderbolt/mixin/platform/eject/EjectCapabilityMixin.class",
                            "80891fc2cb94abf0ee5a08202e0e26a642a26f708364d0edc991fda31bd917c2")
                    && ScopedTransformOwners.matchesExactWovenMixins(owner.getName(), mixins);
        }

        static boolean noEndpoints() {
            try {
                return EMPTY != null && (boolean) EMPTY.invokeExact();
            } catch (Throwable unavailable) {
                return false;
            }
        }

        private static MethodHandle locate() {
            try {
                var type = Class.forName(INDEX, false, ForgeCapabilityAbsence.class.getClassLoader());
                if (!ForgeCapabilityLookupWitness.verifiedEjectIndex()
                        && !(OptionalAddonMixinContracts.matchesClass("thunderbolt", INDEX.replace('.', '/') + ".class",
                                "be2c0989f2d81e279ca607638eca25294f864a1795a7ddda66dabe01f3c9622fb")
                            && ScopedTransformOwners.matchesPhysical(INDEX, Set.of(), Set.of()))) return null;
                var instance = type.getField("INSTANCE").get(null);
                return MethodHandles.publicLookup().findVirtual(type, "isEmpty", MethodType.methodType(boolean.class)).bindTo(instance);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static final class ForgeDispatcher {
        private static final String HASH = "a846d830c797746a864a9c34093612b0e9f76d2902a2fde705115fda0b9e46ad";
        private static final DispatcherFields DISPATCHER = dispatcherFields();

        static boolean excludes(CapabilityDispatcher dispatcher, Capability<?> capability, boolean direct) {
            var current = DISPATCHER;
            if (current == null) return false;
            if (current.compiled() == null) return ((ICapabilityProvider[]) current.providers().get(dispatcher)).length == 0;
            var compiled = (ICapabilityProvider) current.compiled().get(dispatcher);
            if (compiled == null) return false;
            if (!direct) return OrderedBalmDispatch.excludesFromExistingDispatcher(compiled, capability);
            if (OrderedBalmDispatch.excludesFromDirectRouteDispatcher(compiled, capability)) return true;
            if (!ForgeCapabilityLookupWitness.verifiedModernDispatcher()) return false;
            boolean excluded = true;
            for (var provider : (ICapabilityProvider[]) current.providers().get(dispatcher)) {
                if (provider == null) return false;
                if (capability != ForgeCapabilities.ITEM_HANDLER && capability != ForgeCapabilities.FLUID_HANDLER) {
                    String providerName = provider.getClass().getName();
                    if (ForgeCapabilityLookupWitness.verifiedAeExternalStorageProvider()
                            && providerName.equals("appeng.init.InitCapabilities$1")
                            || ForgeCapabilityLookupWitness.verifiedFabricTransferProvider()
                            && providerName.equals("net.fabricmc.fabric.impl.transfer.compat.TransferApiForgeCompat$1")) continue;
                }
                if (capability == Capabilities.CRAFTING_MACHINE || capability == Capabilities.STORAGE) {
                    String providerName = provider.getClass().getName();
                    if (ForgeCapabilityLookupWitness.verifiedGtEnergyProvider()
                            && providerName.equals("com.gregtechceu.gtceu.api.capability.compat.EUToFEProvider")
                            || ForgeCapabilityLookupWitness.verifiedAppFluxEnergyProvider()
                            && providerName.equals("com.glodblock.github.appflux.AppFlux$1")) continue;
                }
                var declared = RouteWitness.eligible(provider);
                if (declared == null || declared == capability) {
                    if (InfinityRefreshTrace.TICKS <= 0) return false;
                    InfinityRefreshTrace.decline("directPush.unknownAttachment", provider);
                    excluded = false;
                }
            }
            return excluded;
        }

        private static DispatcherFields dispatcherFields() {
            var owner = CapabilityDispatcher.class;
            String modern = "modernfix-modernfix.mixins.json:perf.faster_capabilities.CapabilityDispatcherMixin";
            try {
                var access = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
                if (nativeForge(owner, HASH)) {
                    return new DispatcherFields(access.findVarHandle(owner, "caps", ICapabilityProvider[].class), null);
                }
                if (OptionalAddonMixinContracts.matchesClass("modernfix",
                            "org/embeddedt/modernfix/common/mixin/perf/faster_capabilities/CapabilityDispatcherMixin.class",
                            "d21d83d0e9695d59b0937fa8056731293e963bd3d6f6578f56fd8fc2a1f3fd52")
                        && OptionalAddonMixinContracts.matchesClass("forge", owner.getName().replace('.', '/') + ".class", HASH)
                        && (ForgeCapabilityLookupWitness.verifiedModernDispatcher()
                            || ScopedTransformOwners.matchesSingleWovenMixin(owner.getName(), modern))) {
                    return new DispatcherFields(access.findVarHandle(owner, "caps", ICapabilityProvider[].class),
                            access.findVarHandle(owner, "mfix$turboDispatcher", ICapabilityProvider.class));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
            return null;
        }
    }

    private static boolean nativeForge(Class<?> type, String hash) {
        return OptionalAddonMixinContracts.matchesClass("forge", type.getName().replace('.', '/') + ".class", hash)
                && ScopedTransformOwners.matchesPhysical(type.getName(), Set.of(), Set.of());
    }
}
