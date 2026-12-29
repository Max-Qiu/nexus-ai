# Day 1 首次调用

[Day 1 知识点](knowledge/day01.md)

**System** 你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。

**User** 我的订单还没有发货，可以取消吗？

**Assistant** 可以，但需先核实：您的订单号、当前订单状态（是否已进入备货/出库）、商品是否为定制或预售类。若未发货通常可申请取消，但最终以平台和商家规则为准，我无法保证一定成功。请提供订单号，我帮您确认。

- 模型 deepseek-flash
- 请求耗时 2132 ms
- 输入 Token 41
- 输出 Token 64
- 总 Token 105
- 结束原因 STOP

## 复盘

41 个输入 Token 包含系统指令、用户问题及消息格式。64 个输出 Token 来自模型生成的回答。两者相加为 105。2132 ms 是从构建提示到拿到完整响应的耗时，不含 Spring Boot 启动时间。

模型提到了备货、出库等条件，但并没有拿到平台规则或订单数据。开头的“可以”和末尾的“我帮您确认”超出了现有信息和程序能力。后续可以要求模型明确说明暂时无法查询订单，并比较回答的变化。

## 在 IDEA 中运行

1. 用 IDEA 打开 `nexus-ai-backend/pom.xml`，等待 Maven 导入完成，使用 JDK 25。
2. 确认 `src/test/resources/application-local.yml` 已填写密钥。新环境可复制同目录的 `application-local.example.yml` 后填写。只分享示例文件。
3. 打开 [Day01IT.java](../nexus-ai-backend/src/test/java/com/nexus/ai/Day01IT.java)，点击 `firstChat()` 左侧的运行按钮。测试通过 `@ActiveProfiles("local")` 加载本地配置，每次运行会发起一次计费请求。
4. 在 IDEA 控制台查看回答、模型名称、耗时、Token 用量和结束原因。测试仅打印结果，不写入报告文件。

普通 `mvn test` 和 `mvn package` 默认跳过以 IT 结尾的集成测试。在 IDEA 中运行整个测试目录可能触发真实调用。
