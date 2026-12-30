# Day 4 · 从流式输出到多轮对话

[30 天计划](../Java-AI-30Days.md) · [五阶段实战](../day4.md) · [HTTP 请求示例](../day4.http) · [本地验收记录](../day4.md#day04-verification)

**用户问“我刚才说的订单号是多少？”时，后端要解决两个问题。** 请求发出前，要找到属于当前对话的历史。回答生成后，要决定哪些内容可以进入下一轮。两者之间，WebFlux 将模型生成的文本逐段发给客户端。

## 1. Reactor 怎样把一次回答拆成多个信号

在 [Day04ReactorTest](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day04ReactorTest.java) 中，同一句“您好，请提供订单号。”既可以由 `Mono<String>` 一次发出，也可以由 `Flux<String>` 分四次发出。Mono 最多发出一个元素，Flux 可以发出零到多个元素。两者都可能正常完成或异常结束。

**订阅决定何时开始工作。** `Flux.defer` 中的函数在每次订阅时执行。实验三中，创建对象后调用计数为 0，两次验证后依次变成 1 和 2。若函数里发起远程请求，打印时订阅一次、保存时再订阅一次，可能产生两笔费用，拿到的回答也可能不同。

| 操作符 | 在项目里解决的问题 |
| --- | --- |
| `doOnNext` | 打印片段或记录时间，原值继续传给下游 |
| `map` | 转换元素，例如把业务事件包装为 SSE 事件 |
| `handle` | 每次回调可发出零个或一个元素，适合跳过仅含统计信息的响应 |
| `reduce` / `collect` | 逐段累积，正常完成后向下游发出聚合结果 |
| `concatWith` | 前一条流正常完成后再订阅后一条流 |
| `doOnError` / `onErrorResume` | 前者观察错误，后者可切换到备用流 |
| `doFinally` | 在完成、异常或取消后执行清理，例如释放窗口的生成状态 |

JUnit 中的 `StepVerifier.verifyComplete()` 会订阅并验证信号，`Mono.block(Duration)` 会订阅并限时等待结果。Controller 返回 Flux 后由 WebFlux 订阅。若要同时打印与聚合，在同一条链上组合操作符即可。

## 2. 从文本片段读到完整响应

[Day04IT](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day04IT.java) 用同一个售后问题比较两种流式调用。结合 [Day01IT](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java)，可以按使用场景选择结果类型。

| 调用 | 返回值 | 适用场景 |
| --- | --- | --- |
| `.call().content()` | `String` | 只需要最终正文 |
| `.call().chatResponse()` | `ChatResponse` | 一次取得回答、结束原因和用量 |
| `.stream().content()` | `Flux<String>` | 实时显示文本 |
| `.stream().chatResponse()` | `Flux<ChatResponse>` | 实时显示并收集模型元数据 |

流式调用的每个响应可能只携带部分信息。`blockLast()` 只能拿到最后一个元素。若最后一段只有用量，前面的正文和结束原因就会丢失。每个响应按下面的顺序处理。

1. 先读 `response.getMetadata()` 中的模型名和用量。即使没有候选回答，也可能带有用量。本项目保留最后一份有效统计，跳过 `EmptyUsage`，避免重复累加。
2. 再读第一条候选结果的 `finishReason`。包含结束原因的响应可能没有正文。
3. 最后取正文，跳过 null 和空字符串，保留单独的空格、换行和代码缩进。到达第一段非空文本时记录首段耗时。

**片段数、Token 数和耗时分别反映什么？** 一次实际调试收到 37 个响应，其中 35 个有文本，输入 41 Token、输出 35 Token。文本片段数与输出 Token 数恰好相同，不能据此推算其他请求的用量。首段耗时 801 ms，总耗时 1196 ms，剩下的文本和统计在 395 ms 内到达。控制台看似一次显示全文时，可以在打印处观察每个片段及其到达时间。

## 3. WebFlux 如何把回答送到客户端

[ChatController](../../nexus-ai-backend/src/main/java/com/nexus/ai/controller/ChatController.java) 提供 `POST /api/chat/stream`。请求头 `Content-Type: application/json` 描述问题的格式，`Accept: text/event-stream` 表示客户端希望接收 SSE。接口保留 `produces = MediaType.TEXT_EVENT_STREAM_VALUE`，由 `@RequestBody` 和解码器读取 JSON。

[ChatEvent](../../nexus-ai-backend/src/main/java/com/nexus/ai/vo/ChatEvent.java) 用密封接口和三个 record 描述协议。每个 SSE 事件由空行分隔，网络分块与事件边界不一定重合。

| 事件 | 客户端动作 |
| --- | --- |
| `delta` | 依次追加 `text`，保留原始排版 |
| `done` | 结束加载，检查 `finishReason`，展示可用的用量和耗时 |
| `error` | 保留已展示内容，提示本次回答异常 |

在 [ChatService.generate](../../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatService.java) 中，以下两行决定了数据何时到达前端。

```java
.<ChatEvent>handle(stats::accept)
.concatWith(Mono.fromSupplier(stats::finish))
```

`handle` 收到正文就调用 `sink.next`，只有元数据时更新统计。上游正常结束后，`concatWith` 才订阅尾部的 Mono。此时 `fromSupplier` 才执行 `finish()`。如果改成 `Mono.just(stats.finish())`，Java 会在组装处理链时提前计算结果，统计对象还没有收到任何响应。

## 4. 区分传输结束、模型停止和业务成功

HTTP 200 只能说明响应已成功开始。SSE 发送第一段后状态码通常已经提交，因此后续异常通过 error 事件告知客户端。若连接已断开，客户端甚至收不到结束事件。

| 情况 | 可观察到的信号 | 当前项目的历史处理 |
| --- | --- | --- |
| 回答正常生成 | done，结束原因为 STOP | 保存本轮完整问答 |
| 达到长度上限 | 流可正常完成，done 中为 LENGTH | 保留旧历史 |
| 缺少结束原因或正文 | 业务层返回 error | 保留旧历史 |
| 上游异常或超时 | 上游 onError，恢复后下游可正常完成 | 保留旧历史 |
| 生成中断开连接 | 取消沿订阅链向上游传播 | 未收到成功结束事件时保留旧历史 |

同一个 `doFinally` 放在 `onErrorResume` 前面可以观察到原始错误，放在后面可能观察到备用流正常完成。项目还用 `Flux.timeout` 限制首个响应和相邻响应的等待时间，每次上限 60 秒。JUnit 中的 `block(Duration)` 限制的是整次阻塞等待。

取消从客户端传向 WebFlux，再经过 Service 和 Spring AI 传向上游 HTTP 连接。[Day04SseTest](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day04SseTest.java) 用模拟模型的取消回调验证这条路径。网络断开和点击停止都可能产生 CANCEL，仅凭这一信号无法断定用户意图或上游费用。

## 5. 多轮对话如何记住订单号

应用用两层标识确定历史归属，再用 Advisor 把选中的历史放进本轮请求。

| 对象 | 生命周期和职责 |
| --- | --- |
| `ChatClient` | 在 [ChatConfig](../../nexus-ai-backend/src/main/java/com/nexus/ai/config/ChatConfig.java) 中构建一次，复用通用配置 |
| `WebSession` | 服务端通过 SESSION Cookie 识别匿名客户端 |
| `ChatSession` | 每个 WebSession 独立保存各窗口最近成功的历史和正在生成的编号 |
| `conversationId` | 在当前匿名会话内选择窗口，省略时保持单轮模式 |
| `SessionService` | 管理 Spring AI 会话和事件，本项目用独立的 `InMemorySessionRepository` 保存本轮工作副本 |
| `SessionTurnAdvisor` | 负责整轮调用的会话准备和收尾 |
| `SessionMemoryAdvisor` | 调用前读取历史并追加问题事件，流完成后聚合片段并追加助手回答事件 |

**编号怎样传给模型调用链？** [ChatService.stream](../../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatService.java) 用 Spring AI 2.1 的 `SessionAdvisors` 组装两个 Advisor，并把当前窗口编号写入 Advisor 上下文。

```java
prompt.advisors(SessionAdvisors.builder(sessions).build())
        .advisors(SessionAdvisors.session(conversationId));
```

`session(conversationId)` 封装了 `MemoryAdvisor.CONVERSATION_ID` 参数。第二轮用户只发送“刚才的订单号是多少？”，模型看到的消息依次是系统指令、上一轮问题“订单号是 A001”、上一轮回答和本轮追问。编号无需拼入提示词。

**为什么每轮都创建独立的 SessionService？** 可以类比数据库事务里的提交与回滚。Advisor 在请求模型前就写入问题，此时还不知道回答能否完成。[ChatSession.turn](../../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatSession.java) 先将上次成功的消息复制到临时仓库。收到 `done` 且结束原因为 `STOP` 后，`saveCompleteTurn` 检查是否恰好新增一条用户消息和一条助手消息，再替换当前窗口的历史。取消、异常或截断时直接丢弃工作副本。这个提交条件由应用代码实现。

**为什么还需要 active 集合？** 两次并发追问可能读到同一份旧历史，后完成的一次会覆盖前一次。`active.add(conversationId)` 原子地占用当前窗口，`doFinally` 在完成、异常或取消时释放它。其他窗口仍可并行。

## 6. 上下文预算与隔离边界

本项目设定 `MAX_MESSAGES = 6`。普通问答每轮占两条，完成四轮之后保留 Q2、A2、Q3、A3、Q4、A4。第五次调用再加一条系统指令和 Q5，模型可收到 **8 条消息**。若第五轮成功，窗口向前移动，保留第 3 至 5 轮。

消息条数无法严格控制费用。六条各 20 Token 的短消息约占 120 Token，六条各 1000 Token 的长消息约占 6000 Token。规划窗口时还要给系统指令、当前问题、检索资料、工具结果和生成输出留出空间。

当前实现的历史保存在单个 JVM 的匿名 WebSession 中。浏览器标签页可能共享 Cookie，重启应用或会话过期会丢失记忆。部署多实例时，还需处理共享存储、过期回收和跨实例并发更新。接入账号体系后，后端应从认证上下文取得用户与租户身份，校验窗口归属。单靠 UUID、客户端传入的 userId 或线程安全的 Map 都无法完成授权。

## 复盘题

**如何证明客户端 B 不能读到 A 的订单号？**

让 A 和 B 使用独立的 Cookie，在相同编号下分别写入不同的虚构订单号，再分别追问。检查模拟模型实际收到的 messages，确认各自只包含自己的历史。随后让 A 切换到一个新窗口，验证没有带入旧窗口的消息。只观察模型是否回答“不知道”无法排除它已收到另一方历史的可能。

[上一篇 · 工单分类与结构化输出](day03.md) · [回到 30 天计划](../Java-AI-30Days.md) · [下一篇 · 售后助手基线评测](day05.md)
