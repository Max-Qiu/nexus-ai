# Day 4 · 从流式输出到多轮对话

[Day 4 知识点](knowledge/day04.md) · [本地验收记录](#day04-verification)

## 第一阶段 · Reactor 本地实验

在 IDEA 中用 JDK 25 重新加载后端 Maven 项目，打开 [Day04ReactorTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04ReactorTest.java)。按 `@Order` 从 1 到 7 逐个点击方法旁的运行按钮，也可以运行整个类。实验只用本地字符串，无需启动 Spring Boot 或配置 API Key。

## 1. 同一句话，分别接收一次和四次

先运行 `monoEmitsAtMostOneValue`。控制台会打印一条完整回答。第二个断言还验证了 `Mono.empty()` 可以不发出任何值就正常完成。

再运行 `fluxEmitsOrderedChunks`，对照 `reply()` 的四个字符串观察控制台。

```text
收到片段：您好，
收到片段：请提供
收到片段：订单号
收到片段：。
全部片段接收完毕
```

这里的分段由代码指定，每段可以包含多个 Token。`doOnNext` 观察每个元素，`doOnComplete` 观察正常完成。`StepVerifier.create` 创建验证器，`expectNext` 声明预期值和顺序，最后的 `verifyComplete()` 触发订阅并检查流正常结束。

## 2. 找到真正开始执行的位置

运行 `coldStreamRunsOncePerSubscription`。在 `Flux.defer` 的打印语句打断点，观察两次命中分别来自哪一行。创建这条冷流时计数为 0，两次验证分别把计数增加到 1 和 2。若把远程调用放进这个回调，订阅两次就会发起两次请求。

## 3. 边接收边显示，最后拼出完整回答

运行 `streamAndAssembleReply`。相邻片段约隔 250 毫秒，实际时间受线程调度影响。沿着代码看数据类型如何变化。

- `delayElements` 延迟发出每个片段，得到的仍是 `Flux<String>`。
- `doOnNext` 打印每段内容和耗时，继续向下游传递原值。
- `reduce("", String::concat)` 从空字符串开始拼接，在上游正常完成后通过 `Mono<String>` 发出最终结果。

整段代码只订阅一次。把间隔临时改成 500 毫秒再运行，观察哪些输出变慢、哪些断言保持不变。

## 4. 对照异常和恢复

依次运行 `errorStopsTheStream` 和 `recoverWithFallback`。两条流都先发出“您好，”，随后发生模拟异常。

| 操作 | 下游接下来看到的内容 | doFinally 记录 |
| --- | --- | --- |
| `doOnError` | 收到异常，后续片段不会发出 | `onError` |
| `onErrorResume` | 收到备用提示，然后正常完成 | `onComplete` |

第一个测试用 `expectErrorMessage` 验证预期异常，所以测试应当通过。第二个测试的 `doFinally` 放在恢复操作之后，记录的是备用流接替之后的最终结果。

## 5. 手动停止生成

调试 `cancelAfterTwoChunks`，在 `subscription.dispose()` 处暂停。这里直接调用 `subscribe`，拿到可取消的订阅句柄。

1. 虚拟时钟前进 2 秒，检查 `received` 中只有“您好，”和“请提供”。
2. 单步执行 `dispose()`，观察 `doOnCancel` 打印“用户停止生成”，`doFinally` 记录 `cancel`。
3. 虚拟时钟再前进 5 秒，检查列表依然只有两段。虚拟时间无需实际等待。

取消由订阅者发起，不会给订阅者发送正常完成信号。本实验只验证本地订阅取消。后续还需要用真实 SSE 连接验证客户端断开后，取消能否传递到上游。

<a id="day04-stream"></a>

## 第二阶段 · 用 ChatClient 流式调用 DeepSeek

### 1. 先对照调用方式

打开 [Day04IT.streamChat()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04IT.java)。本阶段沿用 [Day01IT](../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java) 的系统指令、用户问题和模型配置，可以直接对照[首次调用记录](day1.md)，无需重跑第一天。

| 调用方式 | 返回类型 | 可以观察到什么 |
| --- | --- | --- |
| `.call().chatResponse()` | `ChatResponse` | 等待一次完整响应，再读取回答和用量 |
| `.stream().content()` | `Flux<String>` | 逐段取得正文，片段数与 Token 数没有固定对应关系 |

### 2. 只订阅一次

对照第一阶段的 `streamAndAssembleReply()`，这里用真实的 `chunks` 替换 `reply().delayElements(...)`，片段到达的快慢由模型和网络决定。

1. `doOnNext` 在每段到达时计数，第一次进入时记录首段耗时。`print` 保留模型的原有排版，`flush` 及时刷新控制台。
2. `collect` 为本次订阅创建一个 `StringBuilder`，逐段追加。流正常完成后，`map` 把它转为全文，得到 `Mono<String>`。
3. `fullReply.block(Duration.ofSeconds(60))` 触发订阅，让 JUnit 测试线程最多等 60 秒。等待期间仍会逐段打印。不要在前面额外调用 `subscribe()`，也不要在调试器里重新求值 `block()`，以免重复请求。

### 3. 在 IDEA 运行

确认后端 Maven 项目已加载，沿用 Day 1 的 `src/test/resources/application-local.yml`。只运行 `Day04IT.streamChat()`，正常情况下会发出一次计费请求。普通 `mvn test` 跳过这个集成测试。

以下是用本机模拟服务分三段返回文本的一次实测，数值仅用于演示读法。

```text
客服回答：Hello, world!
首段耗时 335 ms，总耗时 883 ms，文本片段 3 个
```

真实调用会回答取消订单的问题。首段耗时从准备订阅前计到首个文本片段到达，总耗时计到全文拼接完成。若控制台看起来一次显示了整句，先看文本片段数，短回答可能很快就全部到达。

### 4. 检查结果

在 `System.out.print(chunk)` 处查看当前片段，在最后的 `assertThat(answer)` 处查看拼接全文。断点暂停会影响计时，长时间暂停还可能触发超时。需要比较耗时时直接运行。

通过条件是流正常完成且拼接结果非空。对照控制台确认片段按顺序组成全文。这个实验只展示模型到 Java 控制台的流式输出，尚未向浏览器提供 SSE 接口。

<a id="day04-response"></a>

## 第三阶段 · 用 stream().chatResponse() 收集完整响应信息

### 1. 选中第二个测试方法

在 IDEA 中打开 [Day04IT](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04IT.java)，只运行 `@Order(2)` 的 `streamChatResponse()`。沿用本地 DeepSeek 配置，单独运行会发出一次计费请求。运行整个类会依次执行两个实验，发出两次请求。

第二阶段的 `content()` 给出 `Flux<String>`。第三阶段的 `chatResponse()` 给出 `Flux<ChatResponse>`，每个元素只代表本次响应的一部分。两个实验共用相同的问题和系统指令，无需同时调用两种 API。

### 2. 跟踪一次订阅

```java
Flux<ChatResponse> responses = client.prompt().system(SYSTEM).user(QUESTION).stream().chatResponse();
StreamReport report = responses.collect(() -> new StreamReport(startNanos), StreamReport::accept)
        .block(Duration.ofSeconds(60));
```

`block` 在测试线程触发一次订阅。`collect` 创建本次请求专用的统计对象，每收到一个响应就调用一次 `accept`。正文到达时立即打印并追加到 `answer`，流正常完成后才返回汇总对象。不能只取最后一段，也不要为了读取用量再次订阅。

### 3. 在 accept 中按顺序检查三组字段

| 断点位置 | 要观察的字段 | 为什么按这个顺序 |
| --- | --- | --- |
| `response.getMetadata()` | 模型名和 `Usage` | 即使没有候选结果，也可能携带统计数据 |
| `result.getMetadata().getFinishReason()` | 第一条候选的结束原因 | 最后一段正文之后可能单独返回结束原因 |
| `result.getOutput().getText()` | 当前增量文本 | 跳过空内容，保留有意义的空格和换行 |

最后在 `report.printSummary(elapsedMs)` 处查看 `report.answer` 和各项统计。断点会影响耗时，测量速度时直接运行。不要在调试器里重新求值 `block()`。

### 4. 读懂统计结果

下面是本地模拟服务的一次运行，Token 数为人为设定。7 个响应依次携带空内容、四段文本、结束原因和独立用量。

```text
客服回答：Hello, world!
模型 deepseek-flash，结束原因 STOP
响应 7 个，文本片段 4 个，首段耗时 416 ms，总耗时 1321 ms
Token 用量：输入 41，输出 64，总计 105
```

- 响应数统计 `ChatResponse` 个数。文本片段数只统计非空字符串。两者都不能代替 Token 用量。
- 首段耗时算到第一段非空文本出现，总耗时包含等待后续元数据的时间。
- 用量保留最后一次有效统计，忽略 `EmptyUsage` 占位。没有用量时显示“本次流式响应未提供 Token 用量”，不推算费用。
- 本次测试要求全文和模型名非空，结束原因为 `STOP`。如果收到 `LENGTH`，即使 Reactor 正常完成，回答仍可能被截断，应检查输出上限。

<a id="day04-sse"></a>

## 第四阶段 · Spring WebFlux 与 SSE 单轮对话

### 1. 先跑通不计费的本地实验

在 IDEA 重新加载后端 Maven 项目，运行 [Day04SseTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04SseTest.java)。测试自动启动两个本机随机端口，一个提供真实的 Spring Boot 接口，另一个模拟 DeepSeek。无需手动启动应用。

| 顺序 | 测试 | 验收条件 |
| --- | --- | --- |
| 1 | `streamBeforeModelCompletes` | 收到第一段才放行后续数据，空格保留，统计只发一次，上游只收到一次请求 |
| 2 | `rejectBlankBeforeCallingModel` | 空白问题返回 HTTP 400，上游请求数不增加 |
| 3 | `reportMissingFinishReason` | 未提供结束原因时返回 error |
| 4 | `cancelAfterFirstEvent` | 客户端收到第一段后取消，本机模型端在 5 秒内观察到取消 |
| 5 | `preserveLengthWithoutUsage` | 保留 LENGTH，缺失的 Token 用量为 null |
| 6 | `rejectInvalidUpstreamFrame` | 上游返回非法 JSON，客户端只收到安全提示，收不到 done |

### 2. 沿请求路径阅读代码

1. [ChatRequest](../nexus-ai-backend/src/main/java/com/nexus/ai/dto/ChatRequest.java) 只接收 `message`，校验非空白且最多 2000 个字符。该限制用于本地练习，不能替代 Token 预算。
2. [ChatController](../nexus-ai-backend/src/main/java/com/nexus/ai/controller/ChatController.java) 接收 JSON，把业务事件转换为 `ServerSentEvent`。WebFlux 负责订阅并逐段写出，控制器无需调用 `subscribe()` 或 `block()`。
3. [ChatConfig](../nexus-ai-backend/src/main/java/com/nexus/ai/config/ChatConfig.java) 构建共享客户端。[ChatService](../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatService.java) 用 `Flux.defer` 为每次订阅创建独立统计对象。首个模型响应或相邻响应等待超过 60 秒会中断上游。
4. 在 `StreamStats.accept` 打断点。第三阶段用 `collect` 等待汇总，本阶段用 `handle` 边处理边发送。只携带用量的响应更新统计，有正文时才执行 `sink.next`。客户端按顺序拼接各段 `text`，后端不保存全文。
5. 在 `finish()` 打断点。`concatWith` 只在上游正常完成后订阅尾部的 `Mono`，这时才读取最终统计。遇到异常时 `onErrorResume` 返回安全提示。客户端关闭连接时走取消路径，不再发送结束事件。

### 3. 在 IDEA 启动真实后端

重新加载 Maven 项目后，直接运行 [NexusAiApplication](../nexus-ai-backend/src/main/java/com/nexus/ai/NexusAiApplication.java)。[application.yml](../nexus-ai-backend/src/main/resources/application.yml) 将默认环境设为 `local`。IDEA 中 Active profiles 可留空，若之前加过指向测试资源的 `--spring.config.additional-location`，可以移除。

| 运行入口 | 本地密钥位置（相对后端目录） |
| --- | --- |
| 主程序 | `src/main/resources/application-local.yml` |
| Day 1 至 Day 4 的真实模型测试 | `src/test/resources/application-local.yml`，测试资源优先 |

新环境可参考[配置示例](../nexus-ai-backend/src/test/resources/application-local.example.yml) 填写 `spring.ai.deepseek.api-key`。两个位置的本地文件均由 Git 忽略。显式指定其他环境时，默认的 local 不生效。如果看到 `DeepSeek API key must be set`，先检查启动日志中的环境和主程序资源目录，再检查配置项是否非空。无需把密钥写到启动参数或日志中。

Maven 打包会排除本地配置。独立运行 JAR 时需从外部提供配置，例如在进程工作目录的 `config/application-local.yml` 中设置密钥。

启动后使用 `http://127.0.0.1:8080/api/chat/stream`。接口仅供本机学习，目前没有账号鉴权，勿对外开放。

### 4. 发起请求并查看原始 SSE

打开 [day4.http](day4.http)。可以用 IDEA HTTP Client 单独运行请求，也可以复制到 Apifox。第一条校验空白输入，第二条发送真实问题，会产生模型调用费用。使用 POST 发送 JSON，返回类型为 `text/event-stream`。浏览器原生 EventSource 不能直接发送这个 POST 请求，前端接入时可用 fetch 读取响应流。

以下为本地模拟输出节选。每个空行标记一个事件结束，`event` 表示事件名，`data` 是一份 JSON。收到一个网络数据块时可能包含多个事件，也可能只有半个事件。

```text
event:delta
data: {"text":"Hello"}

event:delta
data: {"text":","}

event:delta
data: {"text":" "}

event:delta
data: {"text":"world!"}

event:done
data: {"model":"deepseek-flash","finishReason":"STOP","promptTokens":41,"completionTokens":64,"totalTokens":105,"firstTextMs":235,"elapsedMs":1140}

```

[ChatEvent](../nexus-ai-backend/src/main/java/com/nexus/ai/vo/ChatEvent.java) 定义三种事件。收到 `delta` 追加文本，收到 `done` 检查结束原因和用量，收到 `error` 显示 `message` 并保留已展示的内容。已开始输出后 HTTP 状态可能仍是 200。若连接关闭前未收到结束事件，不能认定回答完整。

### 5. 区分正常结束与主动取消

Apifox 收到 `done` 后显示“已断开连接”符合本接口的设计。另一个容易混淆的信号是模型连接上的 `DecompressionException`。Spring AI 2.1.1 读到上游 `[DONE]` 就取消订阅，此时 gzip 尾部可能尚未到达。[ChatConfig](../nexus-ai-backend/src/main/java/com/nexus/ai/config/ChatConfig.java) 只给 DeepSeek 流式调用使用的 WebClient 副本设置 `Accept-Encoding: identity`，同步调用仍走 RestClient。

在 IDEA 运行 `Day04SseTest.disableCompressionOnlyForDeepSeekStream`，在模拟服务的 `LAST_ENCODING.set(...)` 处观察两次请求。同一地址先收到 DeepSeek 的 `identity`，再收到普通 WebClient 的 `gzip`。

优先运行第 4 个本地测试，观察 `ChatService` 打印“对话订阅已取消”以及模拟模型端的 `CANCELLED` 锁存器。手动验证时，在客户端仍接收文本时停止请求。短回答可能已经生成完毕。测试能证明本地 HTTP 链路传递了取消，不能证明真实服务商已停止生成或停止计费。

省略 `conversationId` 时仍然采用单轮模式，连续发送两个问题会得到两次独立回答。

<a id="day04-memory"></a>

## 第五阶段 · Session Memory 与多轮对话

在 IDEA 中重新加载 [Maven 项目](../nexus-ai-backend/pom.xml)。`spring-ai-session-advisor` 由 Spring AI 2.1.1 BOM 管理，并传递引入 `spring-ai-session`。本实验使用内存仓库，无需启动 MySQL 或 Redis。

### 1. 看清两层隔离

接口和 SSE 事件保持不变。在 [ChatRequest](../nexus-ai-backend/src/main/java/com/nexus/ai/dto/ChatRequest.java) 中加入可选的 `conversationId`。编号允许 1 到 64 个英文字母、数字、下划线或短横线。省略或传 null 时不读写历史，空字符串会触发 HTTP 400。

| 客户端 | SESSION Cookie | conversationId | 能读取的历史 |
| --- | --- | --- | --- |
| A | A 自己的 Cookie | order-demo | A 的订单窗口 |
| A | A 自己的 Cookie | refund-demo | A 的退款窗口 |
| B | B 自己的 Cookie | order-demo | B 的订单窗口 |

[ChatController](../nexus-ai-backend/src/main/java/com/nexus/ai/controller/ChatController.java) 从 WebFlux 取得服务端管理的 WebSession。每个 WebSession 只持有自己的 ChatSession，客户端传入的编号只能在该范围内选择窗口。若只用全局的 `order-demo` 当作记忆键，不同客户端就可能读到同一段历史。

同一浏览器中共享 Cookie 的标签页属于同一个匿名会话。勿复制、记录或提交 SESSION 值。此实现尚未识别登录账号，生产环境还需根据认证身份校验会话归属。服务重启或 WebSession 过期会丢失内存历史。

### 2. 在 IDEA 观察真实发送给模拟模型的消息

运行 [Day04SseTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04SseTest.java) 的第 7 至 11 个测试。无需真实密钥。先在 `reply(String body)` 读取 `messages` 后打断点，观察发给模拟模型的 JSON。以下是第二次请求的关键内容，系统消息已简写。

```json
[
  {"role":"system","content":"你是电商售后客服……"},
  {"role":"user","content":"memory-A001"},
  {"role":"assistant","content":"您好，已记录"},
  {"role":"user","content":"memory-follow"}
]
```

| 测试 | 重点检查 |
| --- | --- |
| 7 · rememberCompleteTurn | 首轮的两个回答片段合并成一条 assistant 消息，下一轮带上前一问一答 |
| 8 · isolateBrowsersAndConversations | A 切换到退款窗口看不到订单，B 使用相同订单窗口编号也看不到 A 的内容，返回各自窗口仍能追问 |
| 9 · boundHistoryAndDiscardTruncatedTurn | 第五轮只带第 2 至 4 轮问答。LENGTH 和单轮请求都不会覆盖已有历史 |
| 10 · discardCancelledAndFailedTurns | 收到一段后取消、上游报错，之后都能从最后一次成功的对话继续 |
| 11 · rejectConcurrentTurnOnlyInSameWindow | 订单窗口停在首段时，再次提交返回 error，退款窗口仍能收到 done |

### 3. 跟踪记忆何时读写

1. 在 [ChatSession.turn](../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatSession.java) 的 `history.forEach(...)` 处打断点。运行第 7 个测试，第一次看到空列表，第二次看到上一问一答。逐步执行，观察消息如何通过 `appendMessage` 写入本轮独立的内存仓库。
2. 在 [ChatService.stream](../nexus-ai-backend/src/main/java/com/nexus/ai/service/ChatService.java) 查看 `SessionAdvisors.builder(sessions).build()` 返回的两个 Advisor。`SessionAdvisors.session(conversationId)` 将窗口编号传给它们。省略编号时会直接进入单轮生成分支。
3. 进入框架的 `SessionMemoryAdvisor.before` 和 `after`，观察前者读取历史并记录用户问题，后者在流完成时记录聚合后的回答。SSE 仍逐段输出，整个过程只订阅一次模型。
4. 在 `saveCompleteTurn` 的 `histories.put(...)` 处打断点。运行第 9 个测试，第四轮成功时 `messages.size()` 为 8，`start` 为 2，保存最后 6 条。结束原因为 `LENGTH` 时不会进入此方法。第 10 个测试中的取消和异常也不会更新快照。

本实验用 6 条历史消息作为预算，普通一问一答保留最近 3 轮。下一次发送时还会带上系统指令和当前问题，因此模型收到的消息总数可以超过 6。消息长度不固定，按条数限制仍需结合实际 Token 用量评估。

### 4. 用真实模型追问

先启动应用，再按顺序运行 [day4.http](day4.http) 中第五阶段的三条请求。每条都会调用一次 DeepSeek。保持 Cookie 自动管理，始终使用同一个主机名，等到上一轮收到 done 再发送下一轮。

1. 在 `order-demo` 告诉助手虚构订单号 A001，确认结束原因为 STOP。
2. 继续使用 `order-demo` 询问订单号，检查能否引用 A001。若记不住，先核对首次响应的 Set-Cookie 与后续请求的 Cookie 是否对应，再检查编号和上一轮结束原因。
3. 改用新的 `refund-demo` 提同一个问题，历史中不应带有 A001。再用独立 Cookie 环境运行第二条请求，检查相同编号的隔离效果。

模型可能猜测答案。验证隔离时以第 8 个测试中实际传出的消息为准，避免仅凭生成文本判断。

<a id="day04-verification"></a>

## 本地验收记录

在后端目录执行 `mvn -o spotless:check test`，28 个普通测试全部通过，其中 Day 4 包含 7 个 Reactor 实验和 12 个 SSE 测试。SSE 测试通过两个本机 HTTP 端口验证客户端、WebFlux 和模拟模型之间的数据传递。

另行通过 `/api/chat/stream` 发起一次真实 DeepSeek 请求。上游返回 HTTP 200，客户端依次收到 `delta` 和 `done`，结束原因为 STOP，共 38 个 Token。该次运行未出现解压警告。

| 验收项 | [Day04SseTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day04SseTest.java) 中的证据 |
| --- | --- |
| 实时输出 | `streamBeforeModelCompletes` 在客户端收到首段后才允许模拟模型继续发送，最后只收到一个 done。 |
| 取消请求 | `cancelAfterFirstEvent` 收到第一段 delta 后取消，服务端记录“对话订阅已取消”，模拟模型端在 5 秒内触发取消回调。 |
| 历史隔离 | `isolateBrowsersAndConversations` 对照两个独立 Cookie 环境发往模型的消息。相同编号下 A 只带 A001，B 只带 B002。A 换到另一窗口时没有订单历史。 |
| 消息预算 | `boundHistoryAndDiscardTruncatedTurn` 验证第五轮只携带第 2 至 4 轮共 6 条历史消息。 |
| 未完成问答 | `discardCancelledAndFailedTurns` 验证取消和异常之后，追问只带上次成功的问答。 |
| 窗口并发 | `rejectConcurrentTurnOnlyInSameWindow` 验证同窗口互斥、不同窗口可并行。 |

本次记录覆盖匿名 WebSession 隔离及本地取消传播。账号归属校验、远程服务商是否停止计费不在这组测试的验证范围内。
