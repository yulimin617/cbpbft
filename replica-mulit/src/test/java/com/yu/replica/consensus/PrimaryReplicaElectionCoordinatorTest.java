package com.yu.replica.consensus;

import com.yu.replica.common.ReplicaNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PrimaryReplicaElectionCoordinator} 的确定性状态迁移单测（不依赖 Spring 容器）。
 */
class PrimaryReplicaElectionCoordinatorTest {

    private PrimaryReplicaElectionCoordinator coordinator;

    @BeforeEach
    void setUp() {
        coordinator = new PrimaryReplicaElectionCoordinator();
    }

    @Test
    void peekAndCommitProduceSameNextPrimaryInPhaseOne() {
        int n = 4;
        int f = 1;
        coordinator.initializeFromCluster(n, f, buildHomogeneousCluster(n));

        int outgoing = 0;
        int peeked = coordinator.peekNextPrimaryAfterOutgoingReplica(outgoing);
        coordinator.commitViewTransitionIfNew(1, outgoing, peeked);
        assertEquals(1, peeked);

        int peeked2 = coordinator.peekNextPrimaryAfterOutgoingReplica(1);
        coordinator.commitViewTransitionIfNew(2, 1, peeked2);
        assertEquals(2, peeked2);
    }

    @Test
    void phaseTwoEliminatesLowestCdReplicasAfterFullSurvivorRotation() {
        int n = 4;
        int f = 1;
        List<ReplicaNode> nodes = buildHomogeneousCluster(n);
        nodes.get(0).setCd(100);
        nodes.get(1).setCd(10);
        nodes.get(2).setCd(20);
        nodes.get(3).setCd(30);
        coordinator.initializeFromCluster(n, f, nodes);

        for (int i = 0; i < n; i++) {
            coordinator.commitViewTransitionIfNew(i + 1, i, coordinator.peekNextPrimaryAfterOutgoingReplica(i));
        }
        assertEquals(ReputationOrchestrationPhase.PHASE_TWO_RANKED_SURVIVOR_ROTATION,
                coordinator.captureSnapshot().phase());

        for (int i = 0; i < n; i++) {
            int outgoing = i;
            int next = coordinator.peekNextPrimaryAfterOutgoingReplica(outgoing);
            coordinator.commitViewTransitionIfNew(100 + i, outgoing, next);
        }

        assertTrue(coordinator.isEliminatedFromPrimarySelection(1),
                "cd 最低的副本应被剥夺主节点资格");
    }

    private static List<ReplicaNode> buildHomogeneousCluster(int n) {
        List<ReplicaNode> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ReplicaNode node = new ReplicaNode();
            node.setIndex(i);
            node.setRp(0);
            node.setCd(0);
            node.setPrimary(i == 0);
            node.setByzantine(false);
            list.add(node);
        }
        return list;
    }
}
