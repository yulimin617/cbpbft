package com.yu.replica.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 副本节点在共识网络中的静态描述信息。
 * <p>
 * {@code rp}（Reputation Points）表示声誉值，用于在视图转换时与主节点轮换次序绑定；
 * {@code cd}（Committed blocks Count）表示该副本已成功执行提交的区块累计次数，用于第二阶段末位淘汰的客观指标。
 * </p>
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReplicaNode {

    /** 节点对外提供 HTTP 服务的基础地址 */
    private String url;

    /** 节点在集群中的逻辑下标，需与 PBFT 消息中的 replica 下标一致 */
    private int index;

    /**
     * 声誉值（Reputation Points）：视图领导与成功提交等行为会累积该值，
     * 在候选主节点集合中按 rp 从高到低确定轮换次序。
     */
    private int rp;

    /**
     * 已成功提交的区块计数（Committed blocks Count）：仅统计本副本本地执行路径，
     * 在第二阶段用于淘汰主节点资格时的排序依据（cd 较低者优先被淘汰出主节点候选）。
     */
    private long cd;

    /** 是否为拜占庭节点（仿真开关） */
    private boolean isByzantine;

    /** 当前是否被标记为主节点（由视图变更逻辑刷新） */
    private boolean isPrimary;

    /** Base64 编码的 RSA 公钥，用于验证消息签名 */
    private String publicKey;
}
