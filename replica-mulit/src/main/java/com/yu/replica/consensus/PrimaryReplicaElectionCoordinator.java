package com.yu.replica.consensus;

import com.yu.replica.common.ReplicaNode;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 主节点选举与声誉治理协调器：在标准 PBFT 视图转换之前，完成两阶段公平轮换与基于 cd 的末位淘汰，
 * 并在候选集合上按 rp 降序构造循环顺序，实现“按声誉排序的轮询”（rp 高者在轮换序列中更靠前）。
 * <p>
 * 为保证与 PBFT 流程一致，本类区分两类操作：
 * <ul>
 *     <li>{@link #peekNextPrimaryAfterOutgoingReplica(int)}：在触发视图转换消息时使用，对内存快照做推演，不修改真实状态。</li>
 *     <li>{@link #commitViewTransitionIfNew(int, int, int)}：在全网达成 NEW-VIEW 后调用，真正推进治理状态，且具备幂等性。</li>
 * </ul>
 * 该设计面向教学与仿真：诚实副本需以相同顺序处理提交与视图事件，从而使本地治理状态保持一致。
 * </p>
 */
@Slf4j
@Component
public class PrimaryReplicaElectionCoordinator {

    private final Object mutex = new Object();

    private int clusterSize;
    private int byzantineFaultBound;

    private int[] replicaReputationPoints;
    private long[] replicaCommittedBlockCounts;

    @Getter
    private ReputationOrchestrationPhase currentPhase = ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION;

    private boolean[] hasCompletedPrimaryDutyInPhaseOne;
    private boolean[] eliminatedFromPrimarySelectionOnly;
    private boolean[] phaseTwoSurvivorServedPrimaryInCurrentEpoch;

    /** 与 PBFT 视图号对齐，避免重复应用同一视图的治理迁移 */
    private int lastGovernanceCommittedConsensusView = -1;

    /**
     * 在同步集群配置时初始化声誉向量与阶段标记。
     */
    public void initializeFromCluster(int totalReplicas, int faultBound, List<ReplicaNode> replicaNodes) {
        synchronized (mutex) {
            this.clusterSize = totalReplicas;
            this.byzantineFaultBound = faultBound;
            this.replicaReputationPoints = new int[totalReplicas];
            this.replicaCommittedBlockCounts = new long[totalReplicas];
            this.hasCompletedPrimaryDutyInPhaseOne = new boolean[totalReplicas];
            this.eliminatedFromPrimarySelectionOnly = new boolean[totalReplicas];
            this.phaseTwoSurvivorServedPrimaryInCurrentEpoch = new boolean[totalReplicas];
            this.currentPhase = ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION;
            this.lastGovernanceCommittedConsensusView = -1;

            for (int i = 0; i < totalReplicas; i++) {
                ReplicaNode node = replicaNodes.get(i);
                replicaReputationPoints[i] = node.getRp();
                replicaCommittedBlockCounts[i] = node.getCd();
            }
            log.info("集群声誉治理状态已初始化 | N={} | f={} | 初始阶段={}", totalReplicas, faultBound, currentPhase);
        }
    }

    /**
     * 当本地副本对某序列号达成提交仲裁时调用：累积提交区块计数 cd，并微调 rp。
     */
    public void recordLocalSuccessfulCommit(int localReplicaIndex, int primaryIndexOfThisRequest) {
        synchronized (mutex) {
            if (!indicesValid(localReplicaIndex)) {
                return;
            }
            replicaCommittedBlockCounts[localReplicaIndex]++;
            replicaReputationPoints[localReplicaIndex] += PbftConsensusConstants.REPUTATION_BONUS_ON_LOCAL_COMMIT;
            if (indicesValid(primaryIndexOfThisRequest) && primaryIndexOfThisRequest != localReplicaIndex) {
                replicaReputationPoints[primaryIndexOfThisRequest] += 1;
            }
            log.debug("提交记账 | 本地副本={} | 主节点={} | cd[{}]={} | rp[{}]={}",
                    localReplicaIndex, primaryIndexOfThisRequest,
                    localReplicaIndex, replicaCommittedBlockCounts[localReplicaIndex],
                    localReplicaIndex, replicaReputationPoints[localReplicaIndex]);
        }
    }

    /**
     * 在发送 VIEW-CHANGE 之前调用：基于当前已提交状态做一次性推演，得到下一主节点，但不修改真实治理向量。
     */
    public int peekNextPrimaryAfterOutgoingReplica(int outgoingPrimaryIndex) {
        synchronized (mutex) {
            GovernanceMutableState scratch = new GovernanceMutableState(
                    clusterSize,
                    byzantineFaultBound,
                    currentPhase,
                    copyArray(replicaReputationPoints),
                    copyArray(replicaCommittedBlockCounts),
                    copyArray(hasCompletedPrimaryDutyInPhaseOne),
                    copyArray(eliminatedFromPrimarySelectionOnly),
                    copyArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch)
            );
            scratch.applyPreViewChangeGovernance(outgoingPrimaryIndex);
            int next = scratch.computeNextPrimaryIndex(outgoingPrimaryIndex);
            log.info("推演下一主节点（未提交）| 卸任={} | 下一={} | 推演阶段={}", outgoingPrimaryIndex, next, scratch.phase);
            return next;
        }
    }

    /**
     * 在收到 NEW-VIEW 后调用：对真实治理状态做一次性提交；同一视图号只会生效一次。
     *
     * @param consensusViewNumber   PBFT 视图编号
     * @param outgoingPrimaryIndex 卸任主节点下标（由客户端请求携带）
     * @param announcedNextPrimary  NEW-VIEW 发送方（宣布的新主节点）下标
     */
    public void commitViewTransitionIfNew(int consensusViewNumber, int outgoingPrimaryIndex, int announcedNextPrimary) {
        synchronized (mutex) {
            if (consensusViewNumber <= lastGovernanceCommittedConsensusView) {
                log.debug("跳过重复治理提交 | 视图={} | 上次已应用视图={}", consensusViewNumber, lastGovernanceCommittedConsensusView);
                return;
            }
            if (!indicesValid(outgoingPrimaryIndex)) {
                return;
            }
            applyPreViewChangeGovernance(outgoingPrimaryIndex);
            int computed = computeNextPrimaryIndex(outgoingPrimaryIndex);
            if (computed != announcedNextPrimary) {
                log.warn("宣布的新主节点与本地推演不一致 | 宣布={} | 本地计算={} | 可能存在拜占庭或状态漂移",
                        announcedNextPrimary, computed);
            }
            lastGovernanceCommittedConsensusView = consensusViewNumber;
            log.info("治理状态已随 NEW-VIEW 提交 | 视图={} | 卸任={} | 宣布的新主={} | 阶段={} | 淘汰掩码={}",
                    consensusViewNumber, outgoingPrimaryIndex, announcedNextPrimary, currentPhase, eliminationMaskSummary());
        }
    }

    public boolean isEliminatedFromPrimarySelection(int replicaIndex) {
        synchronized (mutex) {
            return indicesValid(replicaIndex) && eliminatedFromPrimarySelectionOnly[replicaIndex];
        }
    }

    /**
     * 将协调器中的 rp/cd 写回节点列表，便于管理与观测。
     */
    public void pushMetricsOntoReplicaNodes(List<ReplicaNode> replicaNodes) {
        synchronized (mutex) {
            for (int i = 0; i < replicaNodes.size() && i < clusterSize; i++) {
                ReplicaNode node = replicaNodes.get(i);
                node.setRp(replicaReputationPoints[i]);
                node.setCd(replicaCommittedBlockCounts[i]);
            }
        }
    }

    public ClusterGovernanceSnapshot captureSnapshot() {
        synchronized (mutex) {
            if (clusterSize <= 0) {
                return new ClusterGovernanceSnapshot(
                        0, 0, currentPhase, lastGovernanceCommittedConsensusView,
                        new int[0], new long[0], new boolean[0], new boolean[0], new boolean[0]);
            }
            return new ClusterGovernanceSnapshot(
                    clusterSize,
                    byzantineFaultBound,
                    currentPhase,
                    lastGovernanceCommittedConsensusView,
                    copyArray(replicaReputationPoints),
                    copyArray(replicaCommittedBlockCounts),
                    copyArray(hasCompletedPrimaryDutyInPhaseOne),
                    copyArray(eliminatedFromPrimarySelectionOnly),
                    copyArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch)
            );
        }
    }

    private void applyPreViewChangeGovernance(int outgoingPrimaryIndex) {
        replicaReputationPoints[outgoingPrimaryIndex] += PbftConsensusConstants.REPUTATION_BONUS_PRIMARY_PER_VIEW;

        if (currentPhase == ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION) {
            hasCompletedPrimaryDutyInPhaseOne[outgoingPrimaryIndex] = true;
            if (allTrue(hasCompletedPrimaryDutyInPhaseOne)) {
                transitionToPhaseTwo();
            }
        } else {
            if (!eliminatedFromPrimarySelectionOnly[outgoingPrimaryIndex]) {
                phaseTwoSurvivorServedPrimaryInCurrentEpoch[outgoingPrimaryIndex] = true;
            }
            if (allSurvivorsServedCurrentEpoch()) {
                runEliminationRound();
            }
        }
    }

    private int computeNextPrimaryIndex(int outgoingPrimaryIndex) {
        List<Integer> eligible = buildEligiblePrimaryIndices();
        if (eligible.isEmpty()) {
            resetGovernanceToPhaseOne("候选主节点集合为空，触发第一阶段复原");
            eligible = buildEligiblePrimaryIndices();
        }
        List<Integer> rotationOrder = sortByReputationDescThenIndex(eligible);
        int position = -1;
        for (int i = 0; i < rotationOrder.size(); i++) {
            if (rotationOrder.get(i) == outgoingPrimaryIndex) {
                position = i;
                break;
            }
        }
        if (position < 0) {
            position = findFallbackPosition(outgoingPrimaryIndex, rotationOrder);
        }
        return rotationOrder.get((position + 1) % rotationOrder.size());
    }

    private void transitionToPhaseTwo() {
        currentPhase = ReputationOrchestrationPhase.PHASE_TWO_RANKED_SURVIVOR_ROTATION;
        clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);
        log.info("全部副本已在第一阶段担任过主节点，进入第二阶段（带 cd 末位淘汰的幸存者轮换）");
    }

    private void runEliminationRound() {
        List<Integer> survivors = new ArrayList<>();
        for (int i = 0; i < clusterSize; i++) {
            if (!eliminatedFromPrimarySelectionOnly[i]) {
                survivors.add(i);
            }
        }
        survivors.sort(Comparator
                .comparingLong((Integer idx) -> replicaCommittedBlockCounts[idx])
                .thenComparingInt(i -> i));

        int cut = Math.min(byzantineFaultBound, survivors.size());
        for (int k = 0; k < cut; k++) {
            int victim = survivors.get(k);
            eliminatedFromPrimarySelectionOnly[victim] = true;
            log.warn("第二阶段淘汰主节点资格 | 副本下标={} | cd={} | （仍可参与 Prepare/Commit）",
                    victim, replicaCommittedBlockCounts[victim]);
        }
        clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);

        if (countEliminated() >= clusterSize) {
            resetGovernanceToPhaseOne("全部副本已被剥夺主节点资格，复原至第一阶段");
        }
    }

    private void resetGovernanceToPhaseOne(String reason) {
        log.warn("声誉治理复原 | 原因={}", reason);
        currentPhase = ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION;
        clearBooleanArray(hasCompletedPrimaryDutyInPhaseOne);
        clearBooleanArray(eliminatedFromPrimarySelectionOnly);
        clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);
    }

    private List<Integer> buildEligiblePrimaryIndices() {
        List<Integer> eligible = new ArrayList<>();
        for (int i = 0; i < clusterSize; i++) {
            if (!eliminatedFromPrimarySelectionOnly[i]) {
                eligible.add(i);
            }
        }
        return eligible;
    }

    private List<Integer> sortByReputationDescThenIndex(List<Integer> eligible) {
        List<Integer> ordered = new ArrayList<>(eligible);
        ordered.sort(Comparator
                .comparingInt((Integer idx) -> replicaReputationPoints[idx]).reversed()
                .thenComparingInt(i -> i));
        return ordered;
    }

    private boolean allSurvivorsServedCurrentEpoch() {
        for (int i = 0; i < clusterSize; i++) {
            if (eliminatedFromPrimarySelectionOnly[i]) {
                continue;
            }
            if (!phaseTwoSurvivorServedPrimaryInCurrentEpoch[i]) {
                return false;
            }
        }
        return true;
    }

    private int findFallbackPosition(int outgoingPrimaryIndex, List<Integer> rotationOrder) {
        for (int i = 0; i < rotationOrder.size(); i++) {
            if (rotationOrder.get(i) > outgoingPrimaryIndex) {
                return Math.max(0, i - 1);
            }
        }
        return rotationOrder.size() - 1;
    }

    private int countEliminated() {
        int c = 0;
        for (boolean b : eliminatedFromPrimarySelectionOnly) {
            if (b) {
                c++;
            }
        }
        return c;
    }

    private String eliminationMaskSummary() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clusterSize; i++) {
            sb.append(eliminatedFromPrimarySelectionOnly[i] ? '1' : '0');
        }
        return sb.toString();
    }

    private boolean indicesValid(int index) {
        return index >= 0 && index < clusterSize;
    }

    private static boolean allTrue(boolean[] flags) {
        for (boolean flag : flags) {
            if (!flag) {
                return false;
            }
        }
        return true;
    }

    private static void clearBooleanArray(boolean[] arr) {
        for (int i = 0; i < arr.length; i++) {
            arr[i] = false;
        }
    }

    private static int[] copyArray(int[] source) {
        int[] copy = new int[source.length];
        System.arraycopy(source, 0, copy, 0, source.length);
        return copy;
    }

    private static long[] copyArray(long[] source) {
        long[] copy = new long[source.length];
        System.arraycopy(source, 0, copy, 0, source.length);
        return copy;
    }

    private static boolean[] copyArray(boolean[] source) {
        boolean[] copy = new boolean[source.length];
        System.arraycopy(source, 0, copy, 0, source.length);
        return copy;
    }

    /**
     * 与真实字段平行的可推演状态副本，仅在 peek 路径使用。
     */
    private static final class GovernanceMutableState {
        private final int clusterSize;
        private final int byzantineFaultBound;
        private ReputationOrchestrationPhase phase;
        private final int[] replicaReputationPoints;
        private final long[] replicaCommittedBlockCounts;
        private final boolean[] hasCompletedPrimaryDutyInPhaseOne;
        private final boolean[] eliminatedFromPrimarySelectionOnly;
        private final boolean[] phaseTwoSurvivorServedPrimaryInCurrentEpoch;

        private GovernanceMutableState(
                int clusterSize,
                int byzantineFaultBound,
                ReputationOrchestrationPhase phase,
                int[] replicaReputationPoints,
                long[] replicaCommittedBlockCounts,
                boolean[] hasCompletedPrimaryDutyInPhaseOne,
                boolean[] eliminatedFromPrimarySelectionOnly,
                boolean[] phaseTwoSurvivorServedPrimaryInCurrentEpoch) {
            this.clusterSize = clusterSize;
            this.byzantineFaultBound = byzantineFaultBound;
            this.phase = phase;
            this.replicaReputationPoints = replicaReputationPoints;
            this.replicaCommittedBlockCounts = replicaCommittedBlockCounts;
            this.hasCompletedPrimaryDutyInPhaseOne = hasCompletedPrimaryDutyInPhaseOne;
            this.eliminatedFromPrimarySelectionOnly = eliminatedFromPrimarySelectionOnly;
            this.phaseTwoSurvivorServedPrimaryInCurrentEpoch = phaseTwoSurvivorServedPrimaryInCurrentEpoch;
        }

        private void applyPreViewChangeGovernance(int outgoingPrimaryIndex) {
            replicaReputationPoints[outgoingPrimaryIndex] += PbftConsensusConstants.REPUTATION_BONUS_PRIMARY_PER_VIEW;

            if (phase == ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION) {
                hasCompletedPrimaryDutyInPhaseOne[outgoingPrimaryIndex] = true;
                if (allTrue(hasCompletedPrimaryDutyInPhaseOne)) {
                    phase = ReputationOrchestrationPhase.PHASE_TWO_RANKED_SURVIVOR_ROTATION;
                    clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);
                }
            } else {
                if (!eliminatedFromPrimarySelectionOnly[outgoingPrimaryIndex]) {
                    phaseTwoSurvivorServedPrimaryInCurrentEpoch[outgoingPrimaryIndex] = true;
                }
                if (allSurvivorsServedCurrentEpoch()) {
                    runEliminationRound();
                }
            }
        }

        private int computeNextPrimaryIndex(int outgoingPrimaryIndex) {
            List<Integer> eligible = buildEligiblePrimaryIndices();
            if (eligible.isEmpty()) {
                resetGovernanceToPhaseOne();
                eligible = buildEligiblePrimaryIndices();
            }
            List<Integer> rotationOrder = sortByReputationDescThenIndex(eligible);
            int position = -1;
            for (int i = 0; i < rotationOrder.size(); i++) {
                if (rotationOrder.get(i) == outgoingPrimaryIndex) {
                    position = i;
                    break;
                }
            }
            if (position < 0) {
                position = findFallbackPosition(outgoingPrimaryIndex, rotationOrder);
            }
            return rotationOrder.get((position + 1) % rotationOrder.size());
        }

        private void runEliminationRound() {
            List<Integer> survivors = new ArrayList<>();
            for (int i = 0; i < clusterSize; i++) {
                if (!eliminatedFromPrimarySelectionOnly[i]) {
                    survivors.add(i);
                }
            }
            survivors.sort(Comparator
                    .comparingLong((Integer idx) -> replicaCommittedBlockCounts[idx])
                    .thenComparingInt(i -> i));

            int cut = Math.min(byzantineFaultBound, survivors.size());
            for (int k = 0; k < cut; k++) {
                int victim = survivors.get(k);
                eliminatedFromPrimarySelectionOnly[victim] = true;
            }
            clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);

            if (countEliminated() >= clusterSize) {
                resetGovernanceToPhaseOne();
            }
        }

        private void resetGovernanceToPhaseOne() {
            phase = ReputationOrchestrationPhase.PHASE_ONE_FAIR_FULL_ROTATION;
            clearBooleanArray(hasCompletedPrimaryDutyInPhaseOne);
            clearBooleanArray(eliminatedFromPrimarySelectionOnly);
            clearBooleanArray(phaseTwoSurvivorServedPrimaryInCurrentEpoch);
        }

        private List<Integer> buildEligiblePrimaryIndices() {
            List<Integer> eligible = new ArrayList<>();
            for (int i = 0; i < clusterSize; i++) {
                if (!eliminatedFromPrimarySelectionOnly[i]) {
                    eligible.add(i);
                }
            }
            return eligible;
        }

        private List<Integer> sortByReputationDescThenIndex(List<Integer> eligible) {
            List<Integer> ordered = new ArrayList<>(eligible);
            ordered.sort(Comparator
                    .comparingInt((Integer idx) -> replicaReputationPoints[idx]).reversed()
                    .thenComparingInt(i -> i));
            return ordered;
        }

        private boolean allSurvivorsServedCurrentEpoch() {
            for (int i = 0; i < clusterSize; i++) {
                if (eliminatedFromPrimarySelectionOnly[i]) {
                    continue;
                }
                if (!phaseTwoSurvivorServedPrimaryInCurrentEpoch[i]) {
                    return false;
                }
            }
            return true;
        }

        private int findFallbackPosition(int outgoingPrimaryIndex, List<Integer> rotationOrder) {
            for (int i = 0; i < rotationOrder.size(); i++) {
                if (rotationOrder.get(i) > outgoingPrimaryIndex) {
                    return Math.max(0, i - 1);
                }
            }
            return rotationOrder.size() - 1;
        }

        private int countEliminated() {
            int c = 0;
            for (boolean b : eliminatedFromPrimarySelectionOnly) {
                if (b) {
                    c++;
                }
            }
            return c;
        }
    }

    public record ClusterGovernanceSnapshot(
            int clusterSize,
            int byzantineFaultBound,
            ReputationOrchestrationPhase phase,
            int lastGovernanceCommittedConsensusView,
            int[] replicaReputationPoints,
            long[] replicaCommittedBlockCounts,
            boolean[] phaseOnePrimaryCoverage,
            boolean[] eliminatedFromPrimarySelectionOnly,
            boolean[] phaseTwoEpochCoverage
    ) {
    }
}
