package com.syaru.ae2craftingoptimizer.integration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mekanism.common.recipe.lookup.cache.InputRecipeCache;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Restricts compiled recipe rows to the pinned, closed Mekanism table and actual runtime transforms. */
public final class FactoryMaterialOwners {
    private FactoryMaterialOwners() {}
    private static final String CACHE = "mekanism/common/recipe/lookup/cache/";
    private static final String BASE = CACHE+"type/BaseInputCache", ABSTRACT = CACHE+"AbstractInputRecipeCache",
            SINGLE = CACHE+"SingleInputRecipeCache", LEAF = CACHE+"InputRecipeCache$SingleItem";
    private static final String DOUBLE = CACHE+"DoubleInputRecipeCache", ITEM_CHEMICAL = CACHE+"InputRecipeCache$ItemChemical";
    private static final String MIXIN = "com/syaru/ae2craftingoptimizer/mixin/";
    private static final String RECIPE = "Lmekanism/api/recipes/MekanismRecipe;", O = "Ljava/lang/Object;",
            LEVEL = "Lnet/minecraft/world/level/Level;", PRED = "Ljava/util/function/Predicate;",
            TABLE = "L"+CACHE+"type/IInputCache;", CI = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String WRITE = "FactoryRegularMaterialWriteMixin", TYPE = "FactorySingleMaterialMixin",
            SELECT = "FactorySingleRecipeMixin";
    private static final Map<String, Map<String,List<String>>> CALLERS = Map.of(
            BASE, Map.of(
                    "clear()V", List.of(MIXIN+WRITE+"#aco$clearRegular("+CI+")V"),
                    "addInputCache("+O+RECIPE+")V", List.of(MIXIN+WRITE+"#aco$beginRegular("+O+RECIPE+CI+")V",
                            MIXIN+WRITE+"#aco$regularPublished(Ljava/util/Set;"+O+O+RECIPE+")Z",
                            MIXIN+WRITE+"#aco$endRegular("+O+RECIPE+CI+")V")),
            ABSTRACT, Map.of("containsInput("+LEVEL+O+"Ljava/util/function/Function;"+TABLE+"Ljava/util/Set;)Z",
                    List.of(MIXIN+TYPE+"#aco$registeredFactoryInput("+TABLE+O+")Z")),
            SINGLE, Map.of("findTypeBasedRecipe("+LEVEL+O+PRED+")"+RECIPE,
                    List.of(MIXIN+SELECT+"#aco$orderedFactoryRecipes("+TABLE+O+PRED+")"+RECIPE)));
    private static volatile int observed;
    private static volatile boolean confirmed;
    private static volatile long nextRetry;

    public static synchronized void observe(ClassNode node, String fullMixin, boolean pinnedAndOnly) {
        if (node == null || node.name == null || fullMixin == null) return;
        int bit = switch(node.name) { case BASE -> 1; case ABSTRACT -> 2; case SINGLE -> 4; default -> 0; };
        if (bit == 0) return;
        String own = switch(bit) { case 1 -> WRITE; case 2 -> TYPE; default -> SELECT; };
        if (!(MIXIN+own).equals(fullMixin.replace('.','/'))) return;
        boolean closed = pinnedAndOnly && (bit != 1 || closesCanonicalMap(node));
        OrderedMethodWitness.observe(node, fullMixin, closed, CALLERS.get(node.name));
        observed = closed ? observed | bit : -1;
        if (!closed) confirmed = false;
    }
    public static boolean ready() {
        if (observed != 7) return false;
        if (confirmed) return true;
        long now = System.nanoTime();
        if (nextRetry != 0 && now - nextRetry < 0) return false;
        return check(now);
    }

    public static boolean hasItemChemicalOwners() {
        return OptionalAddonMixinContracts.matchesClass("mekanism", DOUBLE + ".class",
                    "a91e5d9cb734e70086ab496263cd0e559ab5d216f531a5d9fce03b7f4a8138cc")
                && OptionalAddonMixinContracts.matchesClass("mekanism", ITEM_CHEMICAL + ".class",
                    "cf241b7f7581e156815a98d4706f5b35033799360ba4a018079e5745b4546d62");
    }

    public static boolean itemChemicalReady(Object receiver) {
        return receiver.getClass() == InputRecipeCache.ItemChemical.class && ready() && ItemChemical.VERIFIED;
    }

    private static final class ItemChemical {
        private static final boolean VERIFIED = hasItemChemicalOwners() && only(DOUBLE, "FactoryItemChemicalRecipeMixin")
                && ScopedTransformOwners.matchesPhysical(ITEM_CHEMICAL, Set.of(), Set.of());
    }

    private static synchronized boolean check(long now) {
        if (observed != 7 || confirmed) return observed == 7 && confirmed;
        if (nextRetry != 0 && now - nextRetry < 0) return false;
        // Early load can lack an activity record; throttle only the optional proof, never native processing.
        nextRetry = now + 1_000_000_000L;
        confirmed = only(BASE,WRITE) && only(ABSTRACT,TYPE) && only(SINGLE,SELECT)
                && ScopedTransformOwners.matchesPhysical(LEAF,Set.of(),Set.of());
        return confirmed;
    }
    private static boolean only(String owner, String mixin) {
        Set<String> expected = Set.of("ae2_crafting_optimizer.mixins.json:"+mixin);
        return ScopedTransformOwners.matchesPhysical(owner, expected, expected);
    }

    static boolean closesCanonicalMap(ClassNode n) {
        int required = Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL;
        if (!BASE.equals(n.name) || n.fields.stream().filter(f->"inputCache".equals(f.name)).count()!=1
                || n.fields.stream().noneMatch(f->"inputCache".equals(f.name) && "Ljava/util/Map;".equals(f.desc)
                    && (f.access & (required|Opcodes.ACC_STATIC))==required)) return false;
        Map<String,Integer> remaining = new HashMap<>();
        for (String s:List.of("<init>()V", "clear()V", "contains("+O+")Z", "contains("+O+PRED+")Z",
                "findFirstRecipe("+O+PRED+")"+RECIPE, "addInputCache("+O+RECIPE+")V",
                "aco$hasCanonicalOrdinaryTable()Z", "aco$lookupOrdinaryItem(Lnet/minecraft/world/item/Item;)Z",
                "aco$findOrdinaryRecipe(Lnet/minecraft/world/item/Item;"+PRED+")"+RECIPE)) remaining.put(s,1);
        int nativeRegistrations = 0;
        for (var method:n.methods) {
            String sig=method.name+method.desc;
            for (var insn:method.instructions) {
                if (insn instanceof FieldInsnNode f && BASE.equals(f.owner) && f.name.equals("inputCache")) {
                    if (remaining.remove(sig)==null || !f.desc.equals("Ljava/util/Map;")
                            || f.getOpcode()!=(method.name.equals("<init>")?Opcodes.PUTFIELD:Opcodes.GETFIELD)) return false;
                } else if (insn instanceof MethodInsnNode c && c.owner.equals("java/util/Set")
                        && Set.of("add","clear","remove","retainAll","removeAll","addAll","removeIf").contains(c.name)) {
                    if (!(c.name.equals("add") && (method.name.equals("aco$regularPublished") || method.name.endsWith("$aco$regularPublished"))
                            && method.desc.equals("(Ljava/util/Set;"+O+O+RECIPE+")Z"))) return false;
                    nativeRegistrations++;
                }
            }
        }
        return remaining.isEmpty() && nativeRegistrations==1;
    }
}
