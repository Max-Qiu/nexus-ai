# Day 2 用两种客户端发送同一个请求

[Day 2 知识点](knowledge/day02.md)

在 IDEA 打开后端 Maven 项目，按下面的顺序运行单个测试方法。前两步各调用一次 DeepSeek，会产生费用。第三步只访问本机。

## 1. 先看原生请求

打开 [Day02IT](../nexus-ai-backend/src/test/java/com/nexus/ai/Day02IT.java)，运行 `httpClientChat()`。测试会自动激活 `local`，复用 Day 1 的密钥。只用虚构订单练习，控制台会显示完整请求体和响应体。

- 在 `String body` 赋值后查看 JSON。确认消息顺序为 system、user，模型为 deepseek-flash，输出上限 256，思考和流式输出均关闭。
- 进入 [Day02Http.send](../nexus-ai-backend/src/test/java/com/nexus/ai/Day02Http.java)，观察 POST 请求和两个超时设置。连接上限为 5 秒，请求上限为 30 秒。不要复制或截图包含认证头的调试信息。
- 在 `mapper.readTree(json)` 后观察原始响应。先检查 HTTP 状态，再看结束原因和回答。即使返回 200，`length` 也意味着回答可能被截断。

## 2. 再看 Spring AI 封装

打开 [Day01IT](../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java)，运行 `firstChat()`，将它的控制台输出与 `Day02IT.httpClientChat()` 的原始 JSON 对照。两个测试独立运行。若只想核对字段，也可以直接查看 [Day 1 首次调用记录](day1.md)，省去一次付费请求。

| 含义 | 原始 JSON | Spring AI |
|---|---|---|
| 回答 | `choices[0].message.content` | `response.getResult().getOutput().getText()` |
| 结束原因 | `choices[0].finish_reason` | `response.getResult().getMetadata().getFinishReason()` |
| 模型 | `model` | `response.getMetadata().getModel()` |
| 用量 | `usage` | `response.getMetadata().getUsage()` |

分别检查输入与输出 Token 之和是否等于总量。两次生成相互独立，文字和用量可能不同。`stop` 和 `STOP` 都表示正常停止。单次耗时受网络和连接初始化影响，不适合用来判断哪个客户端更快。

## 3. 在本地复现超时

运行 [Day02TimeoutTest.requestTimeout()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day02TimeoutTest.java)。本地服务接收请求后不返回响应。测试捕获异常并断言错误信息包含“模型请求超时”，底层原因是 `HttpTimeoutException`。测试变绿表示成功复现并处理了超时。

普通 `mvn test` 会执行本地超时测试，跳过 `Day01IT` 和 `Day02IT`。不要在调试器里重复求值 `send()` 或 `chatResponse()`，以免再次发送付费请求。
