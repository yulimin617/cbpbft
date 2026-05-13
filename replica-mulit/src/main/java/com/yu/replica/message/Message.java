package com.yu.replica.message;

import com.yu.replica.request.ClientRequest;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * PBFT共识消息实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Message implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 消息类型
    public int type;

    // 视图编号（视图转换时递增）
    public int view;

    // 请求序列号（保证请求顺序）
    public int sequence;

    // 节点下标
    public int index;

    public Integer primaryIndex;

    // 消息哈希
    public String hash;

    // 签名
    public String signature;

    public String clientId;

    private ClientRequest clientRequest;

    public Message(int type, int view, int sequence, int index, Integer primaryIndex, String clientId, ClientRequest clientRequest, String signature){
        this.type = type;
        this.view = view;
        this.sequence = sequence;
        this.index = index;
        this.primaryIndex = primaryIndex;
        this.clientId = clientId;
        this.clientRequest = clientRequest;
        hash = "";
        this.signature = signature;
    }
}
