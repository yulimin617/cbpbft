package com.yu.replica.consensus;

/**
 * 声誉驱动的两阶段主节点轮换治理阶段。
 * <p>
 * 第一阶段：保证所有副本在公平轮询下都至少担任过一次主节点，用于冷启动期的公平性探索。
 * 第二阶段：在全员担任过主节点后，引入基于提交区块数（cd）的末位淘汰，仅影响主节点资格，不影响共识投票权。
 * </p>
 */
public enum ReputationOrchestrationPhase {

    /**
     * 全节点轮询主节点，直到每个节点都至少担任过一轮主节点。
     */
    PHASE_ONE_FAIR_FULL_ROTATION,

    /**
     * 在存活（未被剥夺主节点资格）的副本集合内轮询；每完成一轮全员主节点经历后，淘汰 cd 最低的 f 个节点的主节点资格。
     */
    PHASE_TWO_RANKED_SURVIVOR_ROTATION
}
