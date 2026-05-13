package com.yu.replica.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * PBFT 客户端请求实体（客户端向节点发送的原始请求）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClientRequest {

    private String requestId;       // 请求唯一标识（用于追踪）

    private String clientId;        // 客户端ID（用于节点识别）

    private String requestContent;  // 请求业务内容（如转账、查询等）

    private long startTime;

    //节点下标
    private int index;

    /** 当前视图下的主节点下标（客户端或 NEW-VIEW 更新） */
    private int primaryIndex;

    private int sequence;

    /**
     * 触发视图转换时记录的卸任主节点下标，随 VIEW-CHANGE / NEW-VIEW 传播，
     * 供各副本在相同视图边界上统一执行声誉治理状态机。
     */
    private int viewTransitionOutgoingPrimaryIndex;
}
