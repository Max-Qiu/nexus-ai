# Day 3 工单分类与结构化输出

[Day 3 知识点](knowledge/day03.md)

在 IDEA 重新加载后端 Maven 项目，使用 JDK 25。先运行本地测试，再按需运行单个真实模型测试。结果只输出到控制台。

## 1. 定义分类结果

阅读 [TicketCategory](../nexus-ai-backend/src/test/java/com/nexus/ai/ticket/TicketCategory.java) 和 [TicketClassification](../nexus-ai-backend/src/test/java/com/nexus/ai/ticket/TicketClassification.java)。每条工单选一个分类，置信度为 0 到 1 的自评分，理由不能为空白且最多 100 个字符。分类只识别诉求，不能直接执行退款或撤单。

`TicketCategory.promptRules()` 遍历枚举生成分类规则，单条和批量测试共用。以退款为例，模型返回 `REFUND`，Java 用 `name()` 读取英文枚举名，`getName()` 获取中文名称“退款”，`getCode()` 获取业务编码 2。`getDescription()` 提供分类边界。新增分类时只需在枚举中补充定义，提示词和 Schema 会同步更新。

## 2. 在本地观察转换和校验

打开 [Day03ValidationTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day03ValidationTest.java)。以下测试不需要密钥。

| 方法 | 观察重点 |
|---|---|
| `inspectSchema()` | 对比分类规则、Schema 和格式指令，找到英文枚举名和必填字段。检查生成的 Schema 是否写出了置信度范围。 |
| `convertAndValidate()` | 在 `converter.convert(json)` 后打断点，展开 record，再看校验结果。 |
| `entityWithLocalModel()` | 用固定模型回答验证 `.entity()` 自动转换。 |
| `rejectInvalidJsonOrEnum()` | 非法 JSON 与未知枚举在转换阶段被拒绝。 |
| `rejectInvalidFields()` | 缺失字段、数值越界和纯空白理由由 Validator 检出。 |
| `validFormatCanStillBeWrong()` | 工单“我不是要退款，只想查物流”的正确分类为 LOGISTICS。即使置信度为 0.99，REFUND 仍然是错误答案。 |

## 3. 在 IDEA 单独运行真实分类

[Day03IT](../nexus-ai-backend/src/test/java/com/nexus/ai/Day03IT.java) 自动加载本机测试配置。运行整个类通常会发起 11 次付费请求。只做验收可跳过第一项。

1. `classifyOne()` 用换鞋尺码的例子发起一次请求。`responseEntity()` 同时返回业务对象和原始响应，比较 `reply.entity()` 与控制台的 JSON。
2. `evaluateTen()` 依次发出 10 次请求。每次只发送工单正文、分类规则和格式说明。人工标签留在本地。先用 `chatResponse()` 取原始响应，再分别执行转换、字段校验和分类对比。

## 4. 读懂验收结果

两项都以 10 为分母。格式正确要求正常结束、内容非空、转换成功且字段校验通过。这里统计的是程序可用的结果，未单独执行严格 JSON Schema 校验。分类正确还要求枚举与人工标签相同。网络或鉴权错误会中断测试，不能把未完成的一轮当成完整评估。

例如，若有一条非法 JSON、一条置信度越界、一条字段合法但分类错误，其余七条全部正确，结果应为格式正确 8/10、分类正确 7/10。这是模拟示例。真实运行时请记录控制台的两项统计和错分样本，测试变绿不代表十条全对。
