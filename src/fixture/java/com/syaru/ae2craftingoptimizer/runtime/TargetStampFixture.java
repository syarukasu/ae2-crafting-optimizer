package com.syaru.ae2craftingoptimizer.runtime;

import java.lang.reflect.Field;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Regression of a live-server defect: one Mekanism or GTCEu machine changing sides expired every cached
 * push-target verdict of the server. Now a side change at P1 expires the stamps of P1 only: P2 in the same
 * level and P1 in another level stay valid; a read registers nothing; a machine being loaded (no level) bumps
 * nothing; the server stopping forgets every generation.
 */
public final class TargetStampFixture {
    private static final BlockPos P1 = new BlockPos(16, 64, -32);
    private static final BlockPos P2 = new BlockPos(17, 64, -32);

    private TargetStampFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        Level overworld = level();
        Level nether = level();
        TargetStamp.clear();
        TargetStamp p1 = TargetStamp.detached(overworld, P1);
        TargetStamp p2 = TargetStamp.detached(overworld, P2);
        TargetStamp otherLevel = TargetStamp.detached(nether, P1);
        check(TargetStamp.positions(overworld) == 0 && TargetStamp.positions(nether) == 0, "taking registers nothing");
        TargetStamp.bump(overworld, P1);
        check(!p1.current(overworld), "P1's own side change expires P1");
        check(p2.current(overworld), "P1's side change leaves P2 valid");
        check(otherLevel.current(nether), "P1's side change leaves the same position of another level valid");
        TargetStamp again = TargetStamp.detached(overworld, P1);
        check(again.current(overworld), "a stamp taken after the change is valid");
        TargetStamp.bump(overworld, P1);
        check(!again.current(overworld) && p2.current(overworld), "each change of P1 expires P1 again, P2 never");
        TargetStamp.bump(null, P2);
        TargetStamp.bump(overworld, null);
        check(p2.current(overworld) && TargetStamp.positions(overworld) == 1,
                "a machine being loaded (no level) changes nothing");
        TargetStamp.clear();
        check(TargetStamp.positions(overworld) == 0, "the server stopping forgets every generation");
        System.out.println("Target stamp fixture passed (a side change at P1 expires P1 only: P2 and other levels "
                + "stay valid; reads register nothing; cleared on stop)");
    }

    /** A server level without its world (only its identity and side are read). */
    private static Level level() throws ReflectiveOperationException {
        Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return (Level) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, ServerLevel.class);
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
