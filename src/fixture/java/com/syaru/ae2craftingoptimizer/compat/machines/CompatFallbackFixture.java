package com.syaru.ae2craftingoptimizer.compat.machines;

import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.trait.RecipeHandlerList;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekOutputs;
import com.syaru.ae2craftingoptimizer.compat.shape.ClassShape;
import com.syaru.ae2craftingoptimizer.compat.shape.CompatOptions;
import com.syaru.ae2craftingoptimizer.compat.shape.Need;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * 3.0.1 item 6: the optional-mod fast paths fall back at once and stay cheap when they do not apply.
 * <ul>
 *   <li>A GT handler list with a capability other than item, fluid and EU is GT's own for good: the first
 *       look answers {@code VANILLA}, and every later call returns it without touching the handler map (no
 *       key comparison on top of GT's own answer).</li>
 *   <li>Mekanism's side-output view is opt-in ({@code MekOutputsMixin=true}), answers only Mekanism's own
 *       {@code ConfigInfo} with a known facing, and refreshes its type view only when the slots change.</li>
 *   <li>A structural compat check names a lambda by its owner method ({@code lambda$run$*}): it does not depend
 *       on javac's lambda numbering or order, and still sees a lambda body change.</li>
 * </ul>
 */
public final class CompatFallbackFixture {
    private static final String HOST = "demo/Host";

    private CompatFallbackFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        markBootstrapped();
        gtForeignCapability();
        mekanismOptIn();
        mekanismGuards();
        lambdaNumbering();
        System.out.println("Compat fallback fixture passed (GT foreign capability: one look, then vanilla with 0 map"
                + " reads over 100000 calls; Mekanism outputs opt-in and guarded; structure checks free of lambda numbers)");
    }

    private static void gtForeignCapability() {
        check(GtCapabilities.inspect(new Object[] {new Object()}).vanilla(), "foreign capability falls back");
        check(GtCapabilities.inspect(new Object[] {null}).vanilla(), "a null capability falls back");
        check(!GtCapabilities.inspect(new Object[] {new Object()}).supported(), "fallback leaves GT's answer");
        Counting live = new Counting();
        live.put(new Object(), Boolean.TRUE);
        GtCapabilities first = GtCapabilities.refresh(RecipeHandlerList.class, (Map) live, null);
        check(first.vanilla() && !first.supported(), "first look at a mixed list falls back at once");
        live.reads = 0;
        GtCapabilities choice = first;
        for (int i = 0; i < 100_000; i++) {
            choice = GtCapabilities.refresh(RecipeHandlerList.class, (Map) live, choice);
        }
        check(choice == first && live.reads == 0, "no second scan of the handler map: " + live.reads + " reads");
        check(RecipeCapability.class.isAssignableFrom(RecipeCapability.class), "GT classes on the fixture path");
    }

    private static void mekanismOptIn() throws Exception {
        Path config = Files.createTempFile("aco-compat-optin", ".properties");
        try {
            Map<String, String> mods = Map.of("mekanism", "10.4.16");
            CompatOptions plain = CompatOptions.read(config, mods);
            check(!plain.disabled("MekOutputsMixin").isEmpty(), "side outputs off by default");
            check(plain.disabled("MekSlotsMixin").isEmpty(), "other Mekanism features stay on");
            Files.writeString(config, "MekOutputsMixin=true\n");
            check(CompatOptions.read(config, mods).disabled("MekOutputsMixin").isEmpty(), "turned on by name");
            Files.writeString(config, "MekOutputsMixin=true\nmekanism=false\n");
            check(!CompatOptions.read(config, mods).disabled("MekOutputsMixin").isEmpty(), "the mod switch wins");
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void mekanismGuards() {
        check(!MekOutputs.answers(ConfigInfo.class, ConfigInfo.class, DataType.OUTPUT, null), "no facing: Mekanism");
        check(!MekOutputs.answers(Object.class, ConfigInfo.class, DataType.OUTPUT, Direction.NORTH), "subclass");
        check(!MekOutputs.answers(ConfigInfo.class, ConfigInfo.class, null, Direction.NORTH), "no type");
        check(MekOutputs.answers(ConfigInfo.class, ConfigInfo.class, DataType.OUTPUT, Direction.NORTH), "answered");
        Map<DataType, ISlotInfo> slots = new EnumMap<>(DataType.class);
        MekOutputs view = MekOutputs.refresh(null, slots);
        check(MekOutputs.refresh(view, slots) == view, "unchanged slots keep the view");
        slots.put(DataType.OUTPUT, null);
        check(MekOutputs.refresh(view, slots) != view, "a new data type refreshes the view");
    }

    private static void lambdaNumbering() {
        ClassShape shape = new ClassShape(HOST).method("run", "()V")
                .any("answers 9", Need.number(9))
                .method("lambda$run$*", "()I", Need.opcode(Opcodes.IRETURN));
        check(shape.problem(lookup(host(new int[] {0, 1}, new int[] {7, 9}, false))).isEmpty(), "javac numbering A");
        check(shape.problem(lookup(host(new int[] {5, 2}, new int[] {7, 9}, true))).isEmpty(),
                "renumbered and moved lambdas still match");
        check(!shape.problem(lookup(host(new int[] {0, 1}, new int[] {7, 8}, false))).isEmpty(),
                "a changed lambda body is seen");
        ClassShape numbered = new ClassShape(HOST).method("lambda$run$1", "()I");
        check(numbered.problem(lookup(host(new int[] {0, 1}, new int[] {7, 9}, false))).isEmpty()
                != numbered.problem(lookup(host(new int[] {5, 2}, new int[] {7, 9}, true))).isEmpty(),
                "an explicit lambda number would have depended on javac");
    }

    /** As {@code FixtureSupport.markBootstrapped}: Mekanism's side-config enums reach vanilla registries. */
    private static void markBootstrapped() throws ReflectiveOperationException {
        java.lang.reflect.Field flag = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
        flag.setAccessible(true);
        flag.setBoolean(null, true);
        Class.forName("net.minecraft.core.registries.BuiltInRegistries");
    }

    private static java.util.function.Function<String, java.io.InputStream> lookup(byte[] code) {
        return name -> (HOST + ".class").equals(name) ? new ByteArrayInputStream(code) : null;
    }

    /** {@code run} makes two lambdas, numbered {@code numbers}, returning {@code values}; bodies first or last. */
    private static byte[] host(int[] numbers, int[] values, boolean bodiesFirst) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HOST, null, "java/lang/Object", null);
        if (bodiesFirst) {
            bodies(writer, numbers, values);
        }
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
        run.visitCode();
        for (int number : numbers) {
            run.visitInvokeDynamicInsn("getAsInt", "()Ljava/util/function/IntSupplier;", metafactory(),
                    Type.getType("()I"), new Handle(Opcodes.H_INVOKESTATIC, HOST, "lambda$run$" + number, "()I", false),
                    Type.getType("()I"));
            run.visitInsn(Opcodes.POP);
        }
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(1, 1);
        run.visitEnd();
        if (!bodiesFirst) {
            bodies(writer, numbers, values);
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void bodies(ClassWriter writer, int[] numbers, int[] values) {
        Map<Integer, Integer> byNumber = new HashMap<>();
        for (int i = 0; i < numbers.length; i++) {
            byNumber.put(numbers[i], values[i]);
        }
        byNumber.keySet().stream().sorted().forEach(number -> {
            MethodVisitor body = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    "lambda$run$" + number, "()I", null, null);
            body.visitCode();
            body.visitIntInsn(Opcodes.BIPUSH, byNumber.get(number));
            body.visitInsn(Opcodes.IRETURN);
            body.visitMaxs(1, 0);
            body.visitEnd();
        });
    }

    private static Handle metafactory() {
        return new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
    }

    /** A handler map that counts every read GtCapabilities could make of it. */
    private static final class Counting extends HashMap<Object, Object> {
        private static final long serialVersionUID = 1L;
        private int reads;

        @Override
        public int size() {
            reads++;
            return super.size();
        }

        @Override
        public boolean containsKey(Object key) {
            reads++;
            return super.containsKey(key);
        }

        @Override
        public java.util.Set<Object> keySet() {
            reads++;
            return super.keySet();
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
