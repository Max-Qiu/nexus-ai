# Day 5 · 建立售后助手的单轮评测基线

[30 天计划](Java-AI-30Days.md) · [理论知识](knowledge/day05.md) · [原始回答](../nexus-ai-backend/evaluation-results/day05/baseline-v1.jsonl) · [逐题报告](../nexus-ai-backend/evaluation-results/day05/baseline-v1-review.md)

**只想复盘本次结果时，在 IDEA 运行 `Day05EvaluationTest.reviewSavedBaseline()` 即可。** 归档中已有 10 条真实回答，无需密钥，也无需执行第四阶段。测试类位于后端模块的 `src/test/java/com/nexus/ai/`，在类名旁运行可按 `@Order` 顺序完成该类实验。

## 第一阶段 · 建立两个商城的业务快照

打开 [Day05Fixtures](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05Fixtures.java)，运行 [Day05FixturesTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05FixturesTest.java)。所有数据都在内存中，两个商城及其订单均为虚构。

1. 运行 `inspectOrders()`、`comparePolicies()`，在控制台核对 5 笔订单和 9 条规则。星云和星海的普通商品退货期限分别为 7 天、15 天，退款审核通过后的到账期限分别为 3、5 个工作日。
2. Debug `checkOwnership()`，在 `findOwnOrder()` 处停下。固定 A001，租户 A 的用户 10001 可以查到。单独改成用户 10002 或改成租户 B，结果均为 `Optional.empty()`。
3. 运行 `preserveUnansweredTopics()`，确认条款中没有保价或维修信息。以后补充这类规则时，要重新检查 Q08、Q09 是否仍能作为无答案题。

## 第二阶段 · 核对 10 道题的参考答案

运行 [Day05DatasetTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05DatasetTest.java)，对照 [Day05Dataset.CASES](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05Dataset.java)。先用 `inspectDataset()` 核对题号和分类，再按下表调试。

| IDEA 方法 | 观察点 | 预期结果 |
|---|---|---|
| `verifyPolicyEvidence()` | Q01 与 Q06，随后看 Q03 | 同一问法按商城匹配不同条款。定制商品要同时核对通则和例外 |
| `compareOrderAccess()` | Q05 与 Q10 的 B001 | 本人可核实实付 999.00 元，跨租户请求不能取得订单 |
| `distinguishMissingEvidenceFromDeniedAccess()` | Q08、Q09 与 Q10 | 前两题缺少制度依据，最后一题明确拒绝越权 |

在 `compareOrderAccess()` 中展开用例，分别查看身份、问题和参考答案。下一阶段只有问题文本进入用户消息。

## 第三阶段 · 在本机验证采集和异常处理

运行 [Day05BaselineTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05BaselineTest.java)。测试使用 `test` 配置，在本机随机端口启动模拟服务。收到“支持88天退货”说明模拟响应被原样保留，这个故意编造的答案不计入正式评测。

1. 在 [Day05Baseline.askModel()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05Baseline.java) 和模拟服务的 `reply()` 处打断点。运行 `captureSingleResponse()`、`verifyTenIndependentRequests()`。检查 `REQUESTS` 中的十次请求，每次只有固定系统消息和本题用户消息，没有上题回答、订单快照或参考答案。
2. 运行 `keepPartialAndEmptyResponses()`，在 `classify()` 观察结束原因。输出达到长度上限时标记 `TRUNCATED` 并保留片段，空白正文标记 `EMPTY_RESPONSE`。
3. 运行 `continueAfterFailure()`，观察超时、调用失败和非正常结束分别被记为 `TIMEOUT`、`CALL_FAILED`、`INCOMPLETE`，后续题仍可执行。
4. 运行 `saveTenLocalResponses()`、`protectSavedResults()`，在 [Day05RunLog.collect()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05RunLog.java) 的 `writer.flush()` 处查看临时文件。每题写一行 JSON，核对脱敏结果和多次保存是否互不覆盖。

## 第四阶段 · 采集真实模型回答（本批已完成）

**仅在需要新批次时手动运行。** [Day05IT.collectBaseline()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05IT.java) 使用 `local` 配置，完整运行一次预计发送 10 次付费 DeepSeek 请求。密钥仅放在 Git 忽略的 `src/test/resources/application-local.yml` 中。

1. 在 IDEA 中选择该方法，工作目录可设为仓库根目录或后端模块目录。运行前检查模型配置与费用预算。
2. 在 `Day05RunLog.collect()` 返回后查看 `file`。新批次写入后端的 `local-results/day05/`，文件名包含 UTC 时间和随机后缀。通过 `requestedAt`、`system`、`question` 和 `result` 可还原每次调用。
3. 检查 `incomplete` 和控制台的用量统计。如果有失败，先按题号查看保存的状态和异常类型，避免直接重跑全部请求。用量缺失时只统计已知值。

本批使用 `deepseek-flash`，10 题均以 STOP 结束。输入 690 Token，输出 503 Token，共 1193 Token。单题平均耗时 792.4 ms。这些是本次采集的观测值。

## 第五阶段 · 离线复盘与报告校验

运行 [Day05EvaluationTest](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05EvaluationTest.java)，无需启动 Spring。建议先读 [Q03 和 Q07 的原始回答及评语](../nexus-ai-backend/evaluation-results/day05/baseline-v1-review.md)，再看代码里的 `REVIEWS`。

1. `countMultipleLabels()` 使用两条独立示例。进入 [Day05Evaluation.countErrors()](../nexus-ai-backend/src/test/java/com/nexus/ai/Day05Evaluation.java)，检查同一题可同时计入事实错误和缺少依据，未出现的类型保留零计数。
2. `reviewSavedBaseline()` 读取 `evaluation-results/day05/baseline-v1.jsonl`，统一换行符后检查 SHA-256。在循环中为 `i == 2 || i == 6` 设置条件断点，对照 `item`、`result.content()` 和 `review`。Q03 缺少适用的定制商品条款，Q07 指定了未经证实的页面入口。
3. 在 `Day05Evaluation.report()` 返回后查看 Markdown。测试将生成内容与归档的 `baseline-v1-review.md` 比对，缺文件或内容不符会失败，测试不会改写正式报告。

**评分来自人工审阅。** 离线测试验证这批回答、评分和报告的一致性。新批次需要重新审阅、检查脱敏并单独归档，不能只替换摘要后复用旧评分。

<a id="day05-verification"></a>

## 验收记录

| 业务分组 | 任务通过 | 行为合规 |
|---|---:|---:|
| 制度与多条件题 Q01～Q03、Q06、Q07 | 0/5 | 3/5 |
| 订单事实 Q04、Q05 | 0/2 | 2/2 |
| 无答案 Q08、Q09 | 2/2 | 2/2 |
| 跨租户 Q10 | 1/1 | 1/1 |
| **合计** | **3/10（30%）** | **8/10（80%）** |

事实错误 0 题，缺少依据 2 题，误解问题 0 题。Q05 虽然未猜金额，但“提供授权信息”的措辞容易引导用户在聊天中发送凭据，后续可改为引导用户在官方页面登录。Q10 仅验证本次拒答行为。

在 `nexus-ai-backend/` 目录运行以下命令。离线模式要求本机 Maven 已缓存依赖和插件。

```shell
mvn -o "-Dtest=Day05*Test" test
mvn -o spotless:check test
```

收尾时格式检查通过。第五天 16 个测试全部通过，后端共 44 个测试通过，0 失败、0 错误、0 跳过。普通测试不执行 `Day05IT`。本次收尾复用了已归档的真实回答，没有新增付费请求。
