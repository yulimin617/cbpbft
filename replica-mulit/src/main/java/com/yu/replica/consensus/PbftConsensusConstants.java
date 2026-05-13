package com.yu.replica.consensus;

/**
 * PBFT 与声誉治理相关的常量，集中管理便于调参与论文复现实验。
 */
public final class PbftConsensusConstants {

    private PbftConsensusConstants() {
    }

    /** 主节点顺利完成一轮视图领导后获得的声誉加成（rp） */
    public static final int REPUTATION_BONUS_PRIMARY_PER_VIEW = 12;

    /** 任意副本成功执行一次提交后获得的声誉微增 */
    public static final int REPUTATION_BONUS_ON_LOCAL_COMMIT = 1;
}
