package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import com.syaru.ae2craftingoptimizer.api.batch.PatternBatchBudget;
import com.syaru.ae2craftingoptimizer.api.batch.PatternBatchContext;
import com.syaru.ae2craftingoptimizer.api.batch.v2.BatchCpuAccountingMode;
import com.syaru.ae2craftingoptimizer.api.batch.v2.BatchEnergyAccountingMode;
import com.syaru.ae2craftingoptimizer.api.batch.v2.BatchSourceReceipt;
import com.syaru.ae2craftingoptimizer.api.batch.v2.BatchSourceReceiptStore;
import com.syaru.ae2craftingoptimizer.api.batch.v2.PatternBatchCommit;
import com.syaru.ae2craftingoptimizer.api.batch.v2.PatternBatchV2Api;
import com.syaru.ae2craftingoptimizer.api.batch.v2.PreparedPatternBatch;
import com.syaru.ae2craftingoptimizer.api.batch.v2.ProviderOwnedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.api.batch.v2.SourceRecoveryResult;
import com.syaru.ae2craftingoptimizer.api.batch.v2.TransactionalPatternBatchAdapter;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingLogicTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingOwnerTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.batch.Ae2BatchSourceReconciler;
import com.syaru.ae2craftingoptimizer.batch.NativePatternBatchSupport;
import com.syaru.ae2craftingoptimizer.batch.PatternTaskFingerprint;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.scheduler.PatternProviderRoutingCache;
import com.syaru.ae2craftingoptimizer.transaction.BatchTransactionCoordinator;
import com.syaru.ae2craftingoptimizer.transaction.BatchTransactionRecord;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * V2 Native Batchを実行する中心処理。
 * 一つの取引をprepare、機械側受理、AE2側会計、commitの順で進め、送信元と送信先の
 * Receiptが一致した完全実行数だけを成功として返す。証明不能時はNOT_HANDLEDで元処理へ戻す。
 */
public final class TransactionalCraftingExecutorV2 {
    public static final int NOT_HANDLED = -1;
    public static final int CONTINUE_NATIVE = -2;
    private static final Set<String> FAILURES_LOGGED =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private TransactionalCraftingExecutorV2() {
    }

    public static int tryExecute(
            Object logic,
            int maxPatterns,
            CraftingService craftingService,
            IEnergyService energyService,
            Level level,
            CraftingProviderAttempt initialAttempt) {
        if (!ACOConfig.enableTransactionalBatchingV2()
                || logic == null
                || maxPatterns < 1
                || craftingService == null
                || energyService == null
                || level == null) {
            return NOT_HANDLED;
        }
        OptimizationMetrics.recordTransactionalV2Probe();
        /*
         * Issue #161: Adapterが0件なら、どのTaskやProviderもV2で受理できない。
         * Job、Inventory、Receiptを読む前に確定辞退し、通常AE2実行へ直ちに委譲する。
         */
        if (!PatternBatchV2Api.hasRegisteredAdapters()) {
            OptimizationMetrics.recordTransactionalV2NoAdapterBypass();
            OptimizationMetrics.recordTransactionalV2StandardFallback();
            return NOT_HANDLED;
        }
        // Instantは機械の処理時間を消す機能ではない。同じCPU呼び出し内で複数の安全な取引を
        // 時間・操作数・取引数の予算内だけ連続して配送する。
        boolean instantDispatch = ACOConfig.enableInstantPatternDispatch();
        int maximumTransactions = instantDispatch
                ? ACOConfig.getMaxInstantPatternDispatchTransactions()
                : 1;
        long deadline = instantDispatch
                ? deadlineAfterMillis(ACOConfig.getInstantPatternDispatchTimeBudgetMillis())
                : Long.MAX_VALUE;
        int acceptedTotal = 0;
        int attempted = 0;
        int committed = 0;
        while (acceptedTotal < maxPatterns
                && attempted < maximumTransactions
                && hasTimeRemaining(deadline)) {
            int result = tryExecuteSingle(
                    logic,
                    maxPatterns - acceptedTotal,
                    craftingService,
                    energyService,
                    level,
                    acceptedTotal == 0 ? initialAttempt : new CraftingProviderAttempt());
            if (result < 0) {
                recordInstantDispatch(instantDispatch, committed, acceptedTotal);
                // 一件もV2所有へ移らなかった呼出だけ、AE2標準実行への委譲として数える。
                if (acceptedTotal == 0) {
                    OptimizationMetrics.recordTransactionalV2StandardFallback();
                }
                return acceptedTotal == 0 ? result : acceptedTotal;
            }
            attempted++;
            if (result <= 0) {
                recordInstantDispatch(instantDispatch, committed, acceptedTotal);
                return acceptedTotal == 0 ? result : acceptedTotal;
            }
            committed++;
            acceptedTotal = Math.addExact(acceptedTotal, result);
            if (!instantDispatch) {
                break;
            }
        }
        recordInstantDispatch(instantDispatch, committed, acceptedTotal);
        return acceptedTotal > 0 ? acceptedTotal : 0;
    }

    private static void recordInstantDispatch(
            boolean instantDispatch,
            int transactions,
            int acceptedExecutions) {
        if (instantDispatch) {
            OptimizationMetrics.recordInstantPatternDispatch(transactions, acceptedExecutions);
        }
    }

    private static int tryExecuteSingle(
            Object logic,
            int maxPatterns,
            CraftingService craftingService,
            IEnergyService energyService,
            Level level,
            CraftingProviderAttempt attempt) {
        if (logic == null) {
            return NOT_HANDLED;
        }
        BatchSourceReceiptStore sourceReceipts = Ae2BatchSourceReconciler.receiptStore(logic);
        if (sourceReceipts != null
                && (!sourceReceipts.aco$isBatchSourceReceiptLedgerHealthy()
                        || sourceReceipts.aco$hasAnyUnresolvedBatchSourceReceipt())) {
            return 0;
        }
        if (!ACOConfig.enableTransactionalBatchingV2()
                || !(level instanceof ServerLevel serverLevel)
                || maxPatterns < 1
                || craftingService == null
                || energyService == null) {
            return NOT_HANDLED;
        }
        if (sourceReceipts == null) {
            return NOT_HANDLED;
        }

        int scannedTasks = 0;
        BlockPos claimedTarget = null;
        V2Selection pendingSelection = null;
        PreparedPatternBatch pendingBatch = null;
        BatchTransactionCoordinator.Handle openedTransaction = null;
        try {
            if (!(logic instanceof CraftingLogicTransactionAccess logicAccess)) {
                throw new IllegalStateException(
                        "ACO transaction access mixin is missing from " + logic.getClass().getName());
            }
            Object job = logicAccess.aco$getExecutingJob();
            CraftingOwnerTransactionAccess owner = logicAccess.aco$getCraftingOwner();
            ICraftingInventory inventory = logicAccess.aco$getCraftingInventory();
            if (job == null || owner == null) {
                return NOT_HANDLED;
            }
            if (!(job instanceof CraftingJobTransactionAccess jobAccess)) {
                throw new IllegalStateException(
                        "ACO executing-job access mixin is missing from " + job.getClass().getName());
            }
            Map<IPatternDetails, Object> tasks = jobAccess.aco$getTasks();
            if (tasks.isEmpty()) {
                return NOT_HANDLED;
            }

            Iterator<Map.Entry<IPatternDetails, Object>> iterator = tasks.entrySet().iterator();
            while (iterator.hasNext()) {
                // V2 routeを探すために実際に参照したJob Taskだけを診断へ加算する。
                Map.Entry<IPatternDetails, Object> task = iterator.next();
                scannedTasks++;
                IPatternDetails details = task.getKey();
                if (details == null || !(task.getValue() instanceof CraftingTaskProgressAccess progress)) {
                    continue;
                }
                long remaining = progress.aco$getTaskProgress();
                // 完了済みTaskはReceiptも静的metadataも読まず、次のAE2 Taskへ進む。
                if (remaining < 1L) {
                    continue;
                }
                if (!TransactionalExactPatternCache.supports(details)) continue;
                long providerGeneration = ProviderPatternGenerationTracker.generation();
                var providers = PatternProviderRoutingCache.probeCandidates(craftingService, details);
                if (!hasV2Candidate(providers)) continue;
                var route = attempt.route(details);
                var observations = route.inputObservations(details, level);
                TransactionalExactPatternCache.Lookup compiledLookup =
                        TransactionalExactPatternCache.lookup(details, observations);
                // 取得後に世代が進んだmetadataは使わず、このwaveの現在値だけを直接読む。
                if (compiledLookup.state() == TransactionalExactPatternCache.State.UNSTABLE
                        || !compiledLookup.isCurrent()) {
                    // A changed provider generation is a new metadata observation, even before delivery.
                    route.invalidateInputSelection();
                    observations = route.inputObservations(details, level);
                    compiledLookup = TransactionalExactPatternCache.compileUncached(observations);
                }
                // Unknown Pattern metadata stays outside V2 before fingerprint generation.
                if (compiledLookup.state() != TransactionalExactPatternCache.State.SUPPORTED) {
                    continue;
                }
                String taskFingerprint = PatternTaskFingerprint.of(details, observations);
                if (sourceReceipts.aco$hasUnresolvedBatchSourceReceipt(taskFingerprint)) {
                    return 0;
                }
                // 一回だけの作業台クラフトもAAC実Workerへ渡し、注文量で実行経路を変えない。
                ExactPlan plan = ExactPlan.create(compiledLookup.pattern(), inventory, observations);
                if (plan == null) {
                    continue;
                }
                if (providerGeneration != ProviderPatternGenerationTracker.generation()) {
                    providers = PatternProviderRoutingCache.probeCandidates(craftingService, details);
                }
                V2Selection selection = selectProvider(
                        providers,
                        details,
                        plan,
                        jobAccess.aco$getCraftingJobId(),
                        level,
                        route,
                        observations);
                if (selection == null) {
                    continue;
                }
                OptimizationMetrics.recordTransactionalV2RouteMatch();

                BatchCpuAccountingMode accountingMode =
                        selection.adapter().cpuAccountingMode();
                /*
                 * 通常Adapterは従来どおり論理回数をCPU予算へ数える。
                 * 実ワーカーが一つの仕事として所有するAdapterだけ、論理long回数を
                 * maxPatternsから切り離し、CPUには物理配送一回として返す。
                 */
                long requested = BatchExecutionOffer.select(
                        remaining,
                        maxPatterns,
                        accountingMode,
                        ACOConfig.getMaximumBatchExecutions());
                requested = plan.safeBatchSize(requested);
                requested = selection.adapter().limitExecutions(selection.context(), requested);
                requested = limitByWaitingFor(
                        plan,
                        requested,
                        jobAccess);
                BatchEnergyAccountingMode energyMode =
                        selection.adapter().energyAccountingMode();
                /*
                 * 実Workerが電力と進捗を所有する場合、AE2 CPU側で論理N回分を
                 * 二重課金しない。その他のAdapterは従来の送信元電力会計を維持する。
                 */
                if (energyMode
                        == BatchEnergyAccountingMode.SOURCE_LOGICAL_EXECUTIONS) {
                    requested = limitByEnergy(
                            plan.inputsPerExecution(),
                            requested,
                            energyService);
                }
                requested = limitByInventory(plan.inputsPerExecution(), requested, inventory);
                long minimumExecutions = selection.adapter()
                        .minimumExecutions(
                                selection.context());
                /*
                 * 予定Task数ではなく、waitingFor・電力・現在在庫で縮小した最終数を判定する。
                 * 素材が一個ずつ届く巨大Jobを、一回ずつ重いTransactionへ入れない。
                 */
                if (!BatchMinimumExecutionPolicy.isEligible(
                        requested,
                        minimumExecutions)) {
                    // 正数の小口辞退だけを統計化し、単なる在庫0とは区別する。
                    if (requested > 0L) {
                        OptimizationMetrics.recordTransactionalV2MinimumDecline(
                                selection.adapter()
                                        .id()
                                        .toString());
                    }
                    continue;
                }

                PatternBatchBudget budget = new PatternBatchBudget(requested, Long.MAX_VALUE);
                UUID transactionId = UUID.randomUUID();
                long preparedLimit = requested;
                PreparedPatternBatch prepared = selection.adapter().prepare(
                        selection.context(), budget, transactionId);
                pendingSelection = selection;
                pendingBatch = prepared;
                validatePreparedOffer(selection, transactionId, preparedLimit, prepared);
                requested = prepared.offeredExecutions();
                if (requested < 1L) {
                    safeRollbackPrepared(selection, prepared);
                    pendingBatch = null;
                    continue;
                }
                if (!matchesPreparedBatch(prepared, plan, requested)) {
                    throw new IllegalStateException(
                            "V2 adapter prepared inputs or outputs that do not match the exact AE2 pattern plan");
                }
                double power = energyMode
                                == BatchEnergyAccountingMode.TARGET_PHYSICAL_OPERATION
                        ? 0.0D
                        : CraftingCpuHelper.calculatePatternPower(
                                scaleCounters(
                                        plan.inputsPerExecution(),
                                        requested));
                if (!Double.isFinite(power) || power < 0.0D) {
                    safeRollbackPrepared(selection, prepared);
                    pendingBatch = null;
                    continue;
                }
                BlockPos targetPos = selection.context().target().getBlockPos();
                if (!TransactionalBatchTargetGuard.tryClaim(level, targetPos)) {
                    safeRollbackPrepared(selection, prepared);
                    pendingBatch = null;
                    continue;
                }
                claimedTarget = targetPos;
                var sourceData = Ae2BatchSourceReconciler.createSourceData(
                        logic, owner, details, power, remaining);
                String patternFingerprint = NativePatternBatchSupport.fingerprint(selection.context());
                BatchTransactionCoordinator.Handle transaction = BatchTransactionCoordinator.open(
                        serverLevel.getServer(),
                        selection.adapter().id(),
                        Ae2BatchSourceReconciler.ID,
                        prepared,
                        level.dimension().location(),
                        targetPos,
                        patternFingerprint,
                        sourceData,
                        level.getGameTime());
                openedTransaction = transaction;
                if (transaction == null) {
                    safeRollbackPrepared(selection, prepared);
                    TransactionalBatchTargetGuard.release(level, targetPos);
                    return NOT_HANDLED;
                }

                BatchSourceReceipt staged = new BatchSourceReceipt(
                        transactionId,
                        BatchSourceReceipt.State.STAGED,
                        requested,
                        taskFingerprint,
                        0,
                        level.getGameTime());
                if (!sourceReceipts.aco$stageBatchSourceReceipt(staged)) {
                    safeRollbackPrepared(selection, prepared);
                    TransactionalBatchTargetGuard.release(level, targetPos);
                    transaction.rolledBack(level.getGameTime());
                    return NOT_HANDLED;
                }

                boolean targetAccepted = false;
                boolean commitStarted = false;
                try {
                    owner.aco$markCraftingOwnerDirty();
                    sourceReceipts.aco$advanceBatchSourceReceipt(
                            transactionId, BatchSourceReceipt.State.EXTRACTING, 0, level.getGameTime());
                    owner.aco$markCraftingOwnerDirty();
                    attempt.invalidateInputSelections();
                    boolean extractionComplete = extractBatch(
                            plan,
                            inventory,
                            requested,
                            sourceReceipts,
                            transactionId,
                            owner,
                            level.getGameTime());
                    if (!extractionComplete) {
                        selection.adapter().rollback(selection.context(), prepared);
                        SourceRecoveryResult rollback = Ae2BatchSourceReconciler.INSTANCE.rollbackPrepared(
                                serverLevel,
                                transaction.record().toPublicView());
                        return finishRollback(
                                transaction,
                                rollback,
                                serverLevel,
                                selection.adapter(),
                                selection.context(),
                                level.getGameTime(),
                                NOT_HANDLED,
                                "source inventory changed before extraction completed");
                    }
                    sourceReceipts.aco$advanceBatchSourceReceipt(
                            transactionId, BatchSourceReceipt.State.EXTRACTED, 0, level.getGameTime());
                    owner.aco$markCraftingOwnerDirty();
                    commitStarted = true;
                    PatternBatchCommit commit = selection.adapter().commit(selection.context(), prepared);
                    long accepted = commit.acceptedExecutions();
                    if (accepted != 0L && accepted != requested) {
                        throw new IllegalStateException(
                                "V2 native adapters must accept all or zero executions, got " + accepted
                                        + " of " + requested);
                    }
                    if (accepted == 0L) {
                        commitStarted = false;
                        selection.adapter().rollback(selection.context(), prepared);
                        SourceRecoveryResult rollback = Ae2BatchSourceReconciler.INSTANCE.rollbackPrepared(
                                serverLevel, transaction.record().toPublicView());
                        return finishRollback(
                                transaction,
                                rollback,
                                serverLevel,
                                selection.adapter(),
                                selection.context(),
                                level.getGameTime(),
                                0,
                                "target rejected the prepared batch");
                    }

                    transaction.targetAccepted(commit, level.getGameTime());
                    targetAccepted = true;
                    commitStarted = false;
                    sourceReceipts.aco$advanceBatchSourceReceipt(
                            transactionId, BatchSourceReceipt.State.TARGET_ACCEPTED, 0, level.getGameTime());
                    owner.aco$markCraftingOwnerDirty();

                    SourceRecoveryResult accounting = Ae2BatchSourceReconciler.INSTANCE.accountAccepted(
                            serverLevel, transaction.record().toPublicView());
                    if (accounting == SourceRecoveryResult.RETRY) {
                        safeReconciliation(
                                transaction,
                                level.getGameTime(),
                                "source accounting is incomplete and will be retried");
                        return 0;
                    }
                    if (accounting == SourceRecoveryResult.QUARANTINE) {
                        safeQuarantine(
                                transaction,
                                level.getGameTime(),
                                "source accounting could not be proven safe");
                        return 0;
                    }
                    BatchTransactionRecord resolvedRecord = transaction.record();
                    transaction.accounted(level.getGameTime());
                    forgetResolvedLive(
                            serverLevel,
                            selection.adapter(),
                            selection.context(),
                            resolvedRecord);
                    OptimizationMetrics.recordTransactionalV2Commit(
                            selection.adapter().id().toString(), accepted);
                    return accountingMode == BatchCpuAccountingMode.SINGLE_PHYSICAL_OPERATION
                            ? 1
                            : Math.toIntExact(accepted);
                } catch (RuntimeException | LinkageError failure) {
                    if (!targetAccepted && !commitStarted) {
                        try {
                            selection.adapter().rollback(selection.context(), prepared);
                            SourceRecoveryResult rollback = Ae2BatchSourceReconciler.INSTANCE.rollbackPrepared(
                                    serverLevel, transaction.record().toPublicView());
                            logFailure(logic.getClass(), failure);
                            return finishRollback(
                                    transaction,
                                    rollback,
                                    serverLevel,
                                    selection.adapter(),
                                    selection.context(),
                                    level.getGameTime(),
                                    NOT_HANDLED,
                                    "source rollback will be retried after " + failure);
                        } catch (RuntimeException | LinkageError rollbackFailure) {
                            safeQuarantine(
                                    transaction,
                                    level.getGameTime(),
                                    "source rollback outcome is uncertain: " + rollbackFailure);
                            logFailure(logic.getClass(), failure);
                            return 0;
                        }
                    }
                    safeReconciliation(
                            transaction,
                            level.getGameTime(),
                            targetAccepted
                                    ? "source accounting failed: " + failure
                                    : "target commit outcome is uncertain: " + failure);
                    logFailure(logic.getClass(), failure);
                    return 0;
                }
            }
            return NOT_HANDLED;
        } catch (RuntimeException | LinkageError failure) {
            logFailure(logic.getClass(), failure);
            if (openedTransaction != null) {
                safeReconciliation(openedTransaction, level.getGameTime(), "V2 setup failed after opening the journal");
                return 0;
            }
            if (pendingBatch != null) safeRollbackPrepared(pendingSelection, pendingBatch);
            if (claimedTarget != null) TransactionalBatchTargetGuard.release(level, claimedTarget);
            // Nothing was extracted or delivered. Continue in AE2 without another batch probe.
            return attempt.hasLiveWork() ? CONTINUE_NATIVE : NOT_HANDLED;
        } finally {
            OptimizationMetrics.recordTransactionalV2TasksScanned(scannedTasks);
        }
    }

    private static long deadlineAfterMillis(int milliseconds) {
        long now = System.nanoTime();
        long budget = Math.multiplyExact((long) milliseconds, 1_000_000L);
        return now > Long.MAX_VALUE - budget ? Long.MAX_VALUE : now + budget;
    }

    private static boolean hasTimeRemaining(long deadlineNanos) {
        return deadlineNanos == Long.MAX_VALUE || System.nanoTime() < deadlineNanos;
    }

    private static boolean supportsV2Candidate(ICraftingProvider provider) {
        return provider instanceof ProviderOwnedPatternBatchTarget || provider instanceof PatternProviderTargetAccess;
    }

    private static boolean hasV2Candidate(List<ICraftingProvider> providers) {
        for (var provider : providers) {
            if (supportsV2Candidate(provider)) return true;
        }
        return false;
    }

    @Nullable
    private static V2Selection selectProvider(
            List<ICraftingProvider> providers,
            IPatternDetails details,
            ExactPlan plan,
            UUID craftingJobId,
            Level level,
            CraftingProviderAttempt.Route route,
            CraftingInputObservations observations) {
        for (var provider : providers) {
            // These are the only contracts that can supply a V2 destination.
            // Other providers keep their first live observation in the ordinary loop.
            if (!supportsV2Candidate(provider)) {
                continue;
            }
            var admission = route.probe(provider);
            if (admission.isBusy()) {
                continue;
            }
            if (provider instanceof ProviderOwnedPatternBatchTarget ownedTarget) {
                PatternBatchContext ownedContext = PatternBatchContext.providerOwned(
                        provider,
                        details,
                        plan.inputsPerExecution(),
                        plan.outputsPerExecution(),
                        plan.remainingOutputsPerExecution(),
                        level,
                        ownedTarget.aco$getProviderOwnedBatchTarget(),
                        craftingJobId);
                TransactionalPatternBatchAdapter ownedAdapter =
                        PatternBatchV2Api.find(ownedContext).orElse(null);
                if (ownedAdapter != null) {
                    return new V2Selection(ownedAdapter, ownedContext);
                }
            }
            PatternProviderBatchEligibility.BatchTarget target = admission.observeMachine(
                    () -> PatternProviderBatchEligibility.inspectV2(provider, details, level, observations));
            if (target == null) {
                continue;
            }
            PatternBatchContext context = new PatternBatchContext(
                    provider,
                    details,
                    plan.inputsPerExecution(),
                    plan.outputsPerExecution(),
                    level,
                    target.providerSide(),
                    target.targetSide(),
                    target.target(),
                    target.deterministicTarget());
            TransactionalPatternBatchAdapter adapter = PatternBatchV2Api.find(context).orElse(null);
            if (adapter != null) {
                return new V2Selection(adapter, context);
            }
        }
        return null;
    }

    private static long limitByEnergy(
            KeyCounter[] inputs,
            long requested,
            IEnergyService energyService) {
        double perExecution = CraftingCpuHelper.calculatePatternPower(inputs);
        if (!Double.isFinite(perExecution) || perExecution < 0.0D) {
            return 0L;
        }
        if (perExecution == 0.0D) {
            return requested;
        }
        double total = perExecution * requested;
        if (!Double.isFinite(total)) {
            total = Double.MAX_VALUE;
        }
        double available = energyService.extractAEPower(
                total, Actionable.SIMULATE, PowerMultiplier.CONFIG);
        return Math.min(requested, Math.max(0L, (long) Math.floor((available + 0.01D) / perExecution)));
    }

    private static long limitByInventory(
            KeyCounter[] perExecution,
            long requested,
            ICraftingInventory inventory) {
        Map<AEKey, BigInteger> totals = new java.util.HashMap<>();
        /*
         * 同じ素材が複数slotにある時も一回分の合計へ畳み込む。
         * slotごとに同じ在庫残量を再利用すると、9枠レシピを最大9倍過大評価するため。
         */
        for (KeyCounter slot : perExecution) {
            for (var input : slot) {
                if (input.getLongValue() <= 0L) {
                    return 0L;
                }
                totals.merge(
                        input.getKey(),
                        BigInteger.valueOf(input.getLongValue()),
                        BigInteger::add);
            }
        }

        return ExactBatchInputLimiter.limit(
                requested,
                totals,
                (key, requestedAmount) -> inventory.extract(
                        key,
                        requestedAmount,
                        Actionable.SIMULATE));
    }

    private static long limitByWaitingFor(
            ExactPlan plan,
            long requested,
            CraftingJobTransactionAccess job) {
        Map<AEKey, BigInteger> perExecution =
                new java.util.HashMap<>();
        appendCounterTotals(
                perExecution,
                plan.outputsPerExecution());
        appendCounterTotals(
                perExecution,
                plan.remainingOutputsPerExecution());

        BigInteger safe = BigInteger.valueOf(requested);
        BigInteger maximum = BigInteger.valueOf(Long.MAX_VALUE);
        for (Map.Entry<AEKey, BigInteger> output :
                perExecution.entrySet()) {
            long current =
                    job.aco$getWaitingForAmount(output.getKey());
            // 負数は既に会計が壊れているため、新しいBatchを一切積まない。
            if (current < 0L
                    || output.getValue().signum() <= 0) {
                return 0L;
            }
            BigInteger headroom =
                    maximum.subtract(BigInteger.valueOf(current));
            safe = safe.min(
                    headroom.divide(output.getValue()));
        }
        return safe.longValueExact();
    }

    private static void appendCounterTotals(
            Map<AEKey, BigInteger> target,
            KeyCounter source) {
        for (var entry : source) {
            /*
             * 主出力と返却物が同じキーでも中間合計をlongへ落とさず、
             * 最後にwaitingForのsigned-long余白と比較する。
             */
            target.merge(
                    entry.getKey(),
                    BigInteger.valueOf(entry.getLongValue()),
                    BigInteger::add);
        }
    }

    private static boolean extractBatch(
            ExactPlan plan,
            ICraftingInventory inventory,
            long executions,
            BatchSourceReceiptStore sourceReceipts,
            UUID transactionId,
            CraftingOwnerTransactionAccess owner,
            long gameTick) {
        KeyCounter[] requested = scaleCounters(plan.inputsPerExecution(), executions);
        for (KeyCounter slot : requested) {
            for (var input : slot) {
                long amount = input.getLongValue();
                if (inventory.extract(input.getKey(), amount, Actionable.SIMULATE) != amount) {
                    return false;
                }
                long actual = inventory.extract(input.getKey(), amount, Actionable.MODULATE);
                if (actual > 0L) {
                    // 実際に抜けた直後、その実数を同じCPU所有者のReceiptへ記録する。
                    // 以後の失敗ではこの台帳だけを戻すため、予定全量による複製を防げる。
                    sourceReceipts.aco$recordExtractedBatchSourceInput(
                            transactionId,
                            new GenericStack(input.getKey(), actual),
                            gameTick);
                    owner.aco$markCraftingOwnerDirty();
                }
                if (actual != amount) {
                    throw new IllegalStateException("AE2 inventory changed between simulation and extraction");
                }
            }
        }
        return true;
    }

    private static KeyCounter[] scaleCounters(KeyCounter[] source, long executions) {
        KeyCounter[] result = new KeyCounter[source.length];
        for (int index = 0; index < source.length; index++) {
            result[index] = scaleCounter(source[index], executions);
        }
        return result;
    }

    private static KeyCounter scaleCounter(KeyCounter source, long executions) {
        KeyCounter result = new KeyCounter();
        for (var entry : source) {
            result.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), executions));
        }
        return result;
    }

    private static boolean matchesPreparedBatch(
            PreparedPatternBatch prepared,
            ExactPlan plan,
            long executions) {
        return sameMultiset(
                        prepared.aggregateInputs(),
                        flattenCounters(scaleCounters(plan.inputsPerExecution(), executions)))
                && sameMultiset(
                        prepared.expectedOutputs(),
                        plan.scaleExpectedOutputs(executions));
    }

    private static boolean sameMultiset(List<GenericStack> left, List<GenericStack> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (GenericStack stack : left) {
            if (stack == null || stack.amount() <= 0L) {
                throw new IllegalArgumentException(
                        "prepared batch contains a null or non-positive stack");
            }
        }
        for (GenericStack stack : right) {
            if (stack == null || stack.amount() <= 0L) {
                throw new IllegalArgumentException(
                        "prepared batch contains a null or non-positive stack");
            }
        }
        int size = left.size();
        if (size == 0) {
            return true;
        }
        if (size == 1) {
            GenericStack l = left.get(0);
            GenericStack r = right.get(0);
            return l.amount() == r.amount() && l.what().equals(r.what());
        }
        boolean[] matched = new boolean[size];
        for (int i = 0; i < size; i++) {
            GenericStack l = left.get(i);
            boolean found = false;
            for (int j = 0; j < size; j++) {
                if (!matched[j]) {
                    GenericStack r = right.get(j);
                    if (l.amount() == r.amount() && l.what().equals(r.what())) {
                        matched[j] = true;
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static void validatePreparedOffer(V2Selection selection, UUID transactionId,
            long limit, PreparedPatternBatch prepared) {
        if (!transactionId.equals(prepared.transactionId())) {
            // Rollback may act on an existing receipt identified by the returned ID.
            throw new IllegalStateException("V2 adapter returned a mismatched transaction id");
        }
        if (prepared.offeredExecutions() > limit) {
            safeRollbackPrepared(selection, prepared);
            throw new IllegalStateException("V2 adapter exceeded its execution budget");
        }
    }

    private static void safeRollbackPrepared(V2Selection selection, PreparedPatternBatch prepared) {
        try {
            selection.adapter().rollback(selection.context(), prepared);
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    private static List<GenericStack> flattenCounters(KeyCounter[] counters) {
        List<GenericStack> result = new ArrayList<>();
        for (KeyCounter counter : counters) {
            for (var entry : counter) {
                result.add(new GenericStack(entry.getKey(), entry.getLongValue()));
            }
        }
        return List.copyOf(result);
    }

    private static void logFailure(Class<?> logicClass, Throwable failure) {
        String key = logicClass.getName() + ':' + failure.getClass().getName() + ':' + failure.getMessage();
        if (FAILURES_LOGGED.add(key)) {
            AE2CraftingOptimizer.LOGGER.warn(
                    "ACO V2 native batch fell back or entered recovery for {}: {}",
                    logicClass.getName(), failure.toString());
        }
    }

    private static void safeReconciliation(
            BatchTransactionCoordinator.Handle transaction,
            long gameTick,
            String detail) {
        try {
            transaction.reconciliationRequired(gameTick, detail);
        } catch (RuntimeException | LinkageError journalFailure) {
            AE2CraftingOptimizer.LOGGER.error(
                    "ACO could not persist V2 reconciliation state: {}",
                    journalFailure.toString());
        }
    }

    private static void safeQuarantine(
            BatchTransactionCoordinator.Handle transaction,
            long gameTick,
            String detail) {
        try {
            transaction.quarantine(gameTick, detail);
        } catch (RuntimeException | LinkageError journalFailure) {
            AE2CraftingOptimizer.LOGGER.error(
                    "ACO could not persist V2 quarantine state: {}",
                    journalFailure.toString());
        }
    }

    private static int finishRollback(
            BatchTransactionCoordinator.Handle transaction,
            SourceRecoveryResult result,
            ServerLevel level,
            TransactionalPatternBatchAdapter adapter,
            PatternBatchContext context,
            long gameTick,
            int completeResult,
            String detail) {
        return switch (result) {
            case COMPLETE -> {
                BatchTransactionRecord resolvedRecord = transaction.record();
                transaction.rolledBack(gameTick);
                forgetResolvedLive(level, adapter, context, resolvedRecord);
                yield completeResult;
            }
            case RETRY -> {
                safeReconciliation(transaction, gameTick, detail);
                yield 0;
            }
            case QUARANTINE -> {
                safeQuarantine(transaction, gameTick, detail);
                yield 0;
            }
        };
    }

    private static void forgetResolvedLive(
            ServerLevel level,
            TransactionalPatternBatchAdapter adapter,
            PatternBatchContext context,
            BatchTransactionRecord record) {
        try {
            Ae2BatchSourceReconciler.INSTANCE.forgetResolvedSource(level, record.toPublicView());
        } catch (RuntimeException | LinkageError cleanupFailure) {
            AE2CraftingOptimizer.LOGGER.warn(
                    "ACO retained a terminal source receipt after journal completion {}: {}",
                    record.id(), cleanupFailure.toString());
        }
        try {
            adapter.forgetResolvedTarget(context, record.id());
        } catch (RuntimeException | LinkageError cleanupFailure) {
            AE2CraftingOptimizer.LOGGER.warn(
                    "ACO retained a terminal target receipt after journal completion {}: {}",
                    record.id(), cleanupFailure.toString());
        }
    }

    private record V2Selection(
            TransactionalPatternBatchAdapter adapter,
            PatternBatchContext context) {
    }

    private record ComparableStack(String key, long amount) {
    }

    private record ExactPlan(
            KeyCounter[] inputsPerExecution,
            KeyCounter outputsPerExecution,
            KeyCounter remainingOutputsPerExecution) {
        @Nullable
        private static ExactPlan create(
                TransactionalExactPatternCache.CompiledPattern compiled,
                ICraftingInventory inventory,
                CraftingInputObservations observations) {
            // 静的metadataを証明できないPatternはV2で所有せず、AE2へ残す。
            if (compiled == null) {
                return null;
            }
            TransactionalExactPatternCache.CompiledInput[] compiledInputs = compiled.inputs();
            KeyCounter[] inputs = new KeyCounter[compiledInputs.length];
            try {
                // 各入力slotについて、現在の在庫で最も多く実行できる候補を従来順で選ぶ。
                for (int index = 0; index < compiledInputs.length; index++) {
                    TransactionalExactPatternCache.CompiledInput compiledInput = compiledInputs[index];
                    SelectedInput selected = selectConcreteInput(
                            compiledInput,
                            inventory,
                            observations);
                    // 有効な候補がないPatternはこのwaveのV2対象にしない。
                    if (selected == null) {
                        return null;
                    }
                    KeyCounter slot = inputs[index] = new KeyCounter();
                    slot.add(selected.key(), selected.amountPerExecution());
                }
                KeyCounter remainingOutputs = new KeyCounter();
                // 選択した各入力候補から、AE2定義の返却物を毎wave再計算する。
                for (int index = 0; index < compiledInputs.length; index++) {
                    TransactionalExactPatternCache.CompiledInput compiledInput = compiledInputs[index];
                    AEKey selectedKey = firstKey(inputs[index]);
                    AEKey remainingKey = observations.remainder(compiledInput.input(), selectedKey);
                    // 返却物が定義されたslotだけを一実行分の出力会計へ加える。
                    if (remainingKey != null) {
                        remainingOutputs.set(
                                remainingKey,
                                Math.addExact(
                                        remainingOutputs.get(remainingKey),
                                        observations.multiplier(compiledInput.input())));
                    }
                }
                return new ExactPlan(inputs, compiled.outputsPerExecution(), remainingOutputs);
            } catch (ArithmeticException ignored) {
                return null;
            }
        }

        @Nullable
        private static SelectedInput selectConcreteInput(
                TransactionalExactPatternCache.CompiledInput input,
                ICraftingInventory inventory,
                CraftingInputObservations observations) {
            TransactionalExactPatternCache.Candidate[] candidates = input.candidates();
            if (candidates.length == 1) {
                TransactionalExactPatternCache.Candidate only = candidates[0];
                GenericStack stack = only.stack();
                if (stack == null
                        || stack.amount() <= 0L
                        || !observations.valid(input.input(), stack.what())
                        || only.amountPerExecution() <= 0L) {
                    return null;
                }
                return new SelectedInput(stack.what(), only.amountPerExecution());
            }
            TransactionalExactPatternCache.Candidate selected = null;
            // -1は在庫0の最初の有効候補も選択対象にするための初期値。
            long selectedCrafts = -1L;
            // AE2の候補順を維持し、同数なら先に現れた候補を選ぶ。
            for (TransactionalExactPatternCache.Candidate candidate : candidates) {
                GenericStack stack = candidate.stack();
                // null・非正量・現在worldで無効な候補を従来と同じ順序で除外する。
                if (stack == null
                        || stack.amount() <= 0L
                        || !observations.valid(input.input(), stack.what())) {
                    continue;
                }
                // checked乗算に収まらない候補は、isValid確認後に従来どおり除外する。
                if (candidate.amountPerExecution() <= 0L) {
                    continue;
                }
                long available = inventory.extract(
                        stack.what(),
                        Long.MAX_VALUE,
                        Actionable.SIMULATE);
                if (available < 0L) {
                    continue;
                }
                long crafts = available / candidate.amountPerExecution();
                // 在庫が最も多い一種類だけを選び、同じBatch内で代替素材を混在させない。
                if (crafts > selectedCrafts) {
                    selected = candidate;
                    selectedCrafts = crafts;
                }
            }
            // すべての候補が無効なら、このPatternをV2では実行しない。
            if (selected == null || selected.stack() == null) {
                return null;
            }
            return new SelectedInput(
                    selected.stack().what(),
                    selected.amountPerExecution());
        }

        private static AEKey firstKey(KeyCounter counter) {
            for (var entry : counter) {
                return entry.getKey();
            }
            throw new IllegalStateException(
                    "exact pattern input slot is unexpectedly empty");
        }

        private long safeBatchSize(long requested) {
            long safe = requested;
            // 各slotは個別に抽出・Receipt保存するため、同一キーが複数slotにあっても合算しない。
            for (KeyCounter slot : inputsPerExecution) {
                for (var input : slot) {
                    safe = Math.min(
                            safe,
                            Long.MAX_VALUE / input.getLongValue());
                }
            }
            for (var output : outputsPerExecution) {
                safe = Math.min(safe, Long.MAX_VALUE / output.getLongValue());
            }
            for (var output : remainingOutputsPerExecution) {
                safe = Math.min(safe, Long.MAX_VALUE / output.getLongValue());
            }
            return safe;
        }

        private List<GenericStack> scaleExpectedOutputs(long executions) {
            List<GenericStack> result = new ArrayList<>();
            appendScaled(result, outputsPerExecution, executions);
            appendScaled(result, remainingOutputsPerExecution, executions);
            return List.copyOf(result);
        }

        private static void appendScaled(
                List<GenericStack> target,
                KeyCounter source,
                long executions) {
            for (var entry : source) {
                target.add(new GenericStack(
                        entry.getKey(),
                        Math.multiplyExact(
                                entry.getLongValue(),
                                executions)));
            }
        }

        private record SelectedInput(AEKey key, long amountPerExecution) {
        }
    }
}
