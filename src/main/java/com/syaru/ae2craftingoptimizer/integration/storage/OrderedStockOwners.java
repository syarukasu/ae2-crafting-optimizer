package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;

public final class OrderedStockOwners {
    private OrderedStockOwners() {}
    private static final String BASE = "io.github.projectet.ae2things.storage.DISKCellInventory", CHILD = "io.github.lapis256.ae2_mega_things.storage.AE2MTDISKCellInventory", SINGLE = "gripe._90.megacells.integration.appmek.item.RadioactiveCellInventory";
    private static final String ACO_MIXIN_PACKAGE = "com.syaru.ae2craftingoptimizer.mixin.";
    private static final String MERGED = "org.spongepowered.asm.mixin.transformer.meta.MixinMerged";
    // certify(Class<?>) is caller-supplied and must enforce all preconditions. Cached results are not rechecked after later instrumentation.
    private static final ClassValue<Boolean> READ_OWNERS = new ClassValue<>() {
        protected Boolean computeValue(Class<?> type) {
            return certify(type);
        }
    };
    public static boolean knownSmallOwner(Class<?> type) { return READ_OWNERS.get(type); }
    private static boolean certify(Class<?> t) {
      try {
        if (t == null || t.getClassLoader() != MEStorage.class.getClassLoader()) return false;
        String n = t.getName();
        boolean family = n.equals(BASE) || n.equals(CHILD);
        if (!family && !n.equals(SINGLE)) return false;
        String owner = family ? BASE : SINGLE;
        if (!(declaration(t, "getAvailableStacks", appeng.api.stacks.KeyCounter.class) != null && declaration(t, "getAvailableStacks", appeng.api.stacks.KeyCounter.class).getName().equals(owner))) return false;
        if (family && !(declaration(t, "getCellItems") != null && declaration(t, "getCellItems").getName().equals(BASE))) return false;
        return appliedOwners(t);
      } catch (LinkageError | RuntimeException x) {
        return false;
      }
    }
    static Class<?> declaration(Class<?> t, String name, Class<?>... parameters) {
        for (Class<?> c = t; c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Method m = c.getDeclaredMethod(name, parameters);
                int f = m.getModifiers();
                // A bridge does not reliably identify the real declarer, so fail closed.
                if (m.isBridge() || java.lang.reflect.Modifier.isStatic(f)) return null;
                return java.lang.reflect.Modifier.isPublic(f) || java.lang.reflect.Modifier.isProtected(f) ? c : null;
            } catch (NoSuchMethodException ignored) {
                // Continue with the superclass.
            }
        }
        return null;
    }
    /* Preconditions, checked independently: source JAR class hashes checked at bootstrap and pinned read methods.
     * Checks only runtime-visible method annotations. Annotations with missing classes may be silently omitted, and unannotated additions pass unnoticed.
     * Cannot attest bytecode, including arbitrary later instrumentation. */
    static boolean knownMethodOwners(Class<?> type, java.util.Set<String> allowed, String required, String provenanceAnnotation) {
        if (type == null || allowed == null || provenanceAnnotation == null) return false;
        try {
            boolean seen = false;
            for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                for (java.lang.annotation.Annotation annotation : method.getDeclaredAnnotations()) {
                    if (!annotation.annotationType().getName().equals(provenanceAnnotation)) continue;
                    Object owner = annotation.annotationType().getMethod("mixin").invoke(annotation);
                    if (!(owner instanceof String name)) return false;
                    String id = name.startsWith(ACO_MIXIN_PACKAGE) ? "aco:" + name.substring(ACO_MIXIN_PACKAGE.length()) : name;
                    if (!allowed.contains(id)) return false;
                    if (required != null && required.equals(id)) seen = true;
                }
            }
            return required == null || seen;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return false;
        }
    }
    private static final ClassValue<Boolean> NATIVE_READS = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (type.getClassLoader() != MEStorage.class.getClassLoader()) return false;
            return switch (type.getName()) {
                case "appeng.me.cells.BasicCellInventory" -> {
                    var owners = Set.of("ae2_crafting_optimizer.mixins.json:BasicCellInventoryCountsMixin");
                    if (!OptionalAddonMixinContracts.matchesClass("ae2", "appeng/me/cells/BasicCellInventory.class",
                            "f45f7bfaf66e375f57edea2c23221aca79d3a377f6031726f56ea18f4a6a3c5a")) yield false;
                    if (ScopedTransformOwners.matchesPhysical(type.getName(), owners, owners)) yield true;
                    // The pinned InsaneAE mixin only adjusts counters and limits of IHugeCellItem.
                    yield OptionalAddonMixinContracts.matchesClass("insaneae",
                            "jp/main/taikun/insaneae/mixin/BasicCellInventoryMixin.class",
                            "4e5f6c842b0c11c263f272ab6878b254ff87906ed5f1a93692bd11dec25f9eb1")
                            && ScopedTransformOwners.matchesPhysical(type.getName(), owners, Set.of(
                                    "ae2_crafting_optimizer.mixins.json:BasicCellInventoryCountsMixin",
                                    "insaneae.mixins.json:BasicCellInventoryMixin"));
                }
                case "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory" -> knownMethodOwners(type, java.util.Set.of("aco:ExtendedAePlusBigIntegerCellConsistencyMixin", "aco:ExtendedAePlusBigIntegerCellListingMixin", "aco:ExtendedAePlusBigIntegerCellInventoryAccessor"), "aco:ExtendedAePlusBigIntegerCellListingMixin", MERGED);
                case "appeng.me.storage.CompositeStorage" -> knownMethodOwners(type, java.util.Set.of("aco:CompositeStoragePublicationMixin", "aco:ReceiptCompositeMixin"), "aco:CompositeStoragePublicationMixin", MERGED);
                default -> false;
            };
        }
    };
    public static boolean nativeRead(Class<?> type) { return NATIVE_READS.get(type); }

    private static final class SortOwners {
        static final boolean PINNED = inspect();
        private static boolean inspect() {
            try {
                var loader = MEStorage.class.getClassLoader();
                for (String type : new String[]{"appeng.api.stacks.FuzzySearch", "appeng.api.stacks.FuzzySearch$KeyComparator",
                        "appeng.api.stacks.VariantCounter$FuzzyVariantMap", "appeng.api.stacks.AEItemKey", "appeng.api.stacks.AEKey2LongMap$AVLTreeMap"}) {
                    Class<?> owner = Class.forName(type, false, loader);
                    if (owner.getClassLoader() != loader || !knownMethodOwners(owner, java.util.Set.of(), null, MERGED)) return false;
                }
                return true;
            } catch (ClassNotFoundException | RuntimeException | LinkageError unsupported) { return false; }
        }
    }
    static boolean confirmedSort() { return SortOwners.PINNED; }

    private static boolean appliedOwners(Class<?> type) {
        if (type.getName().equals(CHILD)) {
            return type.getSuperclass() != null && type.getSuperclass().getName().equals(BASE)
                    && knownSmallOwner(type.getSuperclass()) && knownMethodOwners(type, java.util.Set.of(), null, MERGED);
        }
        if (type.getName().equals(BASE)) return knownMethodOwners(type, java.util.Set.of("aco:DiskCellMixin", "io.github.lapis256.ae2_mega_things.mixin.MixinDISKCellInventory"), "aco:DiskCellMixin", MERGED);
        return type.getName().equals(SINGLE) && knownMethodOwners(type, java.util.Set.of("aco:RadioactiveStockMixin"), "aco:RadioactiveStockMixin", MERGED);
    }
}
