package com.syaru.ae2craftingoptimizer.compat.biggerstacks;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.target.LongSlots;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * What ACO asks Bigger Stacks Long ({@link LongStackSlots}), beside the mod's two methods by their names and types: the
 * slot's limit less all that is in it; and every way it does not answer (the mod not there, Bigger Stacks itself, another
 * build, a slot it does not know, an exception) leaves the handler's own answer.
 */
public final class LongStackSlotsFixture {
    private static final String STORAGE = "portb.biggerstacks.longstack.LongStorage";
    private static final String STACKS = "portb.biggerstacks.longstack.LongStacks";
    /** What the mod's {@code LongStorage.limit} answers; null: it throws. */
    private static Long limit;
    private static long total;
    private static int asked;

    private LongStackSlotsFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        IItemHandler handler = new ItemStackHandler(3);
        ItemStack offer = new ItemStack(Items.STONE, Integer.MAX_VALUE);
        check(!LongStackSlots.present() && new LongStackSlots().room(handler, 1, offer) == LongSlots.UNKNOWN,
                "without the mod");

        Mod mod = new Mod("limit");
        LongSlots slots = mod.slots();
        check(mod.present(), "with the mod");
        answers(Long.MAX_VALUE, 0L, slots, handler, offer, Long.MAX_VALUE);
        answers(Long.MAX_VALUE, 3_000_000_000L, slots, handler, offer, Long.MAX_VALUE - 3_000_000_000L);
        answers(1L << 40, (1L << 40) + 5L, slots, handler, offer, 0L);
        answers(-1L, 0L, slots, handler, offer, LongSlots.UNKNOWN);
        answers(null, 0L, slots, handler, offer, LongSlots.UNKNOWN);
        answers(1L << 40, 7L, slots, handler, offer, (1L << 40) - 7L);

        LongSlots other = new Mod("capacity").slots();
        int before = asked;
        check(other.room(handler, 1, offer) == LongSlots.UNKNOWN && other.room(handler, 1, offer) == LongSlots.UNKNOWN
                && asked == before, "another build of the mod");
        System.out.println("Long stack slots fixture passed (limit less content; absent, unknown, throwing, other build)");
    }

    private static void answers(Long limitNow, long totalNow, LongSlots slots, IItemHandler handler, ItemStack offer,
            long expected) {
        limit = limitNow;
        total = totalNow;
        long room = slots.room(handler, 1, offer);
        check(room == expected, "limit " + limitNow + ", in it " + totalNow + ": " + room);
    }

    /** What the mod's classes below call. */
    public static long limit(IItemHandler handler, int slot, ItemStack stack) {
        asked++;
        check(slot == 1 && stack.getCount() == Integer.MAX_VALUE, "slot 1 for the offer");
        if (limit == null) {
            throw new IllegalStateException("a rule of the mod failed");
        }
        return limit;
    }

    /** What the mod's classes below call. */
    public static long total(ItemStack stack) {
        return total;
    }

    /** The adapter beside the mod: its classes with their methods, the first one named {@code method}. */
    private static final class Mod extends ClassLoader {
        private static final String ADAPTER = LongStackSlots.class.getName();
        private static final String OWNER = LongStackSlotsFixture.class.getName().replace('.', '/');
        private final String method;

        Mod(String method) {
            super(LongStackSlotsFixture.class.getClassLoader());
            this.method = method;
        }

        LongSlots slots() throws ReflectiveOperationException {
            return (LongSlots) loadClass(ADAPTER).getConstructor().newInstance();
        }

        boolean present() throws ReflectiveOperationException {
            Method present = loadClass(ADAPTER).getDeclaredMethod("present");
            present.setAccessible(true);
            return (Boolean) present.invoke(null);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.equals(ADAPTER) && !name.equals(STORAGE) && !name.equals(STACKS)) {
                return super.loadClass(name, resolve);
            }
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            byte[] code = switch (name.substring(name.lastIndexOf('.') + 1)) {
                case "LongStorage" -> calls(name, method, "limit",
                        "(Lnet/minecraftforge/items/IItemHandler;ILnet/minecraft/world/item/ItemStack;)J",
                        Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ALOAD);
                case "LongStacks" -> calls(name, "total", "total", "(Lnet/minecraft/world/item/ItemStack;)J", Opcodes.ALOAD);
                default -> adapter();
            };
            return defineClass(name, code, 0, code.length);
        }

        private static byte[] adapter() throws ClassNotFoundException {
            try (InputStream in = LongStackSlots.class.getResourceAsStream("LongStackSlots.class")) {
                return in.readAllBytes();
            } catch (IOException unreadable) {
                throw new ClassNotFoundException(ADAPTER, unreadable);
            }
        }

        /** A class whose static method {@code name} hands its arguments on to the fixture's {@code target}. */
        private static byte[] calls(String type, String name, String target, String desc, int... loads) {
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, type.replace('.', '/'), null, "java/lang/Object",
                    null);
            MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
            method.visitCode();
            for (int i = 0; i < loads.length; i++) {
                method.visitVarInsn(loads[i], i);
            }
            method.visitMethodInsn(Opcodes.INVOKESTATIC, OWNER, target, desc, false);
            method.visitInsn(Opcodes.LRETURN);
            method.visitMaxs(0, 0);
            method.visitEnd();
            writer.visitEnd();
            return writer.toByteArray();
        }
    }
}