package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.me.helpers.InterestManager;
import appeng.me.helpers.StackWatcher;
import java.io.IOException;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Proves that every recipient of a published delta leaves the native refresh readable. */
public final class StorageWatcherSparseProof {
    private static final boolean ENABLED = Boolean.getBoolean("aco.measure.sparseStorageWatchers");
    private static final ClassLoader AE2_LOADER = StackWatcher.class.getClassLoader();
    private static final String MONITOR = "appeng.parts.reporting.AbstractMonitorPart";
    private static final String EMITTER = "appeng.parts.automation.StorageLevelEmitterPart";
    private static final String REQUESTER = "com.almostreliable.merequester.requester.";
    private static final RecipientProof UNKNOWN = (host, key, amount) -> false;
    private static final ClassValue<RecipientProof> RECIPIENTS = new ClassValue<>() {
        @Override
        protected RecipientProof computeValue(Class<?> type) {
            try {
                return switch (type.getName()) {
                    case MONITOR + "$1" -> monitor(type);
                    case REQUESTER + "StorageManager" -> requester(type);
                    default -> UNKNOWN;
                };
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return UNKNOWN;
            }
        }
    };
    private static final ClassValue<Optional<Field>> EMITTER_OWNER = new ClassValue<>() {
        @Override
        protected Optional<Field> computeValue(Class<?> type) {
            if (!type.getName().equals(EMITTER + "$1") || type.getClassLoader() != AE2_LOADER
                    || !matches(AE2_LOADER, Map.of(
                            EMITTER, "ce3fb61fb5a621ae8d5f6297288fb390ef03555af8529fc0228c50bab4ee859f",
                            EMITTER + "$1", "3490ea4627b07c4f6fe1aa90361e08658162c6f6e2d9c817acc0ba5559ec9e3f"))) {
                return Optional.empty();
            }
            try {
                var field = accessibleField(type, "this$0");
                return field.getType().getName().equals(EMITTER) ? Optional.of(field) : Optional.empty();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return Optional.empty();
            }
        }
    };

    private StorageWatcherSparseProof() {}

    public static boolean canNotify(InterestManager<?> interests, List<StorageBusNetworkTotals.Amount> changes) {
        for (var entry : changes) {
            if (!canNotify(interests, entry.key(), entry.amount())) return false;
        }
        return true;
    }

    public static boolean canNotify(InterestManager<?> interests, AEKey key, long amount) {
        return canVisit(interests, key, amount, false);
    }

    public static boolean canVisitWithContinuation(InterestManager<?> interests, AEKey key, long amount) {
        return canVisit(interests, key, amount, true);
    }

    public static boolean canVisitReceiverWithContinuation(Object host, AEKey key, long amount) {
        try {
            return canCallHost(host, key, amount, true);
        } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean canVisit(InterestManager<?> interests, AEKey key, long amount, boolean allowEmitter) {
        if (interests.getClass() != InterestManager.class) return false;
        var all = interests.getAllStacksWatchers();
        boolean keyed = interests.containsKey(key);
        if (!keyed && all.isEmpty()) return true;
        return (ENABLED || allowEmitter) && NativeWatchers.PINNED && canCall(all, key, amount, allowEmitter)
                && (!keyed || canCall(interests.get(key), key, amount, allowEmitter));
    }

    private static boolean canCall(Collection<?> watchers, AEKey key, long amount, boolean allowEmitter) {
        try {
            for (Object value : watchers) {
                if (value == null || value.getClass() != StackWatcher.class) return false;
                Object host = ((StackWatcher<?>) value).getHost();
                if (!canCallHost(host, key, amount, allowEmitter)) return false;
            }
            return true;
        } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) {
            // The real callback or its exception belongs to the original dispatch.
            return false;
        }
    }

    private static boolean canCallHost(Object host, AEKey key, long amount, boolean allowEmitter)
            throws IllegalAccessException {
        return host != null && ((allowEmitter && isLevelEmitter(host))
                || (ENABLED && RECIPIENTS.get(host.getClass()).canCall(host, key, amount)));
    }

    private static boolean isLevelEmitter(Object recipient) throws IllegalAccessException {
        var field = EMITTER_OWNER.get(recipient.getClass()).orElse(null);
        if (field == null) return false;
        var owner = field.get(recipient);
        return owner != null && owner.getClass() == field.getType();
    }

    private static RecipientProof monitor(Class<?> type) throws ReflectiveOperationException {
        if (type.getClassLoader() != AE2_LOADER || !NativeWatchers.STOCK_MONITOR) return UNKNOWN;
        Field owner = accessibleField(type, "this$0");
        Class<?> monitorClass = owner.getType();
        if (!monitorClass.getName().equals(MONITOR)) return UNKNOWN;
        Field configured = accessibleField(monitorClass, "configuredItem");
        Field text = accessibleField(monitorClass, "lastHumanReadableText");
        return (recipient, key, amount) -> {
            if (key.getClass() != AEItemKey.class || amount <= 0) return false;
            Object monitor = owner.get(recipient);
            // The original callback writes the amount. Identical text keeps it in that
            // callback: markForUpdate can call into the world and is not safe here.
            return monitor != null && (!key.equals(configured.get(monitor))
                    || key.formatAmount(amount, AmountFormat.SLOT).equals(text.get(monitor)));
        };
    }

    private static RecipientProof requester(Class<?> type) throws ReflectiveOperationException {
        if (!matches(type.getClassLoader(), Map.of(
                REQUESTER + "StorageManager", "7eda29d94a0bc15a445085ad8d9a9671cb9c24ca3475ccfb176e53886ab9fa57",
                REQUESTER + "StorageManager$Storage", "cd02b3254e10db6cdf1f19bc86b90943b6cb1c8409475e67b5a2385ccce5ea49",
                REQUESTER + "RequesterBlockEntity", "d138cb969e971eb9227ce5252ca3058d54284b9c5abb1e30362f9531badb252b",
                REQUESTER + "Requests", "9bdd444eb24884c1076fbc948c595960e5d6d2922ca0756cc640b1a7fcbe14d7",
                REQUESTER + "Requests$Request", "8b061ce3101e4efe14e18cc3fd79db4774f494f9adf504746091ceb5d0ba5ab5"))) {
            return UNKNOWN;
        }
        Field owner = accessibleField(type, "host");
        Class<?> requesterClass = owner.getType();
        if (!requesterClass.getName().equals(REQUESTER + "RequesterBlockEntity")) return UNKNOWN;
        Field requests = accessibleField(requesterClass, "requests");
        Class<?> requestsClass = requests.getType();
        if (!requestsClass.getName().equals(REQUESTER + "Requests")) return UNKNOWN;
        return (recipient, key, amount) -> {
            Object requester = owner.get(recipient);
            if (requester == null || requester.getClass() != requesterClass) return false;
            Object current = requests.get(requester);
            return current != null && current.getClass() == requestsClass;
        };
    }

    private static Field accessibleField(Class<?> declaringClass, String name) throws ReflectiveOperationException {
        Field field = declaringClass.getDeclaredField(name);
        if (!field.trySetAccessible()) throw new IllegalAccessException(name);
        return field;
    }

    private static boolean matches(ClassLoader loader, Map<String, String> classes) {
        if (loader == null) return false;
        try {
            var sha256 = MessageDigest.getInstance("SHA-256");
            for (var entry : classes.entrySet()) {
                try (var resource = loader.getResourceAsStream(entry.getKey().replace('.', '/') + ".class")) {
                    if (resource == null || !HexFormat.of().formatHex(sha256.digest(resource.readAllBytes()))
                            .equals(entry.getValue())) return false;
                }
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    @FunctionalInterface
    private interface RecipientProof {
        boolean canCall(Object host, AEKey key, long amount) throws IllegalAccessException;
    }

    private static final class NativeWatchers {
        private static final boolean PINNED = matches(AE2_LOADER, Map.of(
                "appeng.me.service.StorageService", "b45c1a905dc209ce7b786555f6b22397e746fd0957f364cb7598460a0461a3a7",
                "appeng.me.helpers.InterestManager", "c1032d8fe2446055b2158969224f1b32a9b7309e4e46101f6553b0a53e1fa440",
                "appeng.me.helpers.StackWatcher", "8bf5fe70564608e7f63c4f3c4d572542fb1e7a5650f32a14eedf824cb7afe93e",
                "appeng.api.stacks.AEItemKey", "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1",
                "appeng.api.stacks.AEFluidKey", "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b",
                "appeng.api.stacks.GenericStack", "e0e320d9b046c67fa7582c60b27ab6b99738ba82f0f5974dd3068e9eb20f9145"));
        private static final boolean STOCK_MONITOR = PINNED && matches(AE2_LOADER, Map.of(
                MONITOR, "9151be5dd68383a3bdf7d6d6eee1628f92e4668e5fba6f61655095295a43a718",
                MONITOR + "$1", "b7fc88e17e2f40c428d7f6a79f48aaa5bb8651db705f7abc7e1fcd5294b41188",
                "appeng.api.stacks.AEKey", "d92a48b5d62fc5edf3fba3593e32bb86b8a653aa5d404375d622518e5de727f6",
                "appeng.api.stacks.AEKeyType", "a142a8700cd73e92dcbdd73d967a152366c5573d095b974bc6013721ba1e284b",
                "appeng.api.stacks.AEKeyType$1", "8c4b0ac9f52184f6626f9138e8a393a370d7a8904ac2201e9cfbb84eaaf2fcb6",
                "appeng.api.stacks.AEItemKeys", "c775d6b42d005068dd04db250d54e2eee6ddf1bd4af01a3d0642d4551c916610",
                "appeng.api.stacks.AmountFormat", "3727c54c3e3058b8091e8828398fe8b5824fd6ba86fbf103b811eee0261d4985",
                "appeng.util.ReadableNumberConverter", "fbeac54b6eb455f302e4d07fea6870031bd526b8d109494670c9877dd80a1e0d"));
    }
}
