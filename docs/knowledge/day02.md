# Day 2 · 用 HTTP 看清模型请求

[30 天计划](../Java-AI-30Days.md) · [对照实验](../day2.md) · [Day02IT](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day02IT.java) · [Day02Http](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day02Http.java)

**收到 HTTP 200 后，还需要检查什么？** 先看服务返回的内容能否解析，再判断生成是否完整，最后检查回答能否满足业务要求。

## 1. 拆开一次请求

`Day02IT.httpClientChat()` 负责组装 JSON 和读取结果，`Day02Http.send()` 负责发送与处理 HTTP 错误。沿用 Day 1 的客服问题，可以把两种写法逐项对齐。

| 请求部分 | 项目里的值或来源 | 作用 |
| --- | --- | --- |
| 方法与路径 | `POST /chat/completions` | 请求生成一条对话回复 |
| Content-Type | `application/json` | 声明请求体格式 |
| Authorization | `Bearer <本地密钥>` | 服务鉴权，日志和截图应隐藏整个值 |
| 请求体 | Jackson 构建的 JSON | 传递模型、消息列表和生成选项 |

按当前配置简化后的请求体如下。Java 代码用 Jackson 生成 JSON，避免手动拼接引号和换行。

```json
{
  "model": "deepseek-flash",
  "messages": [
    {"role": "system", "content": "你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。"},
    {"role": "user", "content": "我的订单还没有发货，可以取消吗？"}
  ],
  "max_tokens": 256,
  "thinking": {"type": "disabled"},
  "stream": false
}
```

`messages` 按对话顺序排列。`max_tokens` 控制输出上限，`thinking` 使用本项目的关闭配置，`stream: false` 表示一次接收完整响应。原生客户端和 Spring AI 共用模型配置，减少对照实验中的变量。

## 2. 从 JSON 找到 Spring AI 对象

对照 [Day01IT](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java)。从 `ChatResponse response` 出发，先区分候选结果与整次请求。

| 原始字段 | Spring AI 读取方式 |
| --- | --- |
| `choices[0].message.content` | `response.getResult().getOutput().getText()` |
| `choices[0].finish_reason` | `response.getResult().getMetadata().getFinishReason()` |
| `model` | `response.getMetadata().getModel()` |
| `usage.prompt_tokens` | `response.getMetadata().getUsage().getPromptTokens()` |
| `usage.completion_tokens` | `response.getMetadata().getUsage().getCompletionTokens()` |
| `usage.total_tokens` | `response.getMetadata().getUsage().getTotalTokens()` |

`choices[0]` 表示第一条候选回答。项目对单次请求核对输入量加输出量是否等于总量。两次独立生成的文字、用量和耗时可能不同，比较时应核对请求意图、参数和字段含义。两个测试的计时起点也不同，不能凭一次耗时给客户端性能排序。

## 3. 分清失败发生在哪一层

| 观察结果 | 可能发生了什么 | 本项目的处理思路 |
| --- | --- | --- |
| 连接超时 | 新连接未及时建立 | 检查网络和服务地址 |
| 请求超时 | 未在请求时限内取得响应 | 提示等待超时，保留原始异常 |
| HTTP 401 / 402 / 429 | 鉴权失败、余额不足或请求过频 | 分别检查密钥、余额、调用频率 |
| HTTP 200，结束原因为 `length` | 生成因长度限制停止 | 检查输出预算，避免把截断的 JSON 当作完整工单 |
| HTTP 200，结束原因为 `stop` | 正常停止生成 | 继续检查正文是否为空、结论有无依据 |

Java `HttpClient.send()` 收到 401 等状态时仍能返回 `HttpResponse`。因此 `Day02Http` 先检查状态码，再把成功响应体交给调用方解析。

## 4. 为什么要设置两个超时

项目在客户端设置 5 秒连接超时，在单个请求上设置 30 秒请求超时。前者约束建立新连接，后者约束本次请求等待响应的时间。两个值不能简单相加为 35 秒。

[Day02TimeoutTest](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day02TimeoutTest.java) 让本机服务接收请求后暂不返回响应。连接已经建立，因此重点验证请求超时。代码先捕获 `HttpConnectTimeoutException`，再捕获父类 `HttpTimeoutException`，这样可以给出不同提示。包装成 `IOException` 时保留 cause，测试就能同时检查用户提示与底层原因。

## 复盘题

**客户端超时后，能否断定服务端没有处理请求，立即重发？**

不能。客户端停止等待时，服务端可能已经开始生成。重发可能增加调用费用。排查时先区分连接失败和等待响应超时，再决定是否重试。涉及真实撤单等操作时，还需要业务层防止重复执行。

[上一篇 · 首次调用](day01.md) · [下一篇 · 工单分类](day03.md)
