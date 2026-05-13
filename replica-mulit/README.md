# Replica-Mulit：带声誉治理的 PBFT 共识仿真

## 项目简介

本项目是一个面向教学与实验的 **PBFT（Practical Byzantine Fault Tolerance）** 共识协议轻量实现，基于 Spring Boot 以多进程/多端口副本的形式模拟拜占庭容错网络。在经典三阶段共识（预准备、准备、提交）之上，扩展了 **声誉值（rp）** 与 **提交区块计数（cd）** 两个可观测指标，并实现 **两阶段主节点治理状态机**：先保证全员公平轮换担任主节点，再在第二阶段按 `cd` 末位淘汰主节点资格（仍保留参与 Prepare/Commit 的权利），从而形成可讨论、可测量的“声誉 + 轮换 + 软淘汰”视图演进模型。

该仓库适合作为：

- 分布式系统、区块链共识课程的课堂演示或大作业基础代码；
- 研究视图变更、主节点轮换策略时的可控沙箱；
- 开源社区中进一步对接真实网络、持久化与签名校验强化的起点。

**重要说明**：当前实现侧重 **协议流程与状态机可读性**，默认假设各诚实副本以一致顺序处理消息；生产级系统需在检查点或 NEW-VIEW 中携带 **可验证的治理状态向量**，并对客户端与副本间的信任边界做严格建模。

## 核心概念

| 符号 | 含义 |
|------|------|
| **rp** | Reputation Points，声誉值；视图领导与本地成功提交会累积 rp。 |
| **cd** | 已成功提交并由本副本执行的请求计数，用于第二阶段淘汰排序。 |
| **f** | 拜占庭容错上界；需满足经典条件 **n > 3f**。 |
| **quorum** | 仲裁规模 **2f+1**。 |

## 声誉治理两阶段（摘要）

1. **第一阶段（PHASE_ONE）**：全体未被淘汰的副本在 **按 rp 排序后的轮询环** 上轮转出主节点职责，直到每个副本至少担任过一轮主节点。
2. **第二阶段（PHASE_TWO）**：仍在主节点候选集合内的副本继续轮换；当 **当前候选集合中的每个副本** 都完成一轮主节点职责后，触发淘汰：**cd 最低的 f 个副本** 失去主节点资格（仍可参与共识）。当 **所有副本** 均被剥夺主节点资格时，自动 **复原回第一阶段** 并清空淘汰掩码。

视图转换消息在广播前通过 `peekNextPrimaryAfterOutgoingReplica` 做 **状态推演**；在 NEW-VIEW 达成后通过 `commitViewTransitionIfNew` **幂等提交** 真实治理状态，避免与 PBFT 的视图编号错位。

## 快速开始

```bash
mvn spring-boot:run
```

默认会尝试向配置中的客户端地址注册节点；本地单机调试时可自行准备客户端注册接口或暂时忽略注册失败日志。

## HTTP 接口（节选）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/pbft/replica/sync/config` | 同步集群 `N、f` 与副本列表 |
| POST | `/pbft/replica/trigger/viewChange` | 触发视图转换（请求体需携带当前 `primaryIndex` 等） |
| GET | `/pbft/replica/consensus/governance/snapshot` | 查询本节点本地治理快照（rp/cd/阶段/淘汰掩码） |

## 技术栈

- Java 17、Spring Boot 3.x  
- Hutool、OkHttp、Fastjson2、Lombok  
- RSA 消息签名（演示用）

## 开源许可

本项目默认以 **MIT License** 发布（见仓库根目录 `LICENSE`），便于教学与二次开发；若引用论文或课程材料，建议注明出处。

## 目录结构（主要）

```
src/main/java/com/yu/replica/
├── common/          # Replica、ReplicaNode
├── consensus/       # 声誉治理与主节点选举协调器
├── controller/      # REST 入口
├── message/         # PBFT 消息类型与实体
├── request/         # 客户端请求与配置同步 DTO
└── util/            # HTTP、RSA 工具
```

欢迎通过 Issue / PR 改进实验指标、增加检查点与状态证明链路等。
