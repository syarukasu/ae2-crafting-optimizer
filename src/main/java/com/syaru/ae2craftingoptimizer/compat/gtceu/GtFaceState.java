package com.syaru.ae2craftingoptimizer.compat.gtceu;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.cover.CoverBehavior;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.common.cover.ConveyorCover;
import com.gregtechceu.gtceu.common.cover.FluidFilterCover;
import com.gregtechceu.gtceu.common.cover.ItemFilterCover;
import com.gregtechceu.gtceu.common.cover.PumpCover;
import com.gregtechceu.gtceu.common.cover.ShutterCover;
import com.gregtechceu.gtceu.common.machine.storage.QuantumChestMachine;
import com.gregtechceu.gtceu.common.machine.storage.QuantumTankMachine;
import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A face of a GTCEu machine: what {@code MetaMachine.getItemHandlerCap} and {@code getFluidHandlerCap} build its handlers
 * from. Those are the traits that show themselves there, whether the face is the machine's output side that takes nothing in,
 * and the cover on it with its filter and mode. They wrap the machine's own slots and tanks, so handlers built of the same
 * are the same.
 */
public final class GtFaceState implements SideState {
    /** Machines that make their handlers of this; a chest and a tank show none at their front. */
    private static final Set<Class<?>> MACHINE = Set.of(MetaMachine.class, QuantumChestMachine.class, QuantumTankMachine.class);
    /** Covers whose handlers read all else they go by when something is put in. */
    private static final Set<Class<?>> COVERS = Set.of(CoverBehavior.class, ConveyorCover.class, PumpCover.class,
            ItemFilterCover.class, FluidFilterCover.class, ShutterCover.class);
    private static final ClassValue<Boolean> MACHINES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return handlersOf(MACHINE, type, "getItemHandlerCap") && handlersOf(MACHINE, type, "getFluidHandlerCap");
        }
    };
    private static final ClassValue<Boolean> KNOWN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return handlersOf(COVERS, type, "getItemHandlerCap") && handlersOf(COVERS, type, "getFluidHandlerCap");
        }
    };
    private final MetaMachine machine;
    private final Direction face;
    private final GtCover cover;
    private final GtTraits traits;
    private final GtRooms rooms;
    private final Changes changes;

    private GtFaceState(MetaMachine machine, Direction face, GtCover cover) {
        this.machine = machine;
        this.face = face;
        this.cover = cover;
        this.traits = new GtTraits(machine, face);
        this.rooms = new GtRooms(machine, face);
        this.changes = GtContents.of(machine);
    }

    @Override
    public Changes changes() {
        return changes;
    }

    @Override
    public long room(AEKey what) {
        if (what instanceof AEItemKey item) {
            return rooms.room(item);
        }
        return what instanceof AEFluidKey fluid ? rooms.room(fluid) : Long.MAX_VALUE;
    }

    @Override
    public boolean seated(AEKey what) {
        return what instanceof AEFluidKey fluid && rooms.seated(fluid);
    }

    /** The class whose method {@code name} a {@code type} runs; null without one. */
    static Class<?> owner(Class<?> type, String name) {
        for (var method : type.getMethods()) {
            if (method.getName().equals(name) && !method.isBridge()) {
                return method.getDeclaringClass();
            }
        }
        return null;
    }

    @Override
    public ItemSlots slots() {
        return rooms.slots();
    }

    public static SideState of(BlockEntity block, Direction face) {
        if (!(block instanceof MetaMachineBlockEntity holder)) {
            return null;
        }
        MetaMachine machine = holder.getMetaMachine();
        CoverBehavior cover = machine.getCoverContainer().getCoverAtSide(face);
        boolean known = MACHINES.get(machine.getClass()) && (cover == null || KNOWN.get(cover.getClass()));
        return known ? new GtFaceState(machine, face, GtCover.of(machine, face, cover)) : null;
    }

    @Override
    public boolean same() {
        return cover.stands(machine, face) && traits.stand(machine, face);
    }

    /** Slots and tanks are traits of their own. */
    @Override
    public boolean typesApart() {
        return true;
    }

    private static boolean handlersOf(Set<Class<?>> owners, Class<?> type, String name) {
        for (Class<?> known : owners) {
            if (declares(type, name, known)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the method {@code name} that {@code type} runs is the one {@code owner} declares. */
    private static boolean declares(Class<?> type, String name, Class<?> owner) {
        for (var method : type.getMethods()) {
            if (method.getName().equals(name) && !method.isBridge() && method.getDeclaringClass() != owner) {
                return false;
            }
        }
        return true;
    }
}
