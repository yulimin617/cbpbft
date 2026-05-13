package com.yu.replica.controller;

import com.yu.replica.consensus.PrimaryReplicaElectionCoordinator;
import com.yu.replica.request.ClientRequest;
import com.yu.replica.request.NodeConfigurationMessage;
import com.yu.replica.common.Replica;
import com.yu.replica.message.Message;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/pbft/replica")
@Slf4j
public class ReplicaController {

    @Resource
    private Replica replica;

    @PostMapping("/receive/request")
    public String receiveRequest(@RequestBody ClientRequest clientRequest){
        replica.receiveRequest(clientRequest);
        return "节点接收请求成功";
    }

    @PostMapping("/receive/prePrepareMessage")
    public String receivePrePrepareMessage(@RequestBody Message message){
        replica.receivePrePrepareMessage(message);
        return "节点接收预准备消息成功，发送准备消息";
    }

    @PostMapping("/receive/prepareMessage")
    public String receivePrepareMessage(@RequestBody Message message){
        replica.receivePrepareMessage(message);
        return "节点接收准备消息成功，发送提交消息";
    }

    @PostMapping("/receive/commitMessage")
    public String receiveCommitMessage(@RequestBody Message message){
        replica.receiveCommitMessage(message);
        return "节点接收提交消息成功，节点发送回复消息";
    }

    @PostMapping("/trigger/viewChange")
    public String triggerViewChange(@RequestBody ClientRequest clientRequest){
        replica.triggerViewChange(clientRequest);
        return "触发视图转换";
    }

    @PostMapping("/receive/viewChangeMessage")
    public String receiveViewChangeMessage(@RequestBody Message message){
        replica.receiveViewChangeMessage(message);
        return "视图转换";
    }

    @PostMapping("/receive/newViewMessage")
    public String receiveNewViewMessage(@RequestBody Message message){
        replica.receiveNewViewMessage(message);
        return "视图转换成功";
    }

    @PostMapping("/sync/config")
    public String syncConfig(@RequestBody NodeConfigurationMessage pbftNodeConfigRequest){
        replica.syncConfig(pbftNodeConfigRequest);
        return "节点配置同步成功";
    }

    /**
     * 查询本节点维护的声誉治理向量与阶段（便于实验与演示）。
     */
    @GetMapping("/consensus/governance/snapshot")
    public PrimaryReplicaElectionCoordinator.ClusterGovernanceSnapshot governanceSnapshot() {
        return replica.getGovernanceSnapshot();
    }

}
