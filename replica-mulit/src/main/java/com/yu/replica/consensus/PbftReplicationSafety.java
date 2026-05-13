package com.yu.replica.consensus;

/**
 * PBFT 经典安全条件：副本总数需满足 {@code n > 3f}（等价于能够容忍 {@code f} 个拜占庭节点）。
 */
public final class PbftReplicationSafety {

    private PbftReplicationSafety() {
    }

    public static boolean isValidByzantineQuorum(int totalReplicas, int byzantineFaultBound) {
        return totalReplicas > 0 && byzantineFaultBound >= 0 && totalReplicas > 3 * byzantineFaultBound;
    }
}
