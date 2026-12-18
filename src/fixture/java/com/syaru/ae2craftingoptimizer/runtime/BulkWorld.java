package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;

/**
 * Stand-ins for bulk push fixtures: a provider's targets with room per key (dedicated slots) or per key
 * type (keys of a type share the space, as items in one inventory), and a pattern provider that is a
 * {@link BulkPort} and whose own {@code pushPattern} follows AE2's {@code PatternProviderLogic}: the send
 * list must be empty, targets are tried in round robin, blocking skips a target holding pattern inputs,
 * every key must be taken in part, the remainder joins the send list, and a lock mode locks after a push.
 */
final class BulkWorld {
    static final long INFINITE = Long.MAX_VALUE / 4;
    private static final Direction[] SIDES = Direction.values();

    private BulkWorld() {
    }

    /** One target: room per key or per key type; counts its simulated and real insertions. */
    static final class Target implements PatternProviderTarget, TankView {
        final boolean shared;
        final Object2LongOpenHashMap<Object> room = new Object2LongOpenHashMap<>();
        final Object2LongOpenHashMap<AEKey> held = new Object2LongOpenHashMap<>();
        long simulates;
        long modulates;

        Target(boolean shared) {
            this.shared = shared;
        }

        Target room(Object slot, long amount) {
            room.put(slot, amount);
            return this;
        }

        Object slot(AEKey key) {
            return shared ? key.getType() : key;
        }

        Target copy() {
            Target copy = new Target(shared);
            copy.room.putAll(room);
            copy.held.putAll(held);
            return copy;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            Object slot = slot(what);
            long fit = Math.max(0L, Math.min(amount, room.getLong(slot)));
            if (mode == Actionable.SIMULATE) {
                simulates++;
            } else {
                modulates++;
                room.addTo(slot, -fit);
                held.addTo(what, fit);
            }
            return fit;
        }

        /** Room per key: each key's own tank, no empty tank. */
        @Override
        public int tanks() {
            return shared ? 0 : room.size();
        }

        @Override
        public AEKey held(int tank) {
            return (AEKey) room.keySet().toArray()[tank];
        }

        @Override
        public long space(int tank) {
            return room.getLong(held(tank));
        }

        @Override
        public boolean accepts(int tank, AEKey key) {
            return false;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            for (AEKey key : inputs) {
                if (held.getLong(key) > 0) {
                    return true;
                }
            }
            return false;
        }
    }

    /** A pattern provider: a bulk port, and AE2's own push for everything a bulk push may not stand for. */
    static final class Port implements BulkPort, ICraftingProvider {
        final List<Target> targets = new ArrayList<>();
        final Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
        final BulkTargets cache = new BulkTargets();
        boolean bulk = true;
        boolean blocking;
        boolean lockAfterPush;
        boolean locked;
        int rotation;
        int resolutions;
        int bulkPushes;
        int patternPushes;
        Direction sendDirection;

        Port add(Target target) {
            targets.add(target);
            return this;
        }

        Port copy() {
            Port copy = new Port();
            for (Target target : targets) {
                copy.targets.add(target.copy());
            }
            copy.sendList.putAll(sendList);
            copy.bulk = bulk;
            copy.blocking = blocking;
            copy.lockAfterPush = lockAfterPush;
            copy.rotation = rotation;
            return copy;
        }

        long held(AEKey key) {
            long sum = sendList.getLong(key);
            for (Target target : targets) {
                sum += target.held.getLong(key);
            }
            return sum;
        }

        long inserts() {
            long sum = 0;
            for (Target target : targets) {
                sum += target.simulates + target.modulates;
            }
            return sum;
        }

        /** A target with room per key reports one tank per key, as a machine whose every tank holds its key. */
        private TankView view(Direction side) {
            for (int i = 0; i < targets.size(); i++) {
                if (SIDES[i] == side && !targets.get(i).shared) {
                    return targets.get(i);
                }
            }
            return null;
        }

        @Override
        public boolean aco$bulkReady(IPatternDetails details, long tick) {
            return bulk && !blocking && !lockAfterPush && !locked && sendList.isEmpty();
        }

        @Override
        public BulkTargets aco$bulkTargets(long tick) {
            if (!cache.resolvedAt(tick)) {
                resolutions++;
                cache.begin(tick);
                for (int i = 0; i < targets.size(); i++) {
                    cache.add(SIDES[i], targets.get(i));
                }
                cache.tanks((side, face) -> view(side));
            }
            return cache;
        }

        @Override
        public int aco$bulkRotation() {
            return rotation;
        }

        @Override
        public boolean aco$bulkBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public void aco$bulkQueue(AEKey what, long amount, Direction side) {
            sendList.addTo(what, amount);
            sendDirection = side;
        }

        @Override
        public void aco$bulkPushed(Direction side, int advance) {
            bulkPushes++;
            sendDirection = side;
            rotation += advance;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean isBusy() {
            return !sendList.isEmpty();
        }

        /** {@code PatternProviderLogic.pushPattern}, as compiled in AE2 15.4. */
        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            patternPushes++;
            if (!sendList.isEmpty() || locked || targets.isEmpty()) {
                return false;
            }
            Set<AEKey> keys = keys(inputs);
            int count = targets.size();
            int start = Math.floorMod(rotation, count);
            for (int i = 0; i < count; i++) {
                int index = (start + i) % count;
                Target target = targets.get(index);
                if (!(blocking && target.containsPatternInput(keys)) && acceptsAll(target, inputs)) {
                    pushInto(target, SIDES[index], inputs);
                    rotation = start + i + 1;
                    locked = lockAfterPush;
                    return true;
                }
            }
            return false;
        }

        private static Set<AEKey> keys(KeyCounter[] inputs) {
            Set<AEKey> keys = new java.util.HashSet<>();
            for (KeyCounter slot : inputs) {
                keys.addAll(slot.keySet());
            }
            return keys;
        }

        private static boolean acceptsAll(Target target, KeyCounter[] inputs) {
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    if (target.insert(row.getKey(), row.getLongValue(), Actionable.SIMULATE) == 0) {
                        return false;
                    }
                }
            }
            return true;
        }

        private void pushInto(Target target, Direction side, KeyCounter[] inputs) {
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    long inserted = target.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
                    if (inserted < row.getLongValue()) {
                        sendList.addTo(row.getKey(), row.getLongValue() - inserted);
                    }
                }
            }
            sendDirection = side;
        }
    }
}
