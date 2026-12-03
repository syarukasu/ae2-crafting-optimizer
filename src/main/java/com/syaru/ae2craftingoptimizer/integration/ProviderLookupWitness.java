package com.syaru.ae2craftingoptimizer.integration;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Pins the complete woven bodies used to certify native provider absence. */
public final class ProviderLookupWitness {
    public static final String CACHE = "appeng.util.BlockApiCache";
    public static final String FORGE = "appeng.parts.automation.ForgeExternalStorageStrategy";
    public static final String CHEMICAL = "me.ramidzkh.mekae2.ae2.stack.MekanismExternalStorageStrategy";
    public static final String ENERGY = "com.glodblock.github.appflux.common.me.strategy.FEExternalStorageStrategy";
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    private static final String PARALLEL = "ae2machines.mixins.json:NativeParallelStorageMixin";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final Set<String> GENERATED = Set.of("machines$nativeStorage", "aco$reuseProvenAbsentTarget",
            "aco$reuseMappedAbsentTarget", "aco$probeChemicalReceiver", "aco$findLiveChemicalForm", "aco$findLiveEnergy");

    private record Pin(String mixin, String digest, String alternateDigest) {}

    private static final Map<String, Pin> PINS = Map.of(
            CACHE, new Pin("ProviderBlockApiLookupMixin", "253bae711947d7ab9785576939ba48035433d63f3c5601ee012c14bb89ad9e6c",
                    "4b75be3ac6ca2d100684fcf1befd8480d60100885591dc63c5a0a7f66b05d527"),
            FORGE, new Pin("ForgeExternalStrategyCacheAccessor", "4a8d25560076e990fa85c69c165ae1b05594b29376b54254b42ca0642f278f65", ""),
            CHEMICAL, new Pin("AppMekProviderLookupMixin", "e26641997333a2a63c7c31b83d234738fff2138136f614a4b59d44a467bc7869", ""),
            ENERGY, new Pin("AppliedFluxProviderLookupMixin", "ec3ae34e4762eaddb1839887e0de23f15621b25bcbc3c6e0a9fb4e92e1cfbde1", ""));
    private static final Map<String, String> OBSERVED = new ConcurrentHashMap<>();

    private ProviderLookupWitness() {}

    public static void observe(ClassNode target, String mixin) {
        String name = target.name.replace('/', '.');
        var pin = PINS.get(name);
        if (pin == null || !pin.mixin().equals(mixin)) return;
        String shape;
        try {
            shape = digest(target);
        } catch (RuntimeException | LinkageError unavailable) {
            shape = "";
        }
        OBSERVED.merge(name, shape, (earlier, later) -> earlier.equals(later) ? earlier : "");
        if (Boolean.getBoolean("aco.measure.providerTransferTrace")) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Provider lookup witness {} {}", name, shape);
        }
    }

    public static boolean verified(String name) {
        var pin = PINS.get(name);
        String observed = OBSERVED.get(name);
        if (pin == null || observed == null || observed.isEmpty()) return false;
        boolean parallel = name.equals(CACHE) && observed.equals(pin.alternateDigest());
        if (!parallel && !observed.equals(pin.digest())) return false;
        if (parallel && !OptionalAddonMixinContracts.matchesClass("ae2machines",
                "com/syaru/ae2machines/mixin/NativeParallelStorageMixin.class",
                "95957df871f567fb8a55fed985f68d127053272b65e97732a63a2b0971b4e213")) return false;
        var owners = parallel ? Set.of(ACO + pin.mixin(), PARALLEL) : Set.of(ACO + pin.mixin());
        boolean proven = ScopedTransformOwners.matchesWovenDefinition(name, owners);
        if (Boolean.getBoolean("aco.measure.providerTransferTrace")) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Provider lookup definition {} verified={}", name, proven);
        }
        return proven;
    }

    public static String digest(ClassNode target) {
        var copy = new ClassNode();
        target.accept(copy);
        var aliases = new HashMap<String, String>();
        for (var method : copy.methods) {
            var merged = merged(method);
            if (merged == null) continue;
            for (int i = 0; i < merged.values.size(); i += 2) {
                if ("sessionId".equals(merged.values.get(i))) merged.values.set(i + 1, "");
            }
            int first = method.name.indexOf('$');
            int second = first < 0 ? -1 : method.name.indexOf('$', first + 1);
            if (second < 0 || !GENERATED.contains(method.name.substring(second + 1))) continue;
            String kind = method.name.substring(0, first);
            if (!kind.equals("handler") && !kind.equals("redirect")) continue;
            String stable = kind + "$witness$" + method.name.substring(second + 1);
            if (aliases.containsValue(stable)) return "";
            aliases.put(method.name + method.desc, stable);
        }
        // Method order and source metadata vary with the Mixin environment. Bodies and linkage stay in the digest.
        copy.methods.sort(java.util.Comparator.comparing(m -> aliases.getOrDefault(m.name + m.desc, m.name) + m.desc));
        var bytes = new ClassWriter(0);
        var stableWriter = new ClassVisitor(Opcodes.ASM9, bytes) {
            @Override public void visitSource(String source, String debug) {}

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
                    @Override public void visitFrame(int type, int locals, Object[] local, int size, Object[] stack) {}
                    @Override public void visitLineNumber(int line, Label start) {}
                    @Override public void visitLocalVariable(String name, String desc, String sig, Label start, Label end, int index) {}
                    @Override public void visitMaxs(int stack, int locals) { super.visitMaxs(0, 0); }
                };
            }
        };
        copy.accept(new ClassRemapper(stableWriter, new Remapper() {
            @Override public String mapMethodName(String owner, String name, String descriptor) {
                return owner.equals(copy.name) ? aliases.getOrDefault(name + descriptor, name) : name;
            }
        }));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (NoSuchAlgorithmException unavailable) {
            return "";
        }
    }

    private static AnnotationNode merged(MethodNode method) {
        if (method.visibleAnnotations != null) {
            for (var annotation : method.visibleAnnotations) if (MERGED.equals(annotation.desc)) return annotation;
        }
        if (method.invisibleAnnotations != null) {
            for (var annotation : method.invisibleAnnotations) if (MERGED.equals(annotation.desc)) return annotation;
        }
        return null;
    }
}
