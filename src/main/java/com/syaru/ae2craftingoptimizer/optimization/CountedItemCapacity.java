package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** One admission only. Simulation never writes to the real receiver. */
public final class CountedItemCapacity {
    private CountedItemCapacity() {}

    public static long limit(IItemHandler handler, Map<AEKey, BigInteger> inputs, long offered) {
        if (handler == null) return -1;
        if (offered <= 0) return 0;
        int slots = handler.getSlots();
        AEItemKey[] original = new AEItemKey[slots];
        int[] storedCounts = new int[slots];
        long[] roomBySlot = new long[slots];
        Arrays.fill(roomBySlot, -1L);
        boolean[] alreadyCandidate = new boolean[slots];
        boolean sharedSlots = false;
        for (int slot = 0; slot < slots; slot++) {
            ItemStack stored = handler.getStackInSlot(slot);
            original[slot] = AEItemKey.of(stored);
            storedCounts[slot] = stored.getCount();
        }
        AEItemKey[] keys = new AEItemKey[inputs.size()];
        long[] amounts = new long[keys.length];
        SlotOrder[] orders = new SlotOrder[keys.length];
        long high = offered;
        int k = 0;
        for (var entry : inputs.entrySet()) {
            if (!(entry.getKey() instanceof AEItemKey key) || entry.getValue().signum() <= 0) return -1;
            keys[k] = key;
            BigInteger rawAmount = entry.getValue();
            long perExecution = rawAmount.bitLength() <= 63 ? rawAmount.longValue() : 0L;
            amounts[k] = perExecution;
            long keyTotalSpace = 0L;
            long[] candidates = new long[slots];
            int candidateCount = 0;
            for (int slot = 0; slot < slots; slot++) {
                if (original[slot] != null && !original[slot].equals(key)) continue;
                long room = roomBySlot[slot];
                if (room < 0L) {
                    room = Math.max(0L, (long) handler.getSlotLimit(slot) - storedCounts[slot]);
                    roomBySlot[slot] = room;
                }
                int request = (int) Math.min(Integer.MAX_VALUE, room);
                if (request == 0) continue;
                ItemStack remainder = handler.insertItem(slot, key.toStack(request), true);
                if (!remainder.isEmpty() && !key.equals(AEItemKey.of(remainder))) return -1;
                long accepted = (long) request - remainder.getCount();
                if (accepted < 0 || accepted > request) return -1;
                if (accepted == 0) continue;
                // AE2's external item facade always visits slots in increasing index order.
                candidates[candidateCount++] = ((long) slot << 32) | accepted;
                sharedSlots |= alreadyCandidate[slot];
                alreadyCandidate[slot] = true;
                // Both slot count and each simulated acceptance are bounded by int.
                keyTotalSpace += accepted;
            }
            orders[k] = new SlotOrder(candidates, candidateCount);
            if (perExecution <= 0L) {
                high = 0L;
            } else {
                high = Math.min(high, keyTotalSpace / perExecution);
            }
            k++;
        }
        // With disjoint accepting slots, no material can consume another's measured room.
        if (high <= 0L || !sharedSlots) return high;
        AEItemKey[] reserved = new AEItemKey[slots];
        long[] used = new long[slots];
        int[] reservationEpochs = new int[slots];
        int epoch = 1;
        if (fits(keys, amounts, orders, reserved, used, reservationEpochs, epoch, high)) {
            return high;
        }
        high--;
        long low = 0;
        while (low < high) {
            long middle = low + (high - low) / 2 + 1;
            if (fits(keys, amounts, orders, reserved, used, reservationEpochs, ++epoch, middle)) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    private static boolean fits(AEItemKey[] keys, long[] amounts, SlotOrder[] orders,
            AEItemKey[] reserved, long[] used, int[] reservationEpochs, int epoch, long count) {
        for (int k = 0; k < keys.length; k++) {
            // The search bound is no greater than total slot space divided by this amount.
            long wanted = amounts[k] * count;
            // Use the same order as real dispatch, including earlier empty slots.
            var order = orders[k];
            for (int i = 0; i < order.size() && wanted > 0; i++) {
                long candidate = order.candidate(i);
                int slot = (int) (candidate >>> 32);
                boolean seen = reservationEpochs[slot] == epoch;
                if (seen && !reserved[slot].equals(keys[k])) continue;
                long alreadyUsed = seen ? used[slot] : 0;
                long capacity = candidate & 0xFFFF_FFFFL;
                long take = Math.min(wanted, Math.max(0, capacity - alreadyUsed));
                if (take > 0) {
                    reserved[slot] = keys[k];
                    used[slot] = alreadyUsed + take;
                    reservationEpochs[slot] = epoch;
                    wanted -= take;
                }
            }
            if (wanted != 0) return false;
        }
        return true;
    }

    private record SlotOrder(long[] slots, int size) {
        long candidate(int position) {
            return slots[position];
        }
    }
}
