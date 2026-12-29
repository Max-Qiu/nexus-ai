# Day 3 · 从工单文本到可校验的 Java 对象

[30 天计划](../Java-AI-30Days.md) · [分类实验](../day3.md) · [Day03IT](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day03IT.java) · [本地校验测试](../../nexus-ai-backend/src/test/java/com/nexus/ai/Day03ValidationTest.java)

**为什么要让模型输出 JSON？** 客服可以直接阅读“用户想换货”，后端分派工单却需要稳定的分类值。结构化输出使程序可以读取字段、校验数据、统计准确率，并把结果交给后续业务逻辑。

## 1. Prompt Engineering 怎样减少分类歧义

以“鞋子尺码偏小，可以给我换大一码吗？”为例。只问“用户想干什么”，模型可能直接给出换货流程。`Day03IT.SYSTEM` 把任务拆成几个明确的约束。

| 约束 | 本项目的写法与目的 |
| --- | --- |
| 任务 | 只识别当前主要诉求，选一个类别，不执行操作 |
| 数据边界 | 系统消息提供规则，用户消息仅作待分类工单 |
| 分类边界 | 从枚举生成各类别说明，提醒模型注意否定和转折 |
| 输出 | 只返回 JSON，列出分类、置信度和简短依据 |

例如“退回实物并退款”按当前规则属于 `RETURN_GOODS`，“只咨询退款进度”属于 `REFUND`。遇到错分时，先检查规则能否区分两个类别，再补充有代表性的反例。评估时人工标签留在本地，避免把答案发给模型。

## 2. 区分 JSON、JSON Schema 和 Java record

下面是换鞋工单的一份示例输出，数值仅用于说明结构。

```json
{
  "category": "EXCHANGE_GOODS",
  "confidence": 0.96,
  "reason": "用户要求将鞋子换大一码"
}
```

- **JSON** 承载这一次的具体结果。
- **JSON Schema** 描述一类结果的结构，例如对象有哪些属性、哪些必填、分类允许哪些值。`properties` 描述属性，`required` 列出必须出现的字段，`enum` 限定候选值。
- **Java record** 为程序提供有类型的数据载体。编译器生成构造方法、组件访问器以及 `equals`、`hashCode`、`toString` 等方法。读取分类使用 `result.category()`。

对应的 [TicketClassification](../../nexus-ai-backend/src/test/java/com/nexus/ai/ticket/TicketClassification.java) 声明了三个组件。record 的组件引用不可重新赋值，构造过程本身不会自动执行 Bean Validation。

## 3. 枚举怎样连接模型、数据库和前端

[TicketCategory](../../nexus-ai-backend/src/test/java/com/nexus/ai/ticket/TicketCategory.java) 把不同用途的值集中在同一处。以换货为例。

| 表达式 | 值 | 用途 |
| --- | --- | --- |
| `category.name()` | `EXCHANGE_GOODS` | 在模型 JSON 和 Schema 中表示类别 |
| `category.getCode()` | `4` | 可用于 MySQL 存储或前端接口传输 |
| `category.getName()` | 换货 | 页面展示 |
| `category.getDescription()` | 更换商品、颜色或规格。 | 生成提示词中的分类规则 |

`promptRules()` 遍历枚举生成规则，避免单条和批量提示词各维护一份清单。持久化时应显式取业务编码，避免用随声明顺序变化的 `ordinal()`。当前实验只做到分类和校验，尚未接入数据库或前端。

## 4. BeanOutputConverter 和 Bean Validation 如何分工

沿着 `evaluateTen()` 读取下面的简化流程。这里假定已经取得正常结束且非空的模型正文 `json`。

```java
BeanOutputConverter<TicketClassification> converter =
        new BeanOutputConverter<>(TicketClassification.class);
String format = converter.getFormat();
TicketClassification result = converter.convert(json);
boolean valid = result != null && validator.validate(result).isEmpty();
```

1. **调用前**，`getFormat()` 生成带有 Schema 的格式指令，拼进系统提示词。运行 `inspectSchema()` 可以看实际生成的约束，不要假定所有校验注解都已写入 Schema。
2. **收到回答后**，`convert(json)` 把文本转为 record。项目的本地测试演示了非法 JSON 和未知枚举导致转换失败。
3. **拿到非空对象后**，`validator.validate(result)` 返回违反约束的集合。集合为空表示通过已声明的字段校验。

| 字段 | 约束 | 拦截的示例 |
| --- | --- | --- |
| `category` | `@NotNull` | 缺失分类导致值为 null |
| `confidence` | `@NotNull`、`@DecimalMin("0")`、`@DecimalMax("1")` | 缺失、负数或 1.2 |
| `reason` | `@NotBlank`、`@Size(max = 100)` | 空白文本或超过 100 个字符 |

单条调用可用 `.entity(TicketClassification.class)` 直接取得对象。`classifyOne()` 用 `.responseEntity(TicketClassification.class)` 同时保留对象和原始响应，便于检查用量与结束原因。批量评估选择手动转换，方便分开记录转换失败、校验失败和分类错误。

## 5. 怎样判断实验是否成功

本项目用同一组 10 条工单计算两个指标。

- **格式正确率** = 正常结束、内容非空、转换成功且字段校验通过的条数 ÷ 10。这里没有单独执行严格的 JSON Schema 校验。
- **分类正确率** = 满足上述条件且分类与人工标签一致的条数 ÷ 10。

假设 1 条 JSON 无法解析，1 条置信度越界，1 条格式合格但错分，剩余 7 条正确。格式正确率为 80%，分类正确率为 70%。保留相同分母，才能看到转换失败对整体业务效果的影响。

## 复盘题

**“我不是要退款，只想查物流”被分成 REFUND，置信度 0.99，理由为“用户提到退款”。程序能发现错误吗？**

转换器可以识别 `REFUND`，字段校验也会通过。对照人工标签 `LOGISTICS` 才能发现错分。置信度是模型自评，不能直接当作正确概率。即使分类正确，退款或撤单仍需后端核实权限、订单状态与用户确认。

[上一篇 · HTTP 请求与响应](day02.md) · [回到 30 天计划](../Java-AI-30Days.md)
