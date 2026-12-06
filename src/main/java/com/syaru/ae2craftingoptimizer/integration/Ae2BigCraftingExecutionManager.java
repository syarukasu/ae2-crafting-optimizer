package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingLogicTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingLogicAccess;
import com.syaru.ae2craftingoptimizer.access.PhysicalCraftingCpuOwner;
import com.syaru.ae2craftingoptimizer.api.batch.ExactPatternFormula;
import com.syaru.ae2craftingoptimizer.api.vector.ExactVectorDiagnostics;
import com.syaru.ae2craftingoptimizer.api.vector.PreparedVectorBatch;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.engine.Ae2BigCraftingPlanFactory;
import com.syaru.ae2craftingoptimizer.engine.Ae2CompiledCraftingGraphCache;
import com.syaru.ae2craftingoptimizer.engine.CompiledRootProgram;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobLedger;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobState;
import com.syaru.ae2craftingoptimizer.engine.PlanningRuntimeEpoch;
import com.syaru.ae2craftingoptimizer.engine.RecipeGenerationTracker;
import com.syaru.ae2craftingoptimizer.engine.StalePlanningSnapshotException;
import com.syaru.ae2craftingoptimizer.engine.craftingtable.PhysicalCraftingTreeTransaction;
import com.syaru.ae2craftingoptimizer.engine.craftingtable.CraftingTableBatchTargetResolver;
import com.syaru.ae2craftingoptimizer.engine.vector.VectorBatchPlanValidator;
import com.syaru.ae2craftingoptimizer.optimization.BigIntegerPlanDeclineReason;
import com.syaru.ae2craftingoptimizer.optimization.BigIntegerPlanDiagnostics;
import com.syaru.ae2craftingoptimizer.engine.vector.VectorBatchPlanner;
import com.syaru.ae2craftingoptimizer.optimization.ProviderPatternGenerationTracker;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/**
 * Issue #115: 標準AE2 CraftingCPUCluster上のexact Jobを物理Receipt経路で進める。
 *
 * <p>CPU構造、容量判定、Job生成、CraftingLinkはAE2またはCPUアドオンが所有する。
 * このManagerはACO Sidecarを持つJobだけを列挙し、InsaneAEなどの固有クラスを参照しない。</p>
 */
public final class Ae2BigCraftingExecutionManager {
    private static final Map<Object, Controller> CONTROLLERS =
            new IdentityHashMap<>();
    private static int roundRobinCursor;

    private Ae2BigCraftingExecutionManager() {
    }

    /** exact Sidecarを設置または復元した標準AE2クラスタだけを追跡する。 */
    public static synchronized void register(CraftingCPUCluster cluster) {
        if (cluster == null) {
            return;
        }
        CONTROLLERS.computeIfAbsent(cluster, key -> new Controller(key, new StandardOwner(cluster)));
    }

    /** Registers an additional native CPU that owns the same exact job and receipt format. */
    public static synchronized void register(PhysicalCraftingCpuOwner owner) {
        CONTROLLERS.computeIfAbsent(owner, key -> new Controller(key, owner));
    }

    /** 入力所有権を持たないJobを閉じた時だけ、追跡を即時解除する。 */
    public static synchronized void unregister(CraftingCPUCluster cluster) {
        unregister((Object) cluster);
    }

    public static synchronized void unregister(Object owner) {
        Controller removed = CONTROLLERS.remove(owner);
        if (removed != null) {
            removed.close();
        }
    }

    /** Server tick末尾で、同一Gridの共有予算を守りながら各exact Jobを一巡する。 */
    public static synchronized void tick(MinecraftServer server) {
        if (CONTROLLERS.isEmpty()) {
            return;
        }
        List<Controller> ordered = new ArrayList<>(CONTROLLERS.values());
        ordered.removeIf(controller -> !controller.belongsTo(server));
        ordered.sort(Comparator.comparing(Controller::stableKey));
        if (ordered.isEmpty()) {
            CONTROLLERS.entrySet().removeIf(entry -> !entry.getValue().belongsTo(server));
            roundRobinCursor = 0;
            return;
        }
        int start = Math.floorMod(roundRobinCursor, ordered.size());
        // 保存Cursorから全Controllerを一巡し、一つの巨大Jobが常に先頭で予算を取らないようにする。
        for (int offset = 0; offset < ordered.size(); offset++) {
            Controller controller = ordered.get(Math.floorMod(start + offset, ordered.size()));
            boolean alive;
            try {
                alive = controller.tick();
            } catch (RuntimeException | LinkageError failure) {
                controller.quarantine("standard AE2 exact executor failed", failure);
                alive = true;
            }
            if (!alive) {
                CONTROLLERS.remove(controller.identity);
                controller.close();
            }
        }
        CONTROLLERS.entrySet().removeIf(entry -> !entry.getValue().belongsTo(server));
        roundRobinCursor = Math.floorMod(start + 1, Math.max(1, ordered.size()));
    }

    /** Server停止時にRuntime cacheだけを破棄する。永続正本はJob NBTに残る。 */
    public static synchronized void clear() {
        // 全ControllerのRuntime transaction参照を破棄し、次回はJob NBTから復元する。
        for (Controller controller : CONTROLLERS.values()) {
            controller.close();
        }
        CONTROLLERS.clear();
        roundRobinCursor = 0;
    }

    private static final class Controller {
        private final Object identity;
        private final PhysicalCraftingCpuOwner owner;
        private final ProgramFingerprintRevalidationCache revalidatedPrograms =
                new ProgramFingerprintRevalidationCache();
        private PhysicalCraftingTreeTransaction transaction;
        private UUID transactionJobId;
        private UUID reconciledTransactionId;
        private long reconciledAccountingRevision = -1L;
        private ExactCraftingJobAccess lastExactJob;
        /** 直前にログへ出した待機理由のジョブ。理由が変わるまで同じ行を繰り返さない。 */
        private UUID lastReportedWaitingJobId;
        /** 直前にログへ出した待機理由。状態変化の境界だけを診断ログへ出す。 */
        private String lastReportedWaitingReason;
        private String cachedStableKey;

        private Controller(Object identity, PhysicalCraftingCpuOwner owner) {
            this.identity = identity;
            this.owner = owner;
        }

        private boolean belongsTo(MinecraftServer server) {
            var level = owner.aco$getPhysicalLevel();
            return !owner.aco$isPhysicalOwnerDestroyed() && level != null && level.getServer() == server;
        }

        private String stableKey() {
            String key = cachedStableKey;
            if (key == null) {
                key = owner.aco$getPhysicalLevel().dimension().location() + ":" + owner.aco$getPhysicalOwnerKey();
                cachedStableKey = key;
            }
            return key;
        }

        /** @return 同じクラスタを次tickも追跡する場合true。 */
        private boolean tick() {
            Context context = context();
            if (context == null) {
                transaction = null;
                transactionJobId = null;
                lastExactJob = null;
                return false;
            }
            lastExactJob = context.exactJob();
            ExactCraftingJobState state = context.state();
            if (state.quarantined()) {
                return true;
            }
            IGrid grid = owner.aco$getPhysicalGrid();
            if (grid == null || !owner.aco$isPhysicalOwnerActive()) {
                return true;
            }
            Ae2CompiledCraftingGraphCache.Snapshot graphSnapshot;
            try {
                graphSnapshot = Ae2CompiledCraftingGraphCache.getOrCompile(
                        grid,
                        owner.aco$getPhysicalLevel());
            } catch (StalePlanningSnapshotException deferred) {
                // Issue #125: 世代変化は会計破損ではない。既存取引を隔離せず、このtickを待機にする。
                reportWaitingReason(context, "waiting for a stable crafting snapshot", 0);
                return true;
            }
            try {
                restoreOrStart(context, grid, graphSnapshot);
            } catch (PhysicalCraftingTreeTransaction.PatternUnavailableException deferred) {
                reportWaitingReason(
                        context,
                        "waiting for an unloaded pattern provider: " + deferred.getMessage(),
                        0);
                return true;
            } catch (RuntimeException | LinkageError failure) {
                if (!state.hasPhysicalExecution()) {
                    AE2CraftingOptimizer.LOGGER.error(
                            "Cancelled standard AE2 exact job {} before physical ownership because its plan could not be rebuilt",
                            context.jobId(),
                            failure);
                    finish(context, false);
                    return false;
                }
                quarantine("failed to restore standard AE2 exact physical execution", failure);
                return true;
            }
            // WorkerやConfig待ちではまだ物理所有権がないため、同じJobをそのまま維持する。
            if (transaction == null) {
                reportWaitingReason(
                        context,
                        "physical execution has not started",
                        0);
                return true;
            }
            long revisionBefore = transaction.transactionRevision();
            if (state.cancellationRequested()) {
                transaction.requestCancellation();
            }
            int operationBudget = ExactVectorGridTickBudget.claimActiveStages(
                    grid,
                    Math.max(1, transaction.plan().craftingSteps().size()));
            if (operationBudget == 0) {
                reportWaitingReason(
                        context,
                        "waiting for the exact physical execution tick budget",
                        operationBudget);
                return true;
            }
            long startedNanos = System.nanoTime();
            PhysicalCraftingTreeTransaction.TickOutcome outcome;
            try {
                outcome = transaction.tick(
                        grid,
                        owner.aco$getPhysicalLevel(),
                        owner.aco$getPhysicalSource(),
                        graphSnapshot,
                        operationBudget,
                        () -> ExactVectorGridTickBudget.hasTimeRemaining(grid));
            } finally {
                ExactVectorGridTickBudget.settleActiveStageClaim(
                        grid,
                        operationBudget,
                        transaction.lastConsumedOperations());
            }
            ExactVectorDiagnostics.activeTick(System.nanoTime() - startedNanos);
            reportWaitingOutcome(
                    context,
                    outcome,
                    operationBudget);
            if (transaction.transactionRevision() != revisionBefore
                    || outcome.kind() != PhysicalCraftingTreeTransaction.Kind.WAITING) {
                // A worker heartbeat or waiting reason changes the persisted receipt, but
                // does not require another full projection into the CPU's job and inventory.
                UUID receiptId = transaction.transactionId();
                if (!receiptId.equals(reconciledTransactionId)
                        || transaction.accountingRevision() != reconciledAccountingRevision) {
                    reconcile(context, graphSnapshot);
                    reconciledTransactionId = receiptId;
                    reconciledAccountingRevision = transaction.accountingRevision();
                }
                state.updatePhysicalExecution(transaction.save());
                owner.aco$markPhysicalOwnerDirty();
            }
            if (outcome.kind() == PhysicalCraftingTreeTransaction.Kind.COMPLETE) {
                if (!context.exactJob().aco$isExactAccountingBalanced()) {
                    quarantine("standard AE2 exact job completed with unbalanced counters", null);
                    return true;
                }
                reportLifecycle(context, "exact_completed", "accounting balanced");
                ExactVectorDiagnostics.transactionCompleted();
                finish(context, true);
                return false;
            }
            if (outcome.kind() == PhysicalCraftingTreeTransaction.Kind.CANCELLED) {
                reportLifecycle(context, "exact_cancelled", outcome.detail());
                ExactVectorDiagnostics.transactionCancelled();
                finish(context, false);
                return false;
            }
            if (outcome.kind() == PhysicalCraftingTreeTransaction.Kind.QUARANTINED) {
                quarantine(outcome.detail(), null);
            }
            return true;
        }

        /**
         * 標準AE2 CPUの物理Transactionが待機した理由を、理由の変化ごとに一度だけ記録する。
         * 同一理由を毎tick出さないため、サーバーログを待機状態の証拠として使える。
         */
        private void reportWaitingOutcome(
                Context context,
                PhysicalCraftingTreeTransaction.TickOutcome outcome,
                int operationBudget) {
            if (outcome.kind() != PhysicalCraftingTreeTransaction.Kind.WAITING) {
                clearWaitingReport();
                return;
            }
            reportWaitingReason(context, outcome.detail(), operationBudget);
        }

        /**
         * Issue #125: 標準AE2 CPUが進めない区間の理由を、状態変化ごとに診断ログへ出す。
         * 同じ理由が続く間は再出力せず、次の状態遷移を新しいイベントとして記録する。
         */
        private void reportWaitingReason(
                Context context,
                String rawReason,
                int operationBudget) {
            // 診断全体またはstall診断が無効なら、待機イベントだけを残さない。
            if (!ACOConfig.logCraftingDecisionFlow()
                    || !ACOConfig.logExactExecutionStalls()) {
                return;
            }
            UUID jobId = context.jobId();
            String reason = rawReason == null || rawReason.isBlank()
                    ? "waiting reason was not provided"
                    : rawReason;
            boolean changedReason = !jobId.equals(lastReportedWaitingJobId)
                    || !reason.equals(lastReportedWaitingReason);
            // 同じジョブ・同じ理由は既に記録済みなので、状態が変わるまで再出力しない。
            if (!changedReason) {
                return;
            }
            lastReportedWaitingJobId = jobId;
            lastReportedWaitingReason = reason;
            PhysicalCraftingTreeTransaction.ExecutionDiagnostics diagnostics = transaction == null
                    ? null
                    : transaction.executionDiagnostics();
            BigInteger exactRemaining = context.exactJob().aco$getExactRemainingOutput();
            AE2CraftingOptimizer.LOGGER.debug(
                    "ACO-DIAG event=exact_waiting jobId={} cpu={} transactionId={} state={} stepId={} "
                            + "patternId={} receiptState={} reason={} operationBudget={} consumedOperations={} "
                            + "remainingOperations={} remainingPhysicalSteps={} finalOutputRemaining={}",
                    jobId,
                    stableKey(),
                    transaction == null ? "not-started" : transaction.transactionId(),
                    transaction == null ? "NOT_STARTED" : transaction.state(),
                    diagnostics == null ? "not-started" : diagnostics.activeStep(),
                    diagnostics == null ? "not-started" : diagnostics.patternId(),
                    diagnostics == null ? "NONE" : diagnostics.receiptState(),
                    reason,
                    operationBudget,
                    transaction == null ? 0 : transaction.lastConsumedOperations(),
                    diagnostics == null ? "unknown" : diagnostics.remainingOperations(),
                    diagnostics == null ? "unknown" : diagnostics.remainingPhysicalSteps(),
                    formatExactAmount(exactRemaining));
        }

        /** exact実行の所有権境界だけを記録し、正常進行中の毎tickログは作らない。 */
        private void reportLifecycle(
                Context context,
                String event,
                String detail) {
            if (!ACOConfig.logCraftingDecisionFlow()) {
                return;
            }
            BigInteger exactRemaining = context.exactJob().aco$getExactRemainingOutput();
            AE2CraftingOptimizer.LOGGER.debug(
                    "ACO-DIAG event={} jobId={} cpu={} transactionId={} state={} "
                            + "finalOutputRemaining={} detail={}",
                    event,
                    context.jobId(),
                    stableKey(),
                    transaction == null ? "not-started" : transaction.transactionId(),
                    transaction == null ? "NOT_STARTED" : transaction.state(),
                    formatExactAmount(exactRemaining),
                    detail == null || detail.isBlank() ? "none" : detail);
        }

        /** 巨大な正確量は全桁を展開せず、long範囲またはbit長だけを出力する。 */
        private static String formatExactAmount(BigInteger amount) {
            if (amount == null) {
                return "none";
            }
            // signed long内なら、GUIや境界試験と直接比較できる実値を残す。
            if (amount.bitLength() <= 63) {
                return amount.toString();
            }
            return "sign=" + amount.signum() + ",bits=" + amount.bitLength();
        }

        private void clearWaitingReport() {
            lastReportedWaitingJobId = null;
            lastReportedWaitingReason = null;
        }

        private Context context() {
            Object job = owner.aco$getPhysicalJob();
            if (!(job instanceof ExactCraftingJobAccess exactJob)
                    || !exactJob.aco$isExactJob()
                    || !(job instanceof CraftingJobTransactionAccess transactionAccess)) {
                return null;
            }
            ExactCraftingJobState state = exactJob.aco$getExactState();
            if (state == null) {
                throw new IllegalStateException("standard AE2 exact job lost its sidecar state");
            }
            return new Context(
                    transactionAccess.aco$getCraftingJobId(),
                    exactJob,
                    state);
        }

        private void restoreOrStart(
                Context context,
                IGrid grid,
                Ae2CompiledCraftingGraphCache.Snapshot graphSnapshot) {
            if (transaction != null && !context.jobId().equals(transactionJobId)) {
                throw new IllegalStateException("physical transaction belongs to another AE2 job");
            }
            if (transaction == null && context.state().hasPhysicalExecution()) {
                transaction = PhysicalCraftingTreeTransaction.load(
                        context.state().physicalExecution());
                if (!transaction.plan().parentJobId().equals(context.jobId())) {
                    throw new IllegalArgumentException(
                            "exact physical execution belongs to another AE2 job");
                }
                transactionJobId = context.jobId();
                reconciledTransactionId = null;
                reportLifecycle(context, "exact_restored", "restored from exact job NBT");
            }
            if (transaction != null) {
                return;
            }
            /* Issue #115: 新規開始が無効でも、開始済みTransactionの復元・取消は上で継続する。 */
            if (!ACOConfig.enableExactBigIntegerPhysicalExecution()) {
                reportWaitingReason(
                        context,
                        "exact physical execution is disabled by config",
                        0);
                reportLifecycle(
                        context,
                        "exact_declined",
                        "exact physical execution is disabled by config");
                finish(context, false);
                return;
            }
            // 入力所有権取得前の世代不一致だけは、同じAE2 Jobを通常取消経路で閉じられる。
            if (isStale(context.state(), graphSnapshot)) {
                reportLifecycle(
                        context,
                        "exact_declined",
                        "planning generations no longer match the exact job");
                finish(context, false);
                return;
            }
            PreparedVectorBatch plan = prepare(context.jobId(), context.state(), graphSnapshot);
            PhysicalPlanSupport support = physicalPlanSupport(grid, graphSnapshot, plan);
            if (!support.ready()) {
                reportWaitingReason(context, support.reason(), 0);
                if (support.retryable()) {
                    return;
                }
                BigIntegerPlanDiagnostics.record(
                        BigIntegerPlanDeclineReason.SUBMISSION_BACKING_MISSING,
                        context.state().requestedKey().getId().toString(),
                        context.state().requestedAmount(),
                        context.state().patternGeneration(),
                        context.state().recipeGeneration(),
                        support.reason());
                AE2CraftingOptimizer.LOGGER.warn(
                        "Declined standard AE2 exact job before physical ownership: jobId={}, cpu={}, reason={}",
                        context.jobId(),
                        stableKey(),
                        support.reason());
                reportLifecycle(context, "exact_declined", support.reason());
                finish(context, false);
                return;
            }
            ExactVectorGridTickBudget startBudget = ExactVectorGridTickBudget.forGrid(grid);
            if (!startBudget.tryStart()) {
                ExactVectorDiagnostics.startBudgetDeferred();
                return;
            }
            PhysicalCraftingTreeTransaction created = PhysicalCraftingTreeTransaction.create(
                    plan,
                    PhysicalCraftingTreeTransaction.capturePatternAccounting(
                            plan,
                            graphSnapshot,
                            owner.aco$getPhysicalLevel()));
            validate(context, created.accountingSnapshot(graphSnapshot, owner.aco$getPhysicalLevel()));
            context.state().beginPhysicalExecution(created.save());
            transaction = created;
            transactionJobId = context.jobId();
            owner.aco$markPhysicalOwnerDirty();
            ExactVectorDiagnostics.planPrepared();
            ExactVectorDiagnostics.transactionStarted(
                    com.syaru.ae2craftingoptimizer.api.vector.VectorResourceMode.NETWORK_STORAGE);
            reportLifecycle(context, "exact_started", "physical ownership acquired");
        }

        private PreparedVectorBatch prepare(
                UUID jobId,
                ExactCraftingJobState state,
                Ae2CompiledCraftingGraphCache.Snapshot graphSnapshot) {
            long patternGeneration = ProviderPatternGenerationTracker.generation();
            long recipeGeneration = RecipeGenerationTracker.generation();
            int maximumBits = ACOConfig.getBigIntegerMaximumBits();
            PreparedVectorBatch plan;
            if (state.selectedBranch().isPresent()) {
                plan = com.syaru.ae2craftingoptimizer.engine.SelectedBranchPhysicalPlan.forJob(
                        state.selectedBranch().orElseThrow(), jobId);
                com.syaru.ae2craftingoptimizer.engine.SelectedBranchPhysicalPlan.validateBindings(
                        plan, graphSnapshot::pattern, owner.aco$getPhysicalLevel(), maximumBits);
            } else {
                CompiledRootProgram<AEKey> program = graphSnapshot.rootProgram(state.requestedKey())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "standard AE2 exact CPU root program is unavailable"));
                if (!state.programFingerprint().equals(
                        Ae2BigCraftingPlanFactory.programFingerprint(program))) {
                    throw new IllegalArgumentException("standard AE2 exact CPU fingerprint changed");
                }
                CompiledRootProgram.BigInventorySnapshot<AEKey> inventory =
                        program.captureBigInventory(
                                key -> state.plannedInventory().getOrDefault(key, BigInteger.ZERO),
                                maximumBits);
                plan = VectorBatchPlanner.prepare(
                        UUID.randomUUID(),
                        jobId,
                        program,
                        inventory,
                        state.requestedAmount(),
                        state.programFingerprint(),
                        patternGeneration,
                        recipeGeneration,
                        maximumBits);
            }
            VectorBatchPlanValidator.validate(
                    plan,
                    maximumBits,
                    ACOConfig.getExactVectorMaximumPatternNodes(),
                    ACOConfig.getExactVectorMaximumInputKeys(),
                    ACOConfig.getExactVectorMaximumOutputKeys());
            if (ProviderPatternGenerationTracker.generation() != patternGeneration
                    || RecipeGenerationTracker.generation() != recipeGeneration) {
                throw new IllegalStateException(
                        "standard AE2 exact graph changed while preparing its physical plan");
            }
            return plan;
        }

        private PhysicalPlanSupport physicalPlanSupport(
                IGrid grid,
                Ae2CompiledCraftingGraphCache.Snapshot snapshot,
                PreparedVectorBatch plan) {
            if (!(grid.getCraftingService() instanceof CraftingService service)) {
                return PhysicalPlanSupport.unsupported(
                        "AE2 CraftingService is unavailable for exact physical execution");
            }
            // 全固有Patternについて、決定的作業台式と永続物理Targetを開始前に証明する。
            for (var step : plan.craftingSteps()) {
                IPatternDetails pattern = snapshot.pattern(step.patternId());
                if (pattern == null
                        || ExactPatternFormula.tryCreate(
                                        pattern,
                                        owner.aco$getPhysicalLevel(),
                                        step.selectedInputs())
                                .isEmpty()) {
                    return PhysicalPlanSupport.unsupported(
                            "pattern has no deterministic crafting-table formula: "
                                    + step.patternId());
                }
                CraftingTableBatchTargetResolver.Resolution resolution =
                        CraftingTableBatchTargetResolver.resolve(
                        service,
                        pattern,
                        owner.aco$getPhysicalLevel());
                if (!resolution.ready()) {
                    return resolution.sawUnloadedTarget()
                            ? PhysicalPlanSupport.retryable(resolution.waitReason())
                            : PhysicalPlanSupport.unsupported(resolution.waitReason());
                }
            }
            return PhysicalPlanSupport.available();
        }

        private void validate(
                Context context,
                PhysicalCraftingTreeTransaction.AccountingSnapshot accounting) {
            if (!accounting.plannedPatternDefinitions().equals(context.state().taskTotals())
                    || !context.state().initialWaiting().isEmpty()) {
                throw new IllegalArgumentException(
                        "physical plan does not match standard AE2 exact-job accounting");
            }
        }

        private void reconcile(
                Context context,
                Ae2CompiledCraftingGraphCache.Snapshot graphSnapshot) {
            PhysicalCraftingTreeTransaction.AccountingSnapshot accounting =
                    transaction.accountingSnapshot(graphSnapshot, owner.aco$getPhysicalLevel());
            validate(context, accounting);
            BigInteger remainingOutput = accounting.finalOutputReturned()
                    ? BigInteger.ZERO
                    : context.state().requestedAmount();
            context.exactJob().aco$reconcileExactAccounting(
                    accounting.dispatchedPatternDefinitions(),
                    accounting.introducedOutputs(),
                    accounting.creditedOutputs(),
                    remainingOutput);
            BigInteger exactRemaining = context.exactJob().aco$getExactRemainingOutput();
            owner.aco$updatePhysicalOutput(exactRemaining.signum() == 0
                    ? null
                    : new GenericStack(
                            context.state().requestedKey(),
                            ExactCraftingJobLedger.saturatedLong(exactRemaining)));
        }

        private boolean isStale(
                ExactCraftingJobState state,
                Ae2CompiledCraftingGraphCache.Snapshot graphSnapshot) {
            long patternGeneration = ProviderPatternGenerationTracker.generation();
            long recipeGeneration = RecipeGenerationTracker.generation();
            if (PlanningRuntimeEpoch.current().equals(state.planningEpoch())
                    && state.patternGeneration() == patternGeneration
                    && state.recipeGeneration() == recipeGeneration) {
                return false;
            }
            if (revalidatedPrograms.contains(
                    patternGeneration,
                    recipeGeneration,
                    state.programFingerprint())) {
                return false;
            }
            boolean matches;
            if (state.selectedBranch().isPresent()) {
                try {
                    com.syaru.ae2craftingoptimizer.engine.SelectedBranchPhysicalPlan.validateBindings(
                            state.selectedBranch().orElseThrow(), graphSnapshot::pattern,
                            owner.aco$getPhysicalLevel(), ACOConfig.getBigIntegerMaximumBits());
                    matches = true;
                } catch (RuntimeException invalid) {
                    matches = false;
                }
            } else {
                CompiledRootProgram<AEKey> current = graphSnapshot.rootProgram(state.requestedKey())
                        .orElse(null);
                matches = current != null
                        && state.programFingerprint().equals(
                                Ae2BigCraftingPlanFactory.programFingerprint(current));
            }
            if (matches) {
                revalidatedPrograms.record(
                        patternGeneration,
                        recipeGeneration,
                        state.programFingerprint());
                ExactVectorDiagnostics.fingerprintRevalidated();
            }
            return !matches;
        }

        private void finish(Context context, boolean successful) {
            owner.aco$finishPhysicalJob(successful);
            transaction = null;
            transactionJobId = null;
            lastExactJob = null;
            owner.aco$markPhysicalOwnerDirty();
        }

        private void quarantine(String detail, Throwable failure) {
            String checked = detail == null || detail.isBlank()
                    ? "unknown standard AE2 exact-job failure"
                    : detail;
            if (transaction != null) {
                transaction.quarantineForAccounting(checked);
            }
            if (lastExactJob != null && lastExactJob.aco$getExactState() != null) {
                ExactCraftingJobState state = lastExactJob.aco$getExactState();
                if (transaction != null && state.hasPhysicalExecution()) {
                    state.updatePhysicalExecution(transaction.save());
                }
                state.quarantine();
                owner.aco$markPhysicalOwnerDirty();
            }
            ExactVectorDiagnostics.transactionQuarantined();
            BigInteger exactRemaining = lastExactJob == null
                    ? null
                    : lastExactJob.aco$getExactRemainingOutput();
            if (failure == null) {
                AE2CraftingOptimizer.LOGGER.error(
                        "ACO-DIAG event=exact_quarantined jobId={} cpu={} transactionId={} state={} "
                                + "finalOutputRemaining={} detail={}",
                        transactionJobId == null ? "<unknown>" : transactionJobId,
                        stableKey(),
                        transaction == null ? "not-started" : transaction.transactionId(),
                        transaction == null ? "NOT_STARTED" : transaction.state(),
                        formatExactAmount(exactRemaining),
                        checked);
            } else {
                AE2CraftingOptimizer.LOGGER.error(
                        "ACO-DIAG event=exact_quarantined jobId={} cpu={} transactionId={} state={} "
                                + "finalOutputRemaining={} detail={}",
                        transactionJobId == null ? "<unknown>" : transactionJobId,
                        stableKey(),
                        transaction == null ? "not-started" : transaction.transactionId(),
                        transaction == null ? "NOT_STARTED" : transaction.state(),
                        formatExactAmount(exactRemaining),
                        checked,
                        failure);
            }
        }

        private void close() {
            transaction = null;
            transactionJobId = null;
            lastExactJob = null;
        }

        private record PhysicalPlanSupport(
                boolean ready,
                boolean retryable,
                String reason) {
            private PhysicalPlanSupport {
                Objects.requireNonNull(reason, "reason");
            }

            private static PhysicalPlanSupport available() {
                return new PhysicalPlanSupport(true, false, "");
            }

            private static PhysicalPlanSupport retryable(String reason) {
                return new PhysicalPlanSupport(false, true, reason);
            }

            private static PhysicalPlanSupport unsupported(String reason) {
                return new PhysicalPlanSupport(false, false, reason);
            }
        }
    }

    private record StandardOwner(CraftingCPUCluster cluster) implements PhysicalCraftingCpuOwner {
        public net.minecraft.world.level.Level aco$getPhysicalLevel() { return cluster.getLevel(); }
        public IGrid aco$getPhysicalGrid() { return cluster.getGrid(); }
        public appeng.api.networking.security.IActionSource aco$getPhysicalSource() { return cluster.getSrc(); }
        public boolean aco$isPhysicalOwnerDestroyed() { return cluster.isDestroyed(); }
        public boolean aco$isPhysicalOwnerActive() { return cluster.isActive(); }
        public String aco$getPhysicalOwnerKey() { return Long.toString(cluster.getBoundsMin().asLong()); }
        public Object aco$getPhysicalJob() {
            return ((CraftingLogicTransactionAccess) (Object) cluster.craftingLogic).aco$getExecutingJob();
        }
        public void aco$updatePhysicalOutput(GenericStack output) { cluster.updateOutput(output); }
        public void aco$markPhysicalOwnerDirty() { cluster.markDirty(); }
        public void aco$finishPhysicalJob(boolean successful) {
            ((ExactCraftingLogicAccess) (Object) cluster.craftingLogic).aco$finishExactJob(successful);
            cluster.updateOutput(null);
        }
    }

    private record Context(
            UUID jobId,
            ExactCraftingJobAccess exactJob,
            ExactCraftingJobState state) {
    }
}
