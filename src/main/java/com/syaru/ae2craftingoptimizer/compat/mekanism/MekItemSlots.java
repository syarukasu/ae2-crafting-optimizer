package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import com.google.common.primitives.Ints;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.inventory.IMekanismInventory;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import mekanism.common.inventory.slot.BasicInventorySlot;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * The item slots a face of a Mekanism machine shows. Mekanism's handler finds the face's slots anew for every slot it is
 * asked about, and a slot looks for a recipe of the item before it looks whether it is full. Here the slots are found once
 * for each insert and a full slot, or one with another item, is passed over first; a slot with room is asked as Mekanism
 * asks it. A slot whose class takes items in its own way takes them so.
 */
final class MekItemSlots implements ItemSlots {
    private static final Set<String> SLOT = Set.of("insertItem", "isItemValid", "isItemValidForInsertion", "setStackSize",
            "getCount", "isEmpty", "getStack");
    private static final Set<String> INVENTORY = Set.of("insertItem", "getInventorySlot", "getSlots");
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return BasicInventorySlot.class.isAssignableFrom(type) && !Foreign.SLOT && declaredBy(type, BasicInventorySlot.class, SLOT);
        }
    };
    private static final ClassValue<Boolean> MEKANISMS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return !Foreign.WAY && sidedByMekanism(type);
        }
    };
    private final TileEntityMekanism tile;
    private final Direction face;
    private final IItemHandler handler;
    private final ProxySlots proxy;

    private MekItemSlots(TileEntityMekanism tile, Direction face, IItemHandler handler, ProxySlots proxy) {
        this.tile = tile;
        this.face = face;
        this.handler = handler;
        this.proxy = proxy;
    }

    /** The slots {@code face} of {@code tile} shows through Mekanism's own handler, or null. */
    static ItemSlots of(TileEntityMekanism tile, Direction face) {
        LazyOptional<IItemHandler> items = MEKANISMS.get(tile.getClass())
                ? tile.getCapability(ForgeCapabilities.ITEM_HANDLER, face) : LazyOptional.empty();
        return items.isPresent() ? of(tile, face, items.orElseThrow(IllegalStateException::new)) : null;
    }

    private static ItemSlots of(TileEntityMekanism tile, Direction face, IItemHandler handler) {
        return handler.getClass() == ProxyItemHandler.class && handler instanceof ProxySlots proxy
                && proxy.aco$inventory() == tile && proxy.aco$side() == face ? new MekItemSlots(tile, face, handler, proxy)
                : null;
    }

    @Override
    public long insert(AEItemKey what, long amount, Actionable mode) {
        int asked = Ints.saturatedCast(amount);
        if (asked <= 0 || proxy.aco$closed()) {
            return 0L;
        }
        ItemStack kind = what.getReadOnlyStack();
        ItemStack offer = null;
        int left = asked;
        List<IInventorySlot> slots = tile.getInventorySlots(face);
        int count = slots.size();
        for (int i = 0; i < count && left > 0; i++) {
            IInventorySlot slot = slots.get(i);
            if (!PLAIN.get(slot.getClass()) || free(slot, kind) > 0) {
                offer = offer(offer, what, left);
                left -= into(slot, offer, mode);
            }
        }
        return asked - left;
    }

    private static ItemStack offer(ItemStack last, AEItemKey what, int amount) {
        if (last == null) {
            return what.toStack(amount);
        }
        last.setCount(amount);
        return last;
    }

    private static int into(IInventorySlot slot, ItemStack offer, Actionable mode) {
        return PLAIN.get(slot.getClass()) ? take((BasicInventorySlot) slot, offer, mode)
                : offer.getCount() - slot.insertItem(offer, action(mode), AutomationType.EXTERNAL).getCount();
    }

    /** How much more the slot holds of {@code kind} by what is in it; 0 or less where it has no room or another item. */
    private static int free(IInventorySlot slot, ItemStack kind) {
        int free = slot.getLimit(kind) - slot.getCount();
        return free > 0 && !slot.isEmpty() && !ItemHandlerHelper.canItemStacksStack(slot.getStack(), kind) ? 0 : free;
    }

    /** {@code BasicInventorySlot.insertItem} into a slot with room: what it takes of {@code offer}. */
    private static int take(BasicInventorySlot slot, ItemStack offer, Actionable mode) {
        if (!slot.isItemValidForInsertion(offer, AutomationType.EXTERNAL)) {
            return 0;
        }
        int took = Math.min(offer.getCount(), slot.getLimit(offer) - slot.getCount());
        if (mode == Actionable.MODULATE && took > 0) {
            if (slot.isEmpty()) {
                return offer.getCount() - slot.insertItem(offer, Action.EXECUTE, AutomationType.EXTERNAL).getCount();
            }
            slot.setStackSize(slot.getCount() + took, Action.EXECUTE);
        }
        return took;
    }

    @Override
    public long room(AEItemKey what) {
        if (proxy.aco$closed()) {
            return 0L;
        }
        ItemStack kind = what.getReadOnlyStack();
        long room = 0L;
        List<IInventorySlot> slots = tile.getInventorySlots(face);
        int count = slots.size();
        for (int i = 0; i < count; i++) {
            IInventorySlot slot = slots.get(i);
            room += PLAIN.get(slot.getClass()) ? Math.max(0, free(slot, kind)) : Integer.MAX_VALUE;
        }
        return room;
    }

    private static Action action(Actionable mode) {
        return mode == Actionable.MODULATE ? Action.EXECUTE : Action.SIMULATE;
    }

    @Override
    public int getSlots() {
        return tile.getInventorySlots(face).size();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return tile.getInventorySlots(face).get(slot).getStack();
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        IInventorySlot into = tile.getInventorySlots(face).get(slot);
        if (stack.isEmpty() || proxy.aco$closed()) {
            return stack;
        }
        if (!PLAIN.get(into.getClass())) {
            return into.insertItem(stack, simulate ? Action.SIMULATE : Action.EXECUTE, AutomationType.EXTERNAL);
        }
        int took = free(into, stack) <= 0 ? 0
                : take((BasicInventorySlot) into, stack, simulate ? Actionable.SIMULATE : Actionable.MODULATE);
        return took <= 0 ? stack : stack.copyWithCount(stack.getCount() - took);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return handler.extractItem(slot, amount, simulate);
    }

    @Override
    public int getSlotLimit(int slot) {
        return tile.getInventorySlots(face).get(slot).getLimit(ItemStack.EMPTY);
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return tile.getInventorySlots(face).get(slot).isItemValid(stack);
    }

    /** Whether the handler's calls for a side go the way Mekanism's interface has them. */
    private static boolean sidedByMekanism(Class<?> type) {
        for (var method : type.getMethods()) {
            Class<?>[] takes = method.getParameterTypes();
            boolean sided = Arrays.asList(takes).contains(Direction.class) && INVENTORY.contains(method.getName());
            if (sided && !method.isBridge() && method.getDeclaringClass() != IMekanismInventory.class) {
                return false;
            }
        }
        return true;
    }

    /** Whether every method of {@code names} that {@code type} runs is the one {@code owner} declares. */
    private static boolean declaredBy(Class<?> type, Class<?> owner, Set<String> names) {
        for (var method : type.getMethods()) {
            if (names.contains(method.getName()) && !method.isBridge() && method.getDeclaringClass() != owner) {
                return false;
            }
        }
        return true;
    }

    /** Hooks of mods nobody read on the way of an item into a slot; read once, after every mod's mixins were applied. */
    private static final class Foreign {
        static final boolean SLOT = ForeignMixins.slotsVetoed(BasicInventorySlot.class.getName());
        static final boolean WAY = ForeignMixins.methodsVetoed(ProxyItemHandler.class.getName(), Set.of("insertItem", "getSlots"))
                || ForeignMixins.methodsVetoed(IMekanismInventory.class.getName(), INVENTORY);

        private Foreign() {
        }
    }
}
