package com.yu.replica.common;

import cn.hutool.core.collection.ConcurrentHashSet;
import com.yu.replica.consensus.PbftReplicationSafety;
import com.yu.replica.consensus.PrimaryReplicaElectionCoordinator;
import com.yu.replica.message.Message;
import com.yu.replica.message.MessageType;
import com.yu.replica.request.ClientRequest;
import com.yu.replica.request.NodeConfigurationMessage;
import com.yu.replica.util.OkHttpUtils;
import com.yu.replica.util.RSAEncryptionUtil;
import jakarta.annotation.Resource;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;


import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * PBFT 副本节点核心类：实现预准备、准备、提交三阶段共识，以及结合声誉治理的视图转换。
 * <p>
 * 视图转换在经典 PBFT 基础上扩展了 {@link PrimaryReplicaElectionCoordinator}：
 * 先通过推演确定下一主节点，再在 NEW-VIEW 达成后统一提交治理状态，保证各副本在相同边界上推进 rp/cd 与淘汰掩码。
 * </p>
 */
@Slf4j
@Component
public class Replica {
    // ========== 节点基础配置 ==========
    /** 自身IP */
    @Getter
    @Setter
    private String IP;

    /** 自身端口 */
    @Value("${server.port}")
    private int port;

    private String clientUrl = "172.19.4.249:8080";

    /** 当前视图编号 */
    private static int view = 0;

    /** 法定人数（2f+1） */
    private static int quorum;

    private static int N;

    private static int F;

    private static int index;

    /** 所有节点信息 */
    private static final List<ReplicaNode> replicas = new CopyOnWriteArrayList<>();

    /** 预准备消息日志，根据下标和序列号进行区别 */
    private static final Map<Integer, ClientRequest> requests = new ConcurrentHashMap<>();

    /** 准备消息计数器（key: 序列号，value: 已收到的准备消息数） */
    private static final Map<Integer, Integer> prepareCounter = new ConcurrentHashMap<>();

    /** 确认消息计数器（key: 序列号，value: 已收到的确认消息数） */
    private static final Map<Integer, Integer> commitCounter = new ConcurrentHashMap<>();

    private static final Map<Integer, Integer> viewChangeCounter = new ConcurrentHashMap<>();

    private static final Set<Integer> responses = new ConcurrentHashSet<>();

    private static final Set<Integer> commitMessages = new ConcurrentHashSet<>();

    private static final Queue<ClientRequest> messageQueue = new ConcurrentLinkedQueue<>();

    //是否拜占庭
    private boolean isByzantine;

    //休眠时间
    private static final int SLEEP_TIME = 100;

    @Resource
    private OkHttpUtils okHttpUtils;

    private final ReentrantLock prepareLock = new ReentrantLock();

    private final ReentrantLock commitLock = new ReentrantLock();

    private final ReentrantLock viewChangeLock = new ReentrantLock();

    private final ExecutorService threadPool = Executors.newFixedThreadPool(10);

    @Resource
    private RSAEncryptionUtil encryptionUtil;

    @Resource
    private PrimaryReplicaElectionCoordinator primaryReplicaElectionCoordinator;

    /**
     * 同步节点配置信息
     */
    public void syncConfig(NodeConfigurationMessage configRequest) {
        replicas.addAll(configRequest.getReplicas());
        N = configRequest.getN();
        F = configRequest.getF();
        index = configRequest.getCurIndex();
        // 计算法定人数（2f+1）
        quorum = ((N - 1) / 3) * 2 + 1;
        if (!PbftReplicationSafety.isValidByzantineQuorum(N, F)) {
            log.warn("集群规模与容错参数不满足 n>3f 的经典 PBFT 安全条件 | N={} | f={}", N, F);
        }
        isByzantine = replicas.get(index).isByzantine();
        primaryReplicaElectionCoordinator.initializeFromCluster(N, F, replicas);
        primaryReplicaElectionCoordinator.pushMetricsOntoReplicaNodes(replicas);
        log.info("节点配置同步成功 | 当前节点信息为: {}", replicas.get(index));
    }

    // ========== 核心共识流程 ==========

    /**
     * 主节点接收客户端请求后，生成预准备消息并广播给所有副本
     */
    public void receiveRequest(ClientRequest clientRequest) {
        int sequence = clientRequest.getSequence();
        if(sequence == 999999){
            messageQueue.add(clientRequest);
            return ;
        }

        if(!requests.containsKey(sequence)) {
            requests.put(sequence, clientRequest);
        }

        if (!isPrimaryNode()) {
            return;
        }

        if(isByzantine){
            try {
                log.info("拜占庭节点开始攻击");
                Thread.sleep(SLEEP_TIME);
            } catch (InterruptedException e) {
                log.error("拜占庭操作被打断", e);
            }
        }

        String signature = encryptionUtil.signMessage(clientRequest.toString());
        Message prePrepareMsg = new Message(MessageType.PREPREPARE, view, sequence,
                index, index, clientRequest.getClientId(), clientRequest, signature);
        log.info("序列号为：{}的节点生成prePrepare消息", sequence);
        broadcastMessage(prePrepareMsg, "/pbft/replica/receive/prePrepareMessage", true);
    }

    /**
     * 2. 准备阶段（副本节点执行）
     * 副本接收预准备消息后，验证并广播准备消息
     */
    public void receivePrePrepareMessage(Message prePrepareMsg) {
        int sequence = prePrepareMsg.getSequence();

        if(!verifyMessage(MessageType.PREPREPARE, prePrepareMsg)){
            log.error("预准备消息验证失败");
            return ;
        }

        if(!requests.containsKey(sequence)){
            requests.put(sequence, prePrepareMsg.getClientRequest());
        }

        // 1. 验证预准备消息
//        if (!validateMessage(prePrepareMsg)) {
//            log.error("预准备消息验证失败 | 消息ID：{} | 序列号：{}",
//                    prePrepareMsg.getMessageId(), sequenceNumber);
//            return;
//        }
        //生成准备消息
        String signature = encryptionUtil.signMessage(prePrepareMsg.getClientRequest().toString());
        Message prepareMsg = new Message(MessageType.PREPARE, prePrepareMsg.getView(), sequence,
                index, prePrepareMsg.getPrimaryIndex(), prePrepareMsg.getClientId(), prePrepareMsg.getClientRequest(), signature);
        log.info("序列号为：{}的节点生成prepareMsg消息", sequence);
        broadcastMessage(prepareMsg, "/pbft/replica/receive/prepareMessage", false);
    }

    /**
     * 3. 确认阶段（副本节点执行）
     * 副本收集到足够的准备消息后，广播确认消息
     */
    public void receivePrepareMessage(Message prepareMsg) {
        int sequence = prepareMsg.getSequence();

        if(!requests.containsKey(sequence)){
            requests.put(sequence, prepareMsg.getClientRequest());
        }

        if(commitMessages.contains(sequence)){
            return;
        }

        if(!verifyMessage(MessageType.PREPARE, prepareMsg)){
            log.error("准备消息验证失败");
            return ;
        }

        int view = prepareMsg.getView();

        prepareLock.lock();
        prepareCounter.put(sequence, prepareCounter.getOrDefault(sequence, 0) + 1);

        if (prepareCounter.get(sequence) >= quorum - 1) {
            if (commitMessages.contains(sequence)) {
                prepareLock.unlock();
                return;
            }

            String signature = encryptionUtil.signMessage(prepareMsg.getClientRequest().toString());
            Message commitMsg = new Message(MessageType.COMMIT, view, sequence,
                    index, prepareMsg.getPrimaryIndex(), prepareMsg.getClientId(), prepareMsg.getClientRequest(), signature);
            log.info("序列号为：{}的节点生成确认消息", sequence);
            broadcastMessage(commitMsg, "/pbft/replica/receive/commitMessage", false);
            commitMessages.add(sequence);
        }
        prepareLock.unlock();
    }

    /**
     * 4. 提交阶段（最终执行）
     * 收集到足够的确认消息后，执行客户端请求并提交
     */
    public void receiveCommitMessage(Message commitMsg) {
        int sequence = commitMsg.getSequence();

        if(!requests.containsKey(sequence)){
            requests.put(sequence, commitMsg.getClientRequest());
        }

        if(responses.contains(sequence)){
            return;
        }

        if(!verifyMessage(MessageType.COMMIT, commitMsg)){
            log.error("确认消息验证失败");
            return ;
        }

        commitLock.lock();
        commitCounter.put(sequence, commitCounter.getOrDefault(sequence, 0) + 1);

        if (commitCounter.get(sequence) >= quorum) {
            if (responses.contains(sequence)) {
                commitLock.unlock();
                return;
            }
            primaryReplicaElectionCoordinator.recordLocalSuccessfulCommit(index, commitMsg.getPrimaryIndex());
            primaryReplicaElectionCoordinator.pushMetricsOntoReplicaNodes(replicas);
            sendResponse(requests.get(sequence));
            log.info("序列号为：{}的节点提交响应成功", sequence);
            responses.add(sequence);
        }
        commitLock.unlock();
    }

    /**
     * 主动触发视图转换
     * @param clientRequest 客户端请求
     */
    public void triggerViewChange(ClientRequest clientRequest) {
        int sequence = clientRequest.getSequence();
        if(!requests.containsKey(sequence)) {
            requests.put(sequence, clientRequest);
        }
        int newView = view + 1;
        int outgoingPrimaryIndex = clientRequest.getPrimaryIndex();
        clientRequest.setViewTransitionOutgoingPrimaryIndex(outgoingPrimaryIndex);
        int newPrimaryIndex = primaryReplicaElectionCoordinator.peekNextPrimaryAfterOutgoingReplica(outgoingPrimaryIndex);
        Message viewChangeMsg = new Message(MessageType.VIEWCHANGE, newView, sequence, index,
                newPrimaryIndex, clientRequest.getClientId(), clientRequest, null);
        broadcastMessage(viewChangeMsg, "/pbft/replica/receive/viewChangeMessage", true);
    }

    /**
     * 视图转换（主节点故障时触发）
     */
    public void receiveViewChangeMessage(Message viewChangeMsg) {
        int newViewNumber = viewChangeMsg.getView();
        int sequence = viewChangeMsg.getSequence();

        viewChangeLock.lock();
        viewChangeCounter.put(sequence, viewChangeCounter.getOrDefault(sequence, 0) + 1);

        if (viewChangeCounter.get(sequence) >= quorum && viewChangeMsg.getPrimaryIndex() == index) {
            if(view >= newViewNumber){
                viewChangeLock.unlock();
                return;
            }

            ClientRequest clientRequest = viewChangeMsg.getClientRequest();
            clientRequest.setPrimaryIndex(index);
            Message newViewMsg = new Message(MessageType.NEWVIEW, newViewNumber, sequence,
                    index, index, viewChangeMsg.getClientId(), clientRequest, null);
            broadcastMessageAndWait(newViewMsg);
            applyGovernanceAndPrimaryRoleAfterNewView(newViewNumber, clientRequest, index);
            view = newViewNumber;
            requests.put(sequence, clientRequest);
            // 重新预准备
            receiveRequest(requests.get(sequence));
        }
        viewChangeLock.unlock();
    }

    public void receiveNewViewMessage(Message newViewMsg) {
        ClientRequest payload = newViewMsg.getClientRequest();
        applyGovernanceAndPrimaryRoleAfterNewView(newViewMsg.getView(), payload, newViewMsg.getIndex());
        view = newViewMsg.getView();
        requests.put(newViewMsg.getSequence(), payload);
    }

    /**
     * 在 NEW-VIEW 达成后统一刷新声誉治理状态与主节点标记。
     */
    private void applyGovernanceAndPrimaryRoleAfterNewView(int consensusViewNumber, ClientRequest clientRequest, int newPrimaryIndex) {
        primaryReplicaElectionCoordinator.commitViewTransitionIfNew(
                consensusViewNumber,
                clientRequest.getViewTransitionOutgoingPrimaryIndex(),
                newPrimaryIndex
        );
        for (ReplicaNode replicaNode : replicas) {
            replicaNode.setPrimary(replicaNode.getIndex() == newPrimaryIndex);
        }
        primaryReplicaElectionCoordinator.pushMetricsOntoReplicaNodes(replicas);
    }

    /**
     * 注册节点（主节点执行）
     */
    public void register() {
        log.info("开始注册节点");
//        String url = "http://localhost:8080/pbft/client/node/register";
        String url = "http://" + clientUrl + "/pbft/client/node/register";
        ReplicaNode replicaNode = new ReplicaNode();
        replicaNode.setUrl("http://" + IP + ":" + port);
        replicaNode.setPublicKey(encryptionUtil.getPublicKey());
        replicaNode.setRp(0);
        replicaNode.setCd(0L);
        try {
            okHttpUtils.doPostJson(url, replicaNode);
            log.info("注册节点成功");
        }catch (Exception e){
            log.error("注册节点失败");
        }
    }

    /**
     * 广播消息给所有节点
     */
    private void broadcastMessage(Message message, String apiPath, Boolean isSend) {
        for (ReplicaNode node : replicas) {
            if (!isSend && node.getIndex() == index) {
                continue;
            }
            String url = node.getUrl() + apiPath;
            threadPool.execute(() -> {
                try {
                    okHttpUtils.doPostJson(url, message);
                } catch (Exception e) {
                    log.error("请求发送失败，请求路径为：{}", url, e);
                }
            });
        }
        log.info("序列号为{} 的消息广播成功 | 消息路径：{}", message.getSequence(), apiPath);
    }

    /**
     * 广播消息给所有节点
     */
    private void broadcastRequest(ClientRequest clientRequest, String apiPath) {
        for (ReplicaNode node : replicas) {
            if (node.getIndex() == index) {
                continue;
            }
            String url = node.getUrl() + apiPath;
            threadPool.execute(() -> {
                try {
                    okHttpUtils.doPostJson(url, clientRequest);
                } catch (Exception e) {
                    log.error("请求发送失败，请求路径为：{}", url, e);
                }
            });
        }
    }

    /**
     * 发送回复消息给客户端
     */
    private void sendResponse(ClientRequest clientRequest) {
        threadPool.execute(() -> {
            try {
                String url = "http://" + clientUrl + "/pbft/client/receive/response";
                okHttpUtils.doPostJson(url, clientRequest);
            } catch (Exception e) {
                log.error("回复客户端请求失败！", e);
            }
        });
    }


    /**
     * 判断当前节点是否为主节点
     */
    public boolean isPrimaryNode() {
        return replicas.get(index).isPrimary();
    }

    /**
     * 返回当前节点本地的声誉治理快照（仿真观测接口）。
     */
    public PrimaryReplicaElectionCoordinator.ClusterGovernanceSnapshot getGovernanceSnapshot() {
        return primaryReplicaElectionCoordinator.captureSnapshot();
    }

    /**
     * 广播消息给所有节点并等待发送完成
     */
    private void broadcastMessageAndWait(Message message) {
        List<Thread> threads = new ArrayList<>();

        for (ReplicaNode node : replicas) {
            if(node.getIndex() == index){
                continue;
            }
            // 构建目标URL
            String url = node.getUrl() + "/pbft/replica/receive/newViewMessage";
            // 异步发送（避免阻塞）
            Thread thread = new Thread(() -> {
                try {
                    okHttpUtils.doPostJson(url, message);
                } catch (Exception e) {
                    // 检测到节点故障，可触发视图转换
                    log.error("节点故障 | 节点URL：{}", node.getUrl() + "/pbft/replica/receive/newViewMessage", e);
                }
            });

            thread.start();
            threads.add(thread);
        }

        // 等待所有线程执行完毕
        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                log.error("线程等待被中断", e);
                Thread.currentThread().interrupt();
            }
        }
        log.info("广播消息成功 | 消息路径：{} | 消息内容：{}", "/pbft/replica/receive/newViewMessage", message);
    }

    /**
     * 验证消息的完整性和有效性
     */
    private boolean verifyMessage(int type, Message message) {
        // 1. 验证消息是否为空
        if (message == null) {
            log.error("消息验证失败: 消息为空");
            return false;
        }

        // 2. 验证消息类型是否匹配
        if (message.getType() != type) {
            log.error("消息验证失败: 消息类型不匹配，期望: {}, 实际: {}", type, message.getType());
            return false;
        }

        // 3. 验证消息中的签名是否有效
        // 获取发送该消息节点的信息
        int senderIndex = message.getIndex();
        ReplicaNode senderNode = replicas.get(senderIndex);
        String publicKeyStr = senderNode.getPublicKey();
        String signature = message.getSignature();

        if (!encryptionUtil.verifySignature(message.getClientRequest().toString(), signature, publicKeyStr)) {
            log.error("消息验证失败: 数字签名无效，发送者索引: {}", senderIndex);
            return false;
        }

        return true;
    }
}
