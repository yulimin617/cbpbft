package com.yu.replica.request;

import com.yu.replica.common.ReplicaNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 节点配置同步请求（客户端发给节点，同步集群信息）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NodeConfigurationMessage {
    private int curIndex;              // 当前节点下标
    private List<ReplicaNode> replicas;     // 所有节点列表
    private int F;                      // 容错数
    private int N;                      // 节点总数
}
