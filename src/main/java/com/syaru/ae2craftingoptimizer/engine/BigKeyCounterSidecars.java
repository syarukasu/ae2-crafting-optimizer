package com.syaru.ae2craftingoptimizer.engine;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityStockOwnerMap;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.api.contract.ExactCountLimits;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * AE2のlong {@link KeyCounter}へ対応する、正確なBigInteger在庫Snapshot。
 *
 * <p>AE2と未対応アドオンへは飽和済みKeyCounterを渡し、ACOの計画だけがこの正本を読む。
 * KeyCounterの寿命を延ばさないよう、関連付けにはIdentity弱参照を使用する。</p>
 */
public final class BigKeyCounterSidecars {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final ExactCountLimits EXACT_COUNT_LIMITS = ExactCountLimits.defaults();
    private static final ReferenceQueue<KeyCounter> COLLECTED_COUNTERS =
            new ReferenceQueue<>();
    private static final Map<IdentityWeakReference, Snapshot> SIDECARS =
            new HashMap<>();

    private BigKeyCounterSidecars() {
    }

    /** ストレージ一基分の正確値を、ネットワーク全体のSnapshotへ加算する。 */
    public static void merge(KeyCounter target, Snapshot contribution) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(contribution, "contribution");
        synchronized (SIDECARS) {
            removeCollectedCounters();
            IdentityWeakReference lookup = new IdentityWeakReference(target);
            Snapshot current = SIDECARS.get(lookup);
            // 初回だけ、呼出側が既に入れていたlong在庫を正確値の初期値として取り込む。
            if (current == null) {
                current = fromFacade(target);
            }

            Accumulator merged = new Accumulator(current);
            merged.add(contribution);
            SIDECARS.put(
                    new IdentityWeakReference(target, COLLECTED_COUNTERS),
                    merged.snapshot());
        }
    }

    /** AE2が作った別KeyCounterへ、画面上で有効なキーだけ正確値を引き継ぐ。 */
    public static void copyVisible(KeyCounter source, KeyCounter target) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Snapshot sourceSnapshot = snapshot(source).orElse(null);
        // 元Snapshotが存在しない場合はlong値だけが正本なので、追加情報を作らない。
        if (sourceSnapshot == null) {
            return;
        }

        // Issue #93: KeyCounter検索とJDK MapN反復を同じC2ループへ融合させない。
        Set<AEKey> visibleKeys = capturePositiveKeys(target);
        var sourceKeys = sourceSnapshot.amounts().keySet();
        // The snapshot is immutable. Its implicit exact-key view already has the order the copy would produce.
        if (sourceSnapshot.complete() && sourceSnapshot.exactKeys() == sourceKeys
                && visibleKeys.size() >= sourceKeys.size() && visibleKeys.containsAll(sourceKeys)) {
            put(target, sourceSnapshot);
            return;
        }
        put(target, retainVisibleAmounts(sourceSnapshot, visibleKeys));
    }

    /** AE2のlong Facadeから、現在正量として見えているキーだけを独立Snapshotへ取り出す。 */
    private static Set<AEKey> capturePositiveKeys(KeyCounter target) {
        Set<AEKey> visibleKeys = new LinkedHashSet<>();
        // 可変KeyCounterの走査をBigInteger Mapの走査から分離し、二種類の実装を同時に触らない。
        for (var entry : target) {
            // 0以下はAE2側で在庫として見えていないため、Sidecarにも伝播しない。
            if (entry.getLongValue() <= 0L) {
                continue;
            }
            visibleKeys.add(entry.getKey());
        }
        return Collections.unmodifiableSet(visibleKeys);
    }

    /** 不変source Snapshotから、AE2のlong Facadeに残ったキーだけを抽出する。 */
    private static Snapshot retainVisibleAmounts(
            Snapshot sourceSnapshot,
            Set<AEKey> visibleKeys) {
        Map<AEKey, BigInteger> visible = new LinkedHashMap<>();
        Set<AEKey> exactVisible = sourceSnapshot.complete() ? null : new LinkedHashSet<>();
        // 可視キーSnapshotに存在する正確値だけを伝播し、AE2が除外したキーを復活させない。
        for (Map.Entry<AEKey, BigInteger> entry : sourceSnapshot.amounts().entrySet()) {
            AEKey key = entry.getKey();
            // targetに存在しないキーは、BigInteger側だけで再追加しない。
            if (!visibleKeys.contains(key)) {
                continue;
            }
            visible.put(key, entry.getValue());
            // sourceで値が証明済みのキーだけ、コピー先でもexactとして扱う。
            if (exactVisible != null && sourceSnapshot.isExact(key)) {
                exactVisible.add(key);
            }
        }
        return new Snapshot(visible, sourceSnapshot.complete(), exactVisible == null ? visible.keySet() : exactVisible,
                sourceSnapshot.allKeysListed());
    }

    /** long FacadeとBigInteger Sidecarを一つの独立したKeyCounterへ複製する。 */
    public static KeyCounter copyOf(KeyCounter source) {
        Objects.requireNonNull(source, "source");
        KeyCounter copy = new KeyCounter();
        copy.addAll(source);
        copyVisible(source, copy);
        return copy;
    }

    /** KeyCounterに関連付けられた不変Snapshotを返す。 */
    public static Optional<Snapshot> snapshot(KeyCounter counter) {
        Objects.requireNonNull(counter, "counter");
        synchronized (SIDECARS) {
            removeCollectedCounters();
            return Optional.ofNullable(SIDECARS.get(new IdentityWeakReference(counter)));
        }
    }

    /** KeyCounter再利用時に古い正確値を残さない。 */
    public static void clear(KeyCounter counter) {
        Objects.requireNonNull(counter, "counter");
        synchronized (SIDECARS) {
            removeCollectedCounters();
            SIDECARS.remove(new IdentityWeakReference(counter));
        }
    }

    /** long Facadeしかない寄与を、正確性フラグ付きSnapshotへ変換する。 */
    public static Snapshot fromFacade(KeyCounter counter) {
        return fromFacade(counter, true);
    }

    /** 未検証のストレージ由来の上限値は、表示用に保持して正確性を未確定にする。 */
    public static Snapshot fromUnverifiedStorageFacade(KeyCounter counter) {
        return fromFacade(counter, false);
    }

    private static Snapshot fromFacade(KeyCounter counter, boolean trustMaxValue) {
        Objects.requireNonNull(counter, "counter");
        Map<AEKey, BigInteger> amounts = new LinkedHashMap<>();
        var exactKeys = trustMaxValue ? amounts.keySet() : new LinkedHashSet<AEKey>();
        boolean complete = true;
        boolean allKeysListed = true;
        // ストレージ在庫は非負であるべきなので、負数は既発生overflowとして不完全扱いにする。
        for (var entry : counter) {
            long amount = entry.getLongValue();
            // 負数は正確値を復元できないため不完全、正数だけはBigIntegerへ無損失変換する。
            if (amount < 0L) {
                complete = false;
                allKeysListed = false;
            } else if (amount > 0L) {
                amounts.put(entry.getKey(), BigInteger.valueOf(amount));
                if (!trustMaxValue && amount == Long.MAX_VALUE) {
                    complete = false;
                } else if (!trustMaxValue) {
                    exactKeys.add(entry.getKey());
                }
            }
        }
        return new Snapshot(amounts, complete, exactKeys, allKeysListed);
    }

    /** Validates untrusted provider quantities and freezes only this mount's visible contribution. */
    public static Snapshot captureProviderAmounts(Map<AEKey, BigInteger> source, KeyCounter facade) {
        Objects.requireNonNull(source, "exact stored amounts");
        Objects.requireNonNull(facade, "facade contribution");
        EXACT_COUNT_LIMITS.validateKeyCount(source.size());
        var validated = new ValidatedAmounts();
        var rowsByKey = source instanceof InfinityStockOwnerMap<AEKey, BigInteger> owner
                ? owner.orderedReadEntries().fastIterator() : source.entrySet().iterator();
        while (rowsByKey.hasNext()) {
            var entry = rowsByKey.next();
            AEKey key = Objects.requireNonNull(entry.getKey(), "exact storage key");
            BigInteger amount = Objects.requireNonNull(entry.getValue(), "exact storage amount");
            EXACT_COUNT_LIMITS.validateNonNegative(amount);
            if (facade.get(key) != 0L && amount.signum() > 0) {
                validated.put(key, amount);
                // A foreign key's hash/equality or a BigInteger subclass can run arbitrary code.
                // Keep the original constructor's validation and copy for those entries.
                validated.nativeRowsOnly = validated.nativeRowsOnly && amount.getClass() == BigInteger.class
                        && (key.getClass() == AEItemKey.class
                                || (key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag()));
            }
        }
        for (var rows = NativeStockCounterAccess.storedEntries(facade); rows.hasNext();) {
            var entry = rows.next();
            if (entry.getLongValue() == 0L) continue;
            BigInteger exactAmount = source.get(entry.getKey());
            if (exactAmount == null || exactAmount.signum() <= 0) {
                throw new IllegalArgumentException("exact storage provider omitted an exposed positive key");
            }
        }
        return new Snapshot(validated, true);
    }

    /** The backing map is created here and only leaves through a read-only Snapshot view. */
    private static final class ValidatedAmounts extends LinkedHashMap<AEKey, BigInteger> {
        private boolean nativeRowsOnly = true;
    }

    /** 単体テスト間でstatic Sidecarを共有しないためのreset。 */
    static void clearForTests() {
        synchronized (SIDECARS) {
            SIDECARS.clear();
            // ReferenceQueueを空にして、次のテストへ回収済み参照を持ち越さない。
            while (COLLECTED_COUNTERS.poll() != null) {
                // Queueを空にすること自体が目的なので処理は不要。
            }
        }
    }

    private static void put(KeyCounter counter, Snapshot snapshot) {
        synchronized (SIDECARS) {
            removeCollectedCounters();
            SIDECARS.put(
                    new IdentityWeakReference(counter, COLLECTED_COUNTERS),
                    snapshot);
        }
    }

    private static void removeCollectedCounters() {
        IdentityWeakReference reference;
        // GC済みKeyCounterだけを除去し、稼働中ネットワークのSnapshotは保持する。
        while ((reference = (IdentityWeakReference) COLLECTED_COUNTERS.poll()) != null) {
            SIDECARS.remove(reference);
        }
    }

    /**
     * Issue #156: 一回のcapture内だけで所有する合計。mountごとの全量コピーを避け、
     * workerやSidecar表へはsnapshot()で固定した値だけを公開する。
     */
    public static final class Accumulator {
        private final Map<AEKey, BigInteger> amounts = new LinkedHashMap<>();
        // Null represents a complete accumulator whose exact keys follow the amount map's insertion order.
        private Set<AEKey> exactKeys;
        private boolean complete = true;
        private boolean allKeysListed = true;

        public Accumulator() {
        }

        private Accumulator(Snapshot initial) {
            amounts.putAll(initial.amounts());
            complete = initial.complete();
            allKeysListed = initial.allKeysListed();
            if (!complete || initial.exactKeys() != initial.amounts().keySet()) {
                exactKeys = new LinkedHashSet<>(initial.exactKeys());
            }
        }

        public void add(Snapshot contribution) {
            Objects.requireNonNull(contribution, "contribution");
            // 不完全なmountの寄与に存在しないキーは、そのmount側でoverflow除外された可能性があるためexact証明から外す。
            if (!contribution.complete()) {
                if (exactKeys == null) {
                    exactKeys = new LinkedHashSet<>();
                    // Retain the old relative order of certified keys before appending new ones below.
                    for (AEKey key : amounts.keySet()) {
                        if (contribution.isExact(key)) {
                            exactKeys.add(key);
                        }
                    }
                } else {
                    exactKeys.removeIf(key -> !contribution.isExact(key));
                }
            }
            // 既存mergeと同じ順序で、各mountの同一キー寄与を正確に加算する。
            for (Map.Entry<AEKey, BigInteger> entry : contribution.amounts().entrySet()) {
                AEKey key = entry.getKey();
                // 両方の寄与が証明済みの場合だけ、合計もexactとして維持する。
                if (exactKeys != null) {
                    boolean previouslyExact = complete || exactKeys.contains(key)
                            || (allKeysListed && !amounts.containsKey(key));
                    if (previouslyExact && contribution.isExact(key)) {
                        exactKeys.add(key);
                    } else {
                        exactKeys.remove(key);
                    }
                }
                amounts.merge(key, entry.getValue(), BigInteger::add);
            }
            complete &= contribution.complete();
            allKeysListed &= contribution.allKeysListed();
        }

        /**
         * Merge a mount whose only available amounts are the facade counts.
         * The facade stays saturated while the accumulator keeps the precise sum.
         */
        public boolean addPositiveFacade(KeyCounter contribution, KeyCounter target) {
            // The incomplete fallback projects overflowed keys before the positive entries.
            // Select it before touching either destination so that its ordering is retained.
            for (var rows = NativeStockCounterAccess.storedEntries(contribution); rows.hasNext();) {
                var entry = rows.next();
                long amount = entry.getLongValue();
                if (amount < 0L || amount == Long.MAX_VALUE) {
                    return false;
                }
            }
            for (var rows = NativeStockCounterAccess.storedEntries(contribution); rows.hasNext();) {
                var entry = rows.next();
                AEKey key = entry.getKey();
                long incoming = entry.getLongValue();
                if (incoming > 0L) {
                    if (exactKeys != null && (complete || (allKeysListed && !amounts.containsKey(key)))) {
                        exactKeys.add(key);
                    }
                    amounts.merge(key, BigInteger.valueOf(incoming), BigInteger::add);
                    projectPositiveFacade(target, key, incoming);
                }
            }
            return true;
        }

        public Snapshot snapshot() {
            return new Snapshot(amounts, complete, exactKeys == null ? amounts.keySet() : exactKeys, allKeysListed);
        }

        /** Freeze one capture onto its existing facade without copying or re-adding its counts. */
        public KeyCounter publishTo(KeyCounter facade) {
            Objects.requireNonNull(facade, "facade");
            Snapshot frozen = snapshot();
            synchronized (SIDECARS) {
                removeCollectedCounters();
                // Issue #239: publication is not a merge and must never replace another capture.
                if (SIDECARS.containsKey(new IdentityWeakReference(facade))) {
                    throw new IllegalStateException("snapshot facade already has an exact sidecar");
                }
                SIDECARS.put(new IdentityWeakReference(facade, COLLECTED_COUNTERS), frozen);
            }
            return facade;
        }
    }

    /** One already-positive, representable stock row into the caller's display/planning facade. */
    public static void projectPositiveFacade(KeyCounter target, AEKey key, long incoming) {
        if ((Object) target instanceof NativeStockCounterAccess access
                && access.aco$tryProjectPositiveStoredAmount(key, incoming)) return;
        long current = target.get(key);
        target.set(key, current < 0L || current > Long.MAX_VALUE - incoming
                ? Long.MAX_VALUE : current + incoming);
    }

    /** 一回の在庫集計に対応する不変BigInteger Map。 */
    public record Snapshot(
            Map<AEKey, BigInteger> amounts,
            boolean complete,
            Set<AEKey> exactKeys,
            boolean allKeysListed) {
        /** 既存アダプター向けの簡略コンストラクター。false時はキー単位の証明も持たない。 */
        public Snapshot(Map<AEKey, BigInteger> amounts, boolean complete) {
            this(amounts, complete, complete ? amounts.keySet() : Set.of());
        }

        public Snapshot(Map<AEKey, BigInteger> amounts, boolean complete, Set<AEKey> exactKeys) {
            this(amounts, complete, exactKeys, complete);
        }

        public Snapshot {
            Objects.requireNonNull(amounts, "amounts");
            Objects.requireNonNull(exactKeys, "exactKeys");
            allKeysListed |= complete;
            if (amounts instanceof ValidatedAmounts validated && validated.nativeRowsOnly
                    && complete && exactKeys == amounts.keySet()) {
                amounts = Collections.unmodifiableMap(validated);
                exactKeys = amounts.keySet();
            } else {
                boolean allAmountKeys = (amounts.getClass() == LinkedHashMap.class || amounts instanceof ValidatedAmounts)
                        && exactKeys == amounts.keySet();
                Map<AEKey, BigInteger> checked = new LinkedHashMap<>();
                for (var entry : amounts.entrySet()) {
                    AEKey key = Objects.requireNonNull(entry.getKey(), "inventory key");
                    BigInteger amount = Objects.requireNonNull(entry.getValue(), "inventory amount");
                    if (amount.signum() < 0) {
                        throw new IllegalArgumentException("inventory amount must not be negative");
                    }
                    if (amount.signum() > 0) checked.put(key, amount);
                }
                // Issue #93: retain an ordered unmodifiable map rather than MapN.
                amounts = Collections.unmodifiableMap(checked);
                if (allAmountKeys) {
                    exactKeys = amounts.keySet();
                } else {
                    Set<AEKey> checkedExactKeys = new LinkedHashSet<>();
                    for (AEKey key : exactKeys) {
                        Objects.requireNonNull(key, "exact inventory key");
                        if (checked.containsKey(key)) checkedExactKeys.add(key);
                    }
                    exactKeys = Collections.unmodifiableSet(checkedExactKeys);
                }
            }
        }

        public BigInteger amount(AEKey key) {
            return amounts.getOrDefault(Objects.requireNonNull(key, "key"), BigInteger.ZERO);
        }

        /** 指定キーの値が、ネットワーク内の不完全な別キーに影響されず確定しているか返す。 */
        public boolean isExact(AEKey key) {
            Objects.requireNonNull(key, "key");
            return complete || exactKeys.contains(key) || (allKeysListed && !amounts.containsKey(key));
        }

        public boolean containsWideValue() {
            // 一つでもLong.MAX_VALUEを越えれば、long在庫Snapshotでは正確に表せない。
            for (BigInteger amount : amounts.values()) {
                // 境界超過を見つけた時点で残りのキー走査を省略する。
                if (amount.compareTo(LONG_MAX) > 0) {
                    return true;
                }
            }
            return false;
        }
    }

    /** KeyCounterのequalsではなく同一インスタンスだけを一致させる弱参照。 */
    private static final class IdentityWeakReference extends WeakReference<KeyCounter> {
        private final int identityHash;

        private IdentityWeakReference(
                KeyCounter referent,
                ReferenceQueue<KeyCounter> queue) {
            super(Objects.requireNonNull(referent, "referent"), queue);
            this.identityHash = System.identityHashCode(referent);
        }

        private IdentityWeakReference(KeyCounter referent) {
            super(Objects.requireNonNull(referent, "referent"));
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(Object other) {
            // 同じ弱参照オブジェクトならreferent確認なしで一致する。
            if (this == other) {
                return true;
            }
            // Identity弱参照以外とは一致させない。
            if (!(other instanceof IdentityWeakReference reference)) {
                return false;
            }
            KeyCounter mine = get();
            // 回収済み参照同士を一致させると無関係なSidecarを消すため、nullは一致させない。
            return mine != null && mine == reference.get();
        }
    }
}
