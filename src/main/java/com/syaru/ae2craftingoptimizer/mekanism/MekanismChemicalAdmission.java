package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.MekanismSlotMethodWitness;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.chemical.BasicChemicalTank;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.chemical.IMekanismChemicalHandler;
import mekanism.api.chemical.ISidedChemicalHandler;
import net.minecraft.core.Direction;

/** Preview live gas and infusion tanks at their original provider admission boundary. */
public final class MekanismChemicalAdmission {
    public static final long NATIVE = Long.MIN_VALUE;
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    public static final String FACADE = "me.ramidzkh.mekae2.ae2.stack.ChemicalHandlerFacade";
    private static final String KEY = "me.ramidzkh.mekae2.ae2.MekanismKey";
    private static final String PROXY = "mekanism.common.capabilities.proxy.ProxyChemicalHandler";
    private static final String DYNAMIC = "mekanism.common.capabilities.chemical.dynamic.DynamicChemicalHandler";
    private static final String TANK = "mekanism.api.chemical.BasicChemicalTank";

    private MekanismChemicalAdmission() {}

    static int keyForm(AEKey key) {
        if (key == null || !key.getClass().getName().equals(KEY)) return -1;
        var access = AppMek.ACCESS;
        if (access == null || key.getClass() != access.key) return -1;
        try {
            return (byte) access.form.invokeExact(key);
        } catch (UnsupportedOperationException unsupported) {
            return -1;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    static MEStorage directLane(int form, Object handler) {
        if (form < 0 || form > 1 || !(handler instanceof IChemicalHandler<?, ?> chemical)
                || !(handler instanceof Proxy) || !ProxyOwner.VERIFIED.get(handler.getClass())) return null;
        var access = AppMek.ACCESS;
        if (access == null) return null;
        var handlers = new IChemicalHandler<?, ?>[4];
        handlers[form] = chemical;
        try {
            return (MEStorage) access.constructor.invokeExact(handlers, false, (Runnable) () -> {});
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    public interface Proxy {
        boolean aco$ownsChemicalPreview();
        long aco$previewChemical(ChemicalStack<?> stack);
        long aco$liveChemicalRoom(ChemicalStack<?> stack);
    }

    public interface Permission {
        boolean aco$allowsChemicalInput(int tank, Direction side);
    }

    public interface Tank<S extends ChemicalStack<?>> {
        long aco$remainingAfterPreview(S offered, AutomationType automation);
        long aco$remainingAfterLivePreview(S offered, AutomationType automation);
    }

    public static boolean canInstall(String target) {
        return switch (target) {
            case DYNAMIC -> matches(DYNAMIC, "3d091b63b0a1d5f6a4468a90279a9c04314abacc799cadefb96e5c4275aa4b54");
            case TANK -> matches(TANK, "812bac57941bd502cda38cf544bd62958f0074f811a2fba1bed8c061120a4823");
            default -> false;
        };
    }

    public static long preview(MEStorage lane, AEKey key, long amount) {
        return preview(lane, key, amount, false);
    }

    static long previewLive(MEStorage lane, AEKey key, long amount) {
        return preview(lane, key, amount, true);
    }

    private static long preview(MEStorage lane, AEKey key, long amount, boolean liveOnly) {
        if (amount <= 0 || !lane.getClass().getName().equals(FACADE)
                || !key.getClass().getName().equals(KEY)) return NATIVE;
        var access = AppMek.ACCESS;
        if (access == null || lane.getClass() != access.facade || key.getClass() != access.key) return NATIVE;
        try {
            var handlers = (IChemicalHandler<?, ?>[]) access.handlers.invokeExact(lane);
            byte form = (byte) access.form.invokeExact(key);
            if (form < 0 || form > 1 || form >= handlers.length || !(handlers[form] instanceof Proxy proxy)
                    || !ProxyOwner.VERIFIED.get(handlers[form].getClass())) return NATIVE;
            if (!proxy.aco$ownsChemicalPreview()) {
                if (liveOnly) InfinityRefreshTrace.decline("directPush.unownedChemicalProxy", proxy);
                return NATIVE;
            }
            if (!VerifiedChemicalKey.matchesDirectDebit(key)) {
                if (liveOnly) InfinityRefreshTrace.decline("directPush.unownedChemicalKey", key);
                return NATIVE;
            }
            var offered = (ChemicalStack<?>) access.withAmount.invokeExact(key, amount);
            if (liveOnly) return proxy.aco$liveChemicalRoom(offered);
            return amount - proxy.aco$previewChemical(offered);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    public static <C extends Chemical<C>, S extends ChemicalStack<C>> boolean owns(ISidedChemicalHandler<C, S> handler) {
        return handler instanceof Permission && handler instanceof IMekanismChemicalHandler<?, ?, ?>
                && OrderedChemicalTransfer.ownsNative(handler) && DynamicOwner.VERIFIED;
    }

    @SuppressWarnings("unchecked")
    public static <C extends Chemical<C>, S extends ChemicalStack<C>> long remaining(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side) {
        // Start with the handler's regular size observation. Never retry it after a
        // sided permission callback or speculatively reuse a prior row's result.
        var empty = handler.getEmptyStack();
        int size = handler.getTanks(side);
        if (size != 1) {
            return OrderedChemicalTransfer.insertNative(handler, offered, side, Action.SIMULATE, empty, size).getAmount();
        }
        if (!((Permission) handler).aco$allowsChemicalInput(0, side)) return offered.getAmount();
        var tank = ((IMekanismChemicalHandler<C, S, ?>) handler).getChemicalTank(0, side);
        if (tank == null) return offered.getAmount();
        if (tank instanceof Tank<?> preview && TankOwner.VERIFIED && TankOwner.TYPES.get(tank.getClass())) {
            return ((Tank<S>) preview).aco$remainingAfterPreview(offered,
                    side == null ? AutomationType.INTERNAL : AutomationType.EXTERNAL);
        }
        return tank.insert(offered, Action.SIMULATE, side == null ? AutomationType.INTERNAL : AutomationType.EXTERNAL).getAmount();
    }

    @SuppressWarnings("unchecked")
    public static <C extends Chemical<C>, S extends ChemicalStack<C>> long readLive(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side) {
        int count = handler.getTanks(side);
        if (count == 0) return 0;
        if (count != 1) {
            InfinityRefreshTrace.decline("directPush.multipleChemicalTanks", handler);
            return NATIVE;
        }
        var tank = ((IMekanismChemicalHandler<C, S, ?>) handler).getChemicalTank(0, side);
        if (!(tank instanceof Tank<?> preview) || !MekanismSlotMethodWitness.verifiedTank()
                || !DirectTankOwner.TYPES.get(tank.getClass())) {
            InfinityRefreshTrace.decline("directPush.unownedChemicalTank", tank);
            return NATIVE;
        }
        if (!((Permission) handler).aco$allowsChemicalInput(0, side)) return 0;
        // Permissions can change which tank the side exposes. Read it again before using it.
        if (((IMekanismChemicalHandler<C, S, ?>) handler).getChemicalTank(0, side) != tank) return NATIVE;
        long remaining = ((Tank<S>) preview).aco$remainingAfterLivePreview(offered,
                side == null ? AutomationType.INTERNAL : AutomationType.EXTERNAL);
        return offered.getAmount() - remaining;
    }

    private record Access(Class<?> facade, Class<?> key, MethodHandle handlers, MethodHandle form,
            MethodHandle withAmount, MethodHandle constructor) {}

    private static final class AppMek {
        private static final Access ACCESS = find();

        private static Access find() {
            if (!OptionalAddonMixinContracts.matchesClass("appmek", FACADE.replace('.', '/') + ".class",
                    "ec09e0f68195bc25c2429c5913a3be5efce61463904af61dd02c9ee77b97ddaa")
                    || !OptionalAddonMixinContracts.matchesClass("appmek", KEY.replace('.', '/') + ".class",
                            "3889d044b7aad373cb28b1698dabae5e663a9c76daf4dc71f2aef8c15a6a8e24")
                    || !OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/config/Actionable.class",
                            "0b667df0d20f2f4532a6702b75556e5fe793ddd309e87d71b52794bf0e71fdec")
                    || !unchanged(FACADE) || !unchanged(KEY) || !unchanged("appeng.api.config.Actionable")
                    || !matches(Action.class.getName(), "8e7be031f865eea414cce3913d512d00489b1750606a5a218d5d8feb2803a248")
                    || !unchanged(Action.class.getName())) return null;
            try {
                var loader = MekanismChemicalAdmission.class.getClassLoader();
                var facade = Class.forName(FACADE, false, loader);
                var key = Class.forName(KEY, false, loader);
                var access = MethodHandles.publicLookup();
                return new Access(facade, key, access.findVirtual(facade, "handlers", MethodType.methodType(IChemicalHandler[].class))
                        .asType(MethodType.methodType(IChemicalHandler[].class, MEStorage.class)),
                        access.findVirtual(key, "getForm", MethodType.methodType(byte.class))
                                .asType(MethodType.methodType(byte.class, AEKey.class)),
                        access.findVirtual(key, "withAmount", MethodType.methodType(ChemicalStack.class, long.class))
                                .asType(MethodType.methodType(ChemicalStack.class, AEKey.class, long.class)),
                        access.findConstructor(facade, MethodType.methodType(void.class, IChemicalHandler[].class,
                                boolean.class, Runnable.class)).asType(MethodType.methodType(MEStorage.class,
                                        IChemicalHandler[].class, boolean.class, Runnable.class)));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static final class ProxyOwner {
        private static final boolean NATIVE_PARENT = unchanged("mekanism.common.capabilities.proxy.ProxyHandler");
        private static final ClassValue<Boolean> VERIFIED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                return NATIVE_PARENT && switch (type.getName()) {
                    case PROXY + "$ProxyGasHandler" -> pinnedNative(type, "13ac0563cd18d83e5e30935eada7e1dd54a7ea9e837f26f5aaf00698ea1b34a6");
                    case PROXY + "$ProxyInfusionHandler" -> pinnedNative(type, "24043b0312457e07e69be970fd623be0a26cf0bf3b9161433f3832c60480685f");
                    default -> false;
                };
            }
        };
    }

    private static final class DynamicOwner {
        private static final String IMEK = "mekanism.api.chemical.IMekanismChemicalHandler";
        private static final String SUPER = "mekanism.common.capabilities.DynamicHandler";
        private static final boolean VERIFIED =
                ScopedTransformOwners.matchesSingleWovenMixin(DYNAMIC, ACO + "MekanismChemicalAdmissionPermissionMixin")
                && matches(SUPER, "e4ff446f9b53a45bd2c15ce522462c420a6fe048091529e34a964fc4dfb446d7")
                && unchanged(SUPER)
                && matches(IMEK, "f98dbaebd7b012d358e1a22632edab1df20cd35ab9b1027b6835d309774fd6ae")
                && unchanged(IMEK);
    }

    private static final class TankOwner {
        private static final String BUILDER = "mekanism.api.chemical.ChemicalTankBuilder";
        private static final boolean VERIFIED =
                ScopedTransformOwners.matchesSingleWovenMixin(TANK, ACO + "MekanismChemicalTankPreviewMixin")
                && matches("mekanism.api.chemical.IChemicalTank", "e2fecd8cacdae4418c19ae0909065cff9e20a83d71bd73f61861dafc307904ee")
                && unchanged("mekanism.api.chemical.IChemicalTank");
        private static final ClassValue<Boolean> TYPES = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                return switch (type.getName()) {
                    case BUILDER + "$BasicGasTank" -> pinnedNative(type, "fec2bfca96a776d021ff0b0985a1717c4b9932efb55a590a2bcb09cd6c0638fa");
                    case BUILDER + "$BasicInfusionTank" -> pinnedNative(type, "1a77908cc74a4bc519743aaa05162f091f412fef1f48ffb1079267a1fd73f875");
                    default -> false;
                };
            }
        };
    }

    private static final class DirectTankOwner {
        private static final ClassValue<Boolean> TYPES = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod("insert", ChemicalStack.class, Action.class, AutomationType.class)
                            .getDeclaringClass() == BasicChemicalTank.class;
                } catch (NoSuchMethodException | RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
    }

    private static boolean pinnedNative(Class<?> type, String digest) {
        return matches(type.getName(), digest) && unchanged(type.getName());
    }

    private static boolean unchanged(String name) {
        return ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of());
    }

    private static boolean matches(String name, String hash) {
        return OptionalAddonMixinContracts.matchesClass("mekanism", name.replace('.', '/') + ".class", hash);
    }
}
