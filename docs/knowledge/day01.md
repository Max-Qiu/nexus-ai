# Day 1 · 从一条消息到一次模型调用

[30 天计划](../Java-AI-30Days.md) · [首次调用记录](../day1.md) · [Day01IT.firstChat()](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java)

**用户说“我的订单还没有发货，可以取消吗？”时，模型究竟知道什么？** 沿着 `firstChat()` 看一遍输入和输出，就能区分用户陈述、模型推断和后端已核实的事实。

## 1. 消息决定谁说了什么

一条消息通常包含角色（role）和内容（content）。同一句“订单已取消”，放在不同角色下，含义会变化。

| 角色 | 本例中的作用 | 应该如何理解 |
| --- | --- | --- |
| system | 规定售后客服职责、语言和承诺边界 | 指导模型怎样回答 |
| user | 提出取消订单的请求 | 用户声称尚未发货，系统还没查过订单 |
| assistant | 模型生成的回复 | 可以建议核实订单状态，不能作为撤单成功的凭证 |

本次请求发送前两条消息，第三条由模型生成。如果下一轮用户只问“那要等多久？”，后端需要把有关的历史消息或摘要一并发送，模型才能据此理解“那”指什么。

## 2. Token 和上下文如何影响一次请求

**Token** 是模型处理文本的基本单位。一个汉字、一个英文单词、一段标点与 Token 没有固定的一一对应关系。使用服务返回的 `Usage` 核对本次用量，比用 Java 的 `String.length()` 估算更可靠。

**上下文** 是模型生成回答时能参考的信息。本例只有系统指令和用户问题。以后加入的历史对话、平台条款、查单结果都会占用输入空间。数据库里保存的历史只有被选入请求后，才会成为这次调用的上下文。

**上下文窗口** 限制单次调用可容纳的信息量。做预算时先为输出预留空间，再安排系统指令、当前问题和历史。假设窗口为 8,192 Token，预留输出 512，当前输入固定部分占 680，历史和资料最多可分配 7,000。这是预算示例，具体限制取决于模型。

[首次调用记录](../day1.md) 中，输入 41、输出 64，合计 105 Token。项目将输出上限设为 256，实际只生成 64。上限控制本次最多生成多少，不能用它推算实际用量或整个上下文窗口大小。

## 3. Spring AI 的四个对象怎样配合

| 对象 | 职责 | 在本项目中观察什么 |
| --- | --- | --- |
| `ChatClient` | 提供链式 API 组织对话和选择结果形式 | `builder.build()` 构建客户端，尚未发请求 |
| `Prompt` | 封装有序消息和调用选项 | `.system(...).user(...)` 组装消息，框架构建 Prompt |
| `ChatModel` | 定义模型调用接口，由具体服务商的实现完成调用 | 同步调用可理解为 `ChatModel.call(Prompt)` |
| `ChatResponse` | 保存候选回答和整次请求的元数据 | 取出回答、用量、模型名称和结束原因 |

```java
ChatResponse response = client.prompt()
        .system(system)
        .user(question)
        .call()
        .chatResponse();
```

这里 `.call()` 选择同步方式，`.chatResponse()` 触发调用并取得完整响应。只想拿文本可以用 `.call().content()`。若要复盘用量，保留一次调用的完整响应，从中同时读取各项数据，避免为了拿文本再调用一次。

- `response.getResult().getOutput().getText()` 读取第一条候选回答。
- `response.getResult().getMetadata().getFinishReason()` 读取这条候选的结束原因。
- `response.getMetadata().getUsage()` 读取整次请求的用量。

## 4. 谁负责版本、模型和密钥

在 [pom.xml](../../nexus-ai-backend/pom.xml) 中，`spring-ai-bom` 统一管理 Spring AI 组件版本。实际引入 DeepSeek 集成的是 `spring-ai-starter-model-deepseek`，它配合 Spring Boot 自动配置，使测试能注入 `ChatClient.Builder`。

[application.yml](../../nexus-ai-backend/src/main/resources/application.yml) 保存可共享的模型选项。测试用 `@ActiveProfiles("local")` 加载本地密钥。仓库只提供[配置示例](../../nexus-ai-backend/src/test/resources/application-local.example.yml)，真实值留在本机。

## 复盘题

**结束原因是 STOP，回答开头说“可以”，是否就能取消订单？**

不能。STOP 只说明本次生成正常结束。代码没有读取订单或平台规则。更稳妥的回复是“我目前无法查询订单。能否取消取决于实际出库状态和平台规则，请先在订单详情页核实。”

[下一篇 · 用 HTTP 看清模型请求](day02.md)
