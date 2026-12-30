# Java 转 AI 应用开发 · 30 天项目实战

目标是独立开发、部署并评估一个 Java 智能售后助手。默认以电商售后为模拟场景。每天安排 1 小时阅读、4 小时编码、1 小时验证、1 小时实验复盘，余下时间机动。第 7、14、21、28 天可安排半天休整。

**先跑通一条业务流程**　用户询问能否取消订单 → 引用生效条款 → 查询本人订单 → 后端判断资格 → 用户确认 → 创建模拟申请。只使用虚构数据，不连接真实交易。

**环境**　使用本机 Maven 和 JDK 25，用 [Initializr](https://start.spring.io/) 生成兼容的稳定版依赖组合，在 `nexus-ai-backend/` 目录下运行 Maven 命令。只选一家支持工具调用的模型服务，本地密钥保存在 Git 忽略的 `nexus-ai-backend/src/test/resources/application-local.yml` 中，并设置费用上限。没有 API 账号时可从 [Ollama](https://ollama.com/library/qwen3/tags) 小模型做对话实验，工具调用单独验证。嵌入模型另选，记录模型名、维度与版本。先用 Markdown、PostgreSQL + pgvector 和单体应用，暂缓前端和微服务拆分。

**时间不足时**　保留授权、引用、检索对比、确认、幂等、回归和演示。先删本地模型对比与界面美化。每天结束时保留一个可复现的结果，等你明确要求后再提交到 Git。

## 第 1 阶段 · 首次调用与基线

### Day 1　[入门参考](https://docs.spring.io/spring-ai/reference/get-started/quickstart.html)

- [知识点 · 消息、Token、上下文与 Spring AI](knowledge/day01.md)

- [x] 了解消息、Token 和上下文。用 Initializr 建 Maven 项目，完成第一次模型请求。[首次调用记录](day1.md)
- **验收**　保存脱敏请求和回答，写下模型名、耗时和 Token 用量。



### Day 2　[入门参考](https://docs.spring.io/spring-ai/reference/get-started/quickstart.html)

- [知识点 · HTTP 请求、响应与超时](knowledge/day02.md)

- [x] 用 Java HttpClient 重放昨天的请求，再用 Day 1 的 `Day01IT.firstChat()` 对照 ChatClient 的结果。[IDEA 实战步骤](day2.md)
- **验收**　能指出消息、用量、结束原因，模拟超时并返回明确错误。



### Day 3　[概念参考](https://docs.spring.io/spring-ai/reference/concepts.html)

- [知识点 · 提示词、结构化输出与校验](knowledge/day03.md)

- [x] 做工单分类，映射到 Java record，校验分类枚举和必要字段。[IDEA 实战步骤](day3.md)
- **验收**　用 10 条合成工单分别统计格式正确数和分类正确数。



### Day 4　[对话参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [知识点 · Reactor、SSE、多轮对话与会话隔离](knowledge/day04.md)

- [第一阶段实验指南](day4.md)　用 Reactor 在本地模拟分段输出、异常恢复和取消订阅。
- [第二阶段实验指南](day4.md#day04-stream)　用 ChatClient 流式调用 DeepSeek，在控制台逐段显示回答。
- [第三阶段实验指南](day4.md#day04-response)　用同一次流式请求收集回答、模型名称、结束原因、Token 用量和耗时。
- [第四阶段实验指南](day4.md#day04-sse)　用 WebFlux 提供单轮 SSE 对话接口，验证分段响应、错误和断开连接。
- [第五阶段实验指南](day4.md#day04-memory)　使用 Session Memory、SessionAdvisors 和 conversationId 实现多轮对话，验证匿名会话隔离与消息窗口。
- [x] 实现 SSE 输出与会话隔离，给上下文设消息预算。
- **验收**　录制一次取消请求，证明两个用户无法读到彼此历史。[本地验收记录](day4.md#day04-verification)



### Day 5　[对话参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [知识点 · 模型幻觉、基线评测与 RAG](knowledge/day05.md) · [五阶段实战](day5.md) · [逐题评测报告](../nexus-ai-backend/evaluation-results/day05/baseline-v1-review.md)
- [x] 建立售后助手基线，准备两个租户的 5 笔模拟订单、9 条虚构售后规则和 10 道评测题，含 2 道无答案题。
- **验收**　未接入知识库和订单工具，10 题均正常完成并保留原始回答。任务通过 3/10，行为合规 8/10。事实错误 0 题、缺少依据 2 题、误解问题 0 题。[离线复盘与验收记录](day5.md#day05-verification)

## 第 2 阶段 · 知识库开发与检索评估

### Day 6　[向量参考](https://github.com/pgvector/pgvector)

- [ ] 启动 Docker Desktop，确认 docker version 有 Server。部署 pgvector，选定中文嵌入模型。
- **验收**　同义问法和精确编号各测 3 组，记录向量维度与前三名。



### Day 7　[向量参考](https://github.com/pgvector/pgvector)

- [ ] 准备 12 份 Markdown 制度，按标题切分，保存租户、版本、条款 ID、原文。
- **验收**　重复导入行数不变，更新条款后旧版本不再被检索。



### Day 8　[检索参考](https://docs.spring.io/spring-ai/reference/rag/index.html)

- [ ] 先标注 50 题，30 题调试，20 题封存。覆盖同义、编号、多条款、无答案与跨租户。
- **验收**　每题标允许引用的条款 ID 或期望拒答原因，近似问法放同一组。



### Day 9　[检索参考](https://docs.spring.io/spring-ai/reference/rag/index.html)

- [ ] 手写检索、拼接证据、生成回答三步，保留检索日志。
- **验收**　跑 30 道调试题，每次回答返回可追溯的条款 ID。



### Day 10　[检索参考](https://docs.spring.io/spring-ai/reference/rag/index.html)

- [ ] 对比按标题切分和固定长度切分，其他变量固定。
- **验收**　列出两组 Recall@5 和至少两个失败样本，解释为何选其中一组。



### Day 11　[向量参考](https://github.com/pgvector/pgvector)

- [ ] 对条款编号做精确匹配，与向量结果按排名融合。
- **验收**　记录编号题提升或退化。明确精确匹配与 BM25 的区别。



### Day 12　[检索参考](https://docs.spring.io/spring-ai/reference/rag/index.html)

- [ ] 实现证据不足时拒答，校验引用必须来自当次授权检索结果。
- **验收**　对无答案题和跨租户题逐题复核，有泄露就先修复。



### Day 13　[观测参考](https://docs.spring.io/spring-ai/reference/observability/)

- [ ] 冻结配置，在 20 道留出题上对比基线和改进方案。
- **验收**　发布本地评估报告，附原始结果、样本数、失误与局限。



### Day 14　[技术参考](https://docs.spring.io/spring-ai/reference/rag/index.html)

- [ ] 整理知识库测试脚本，固定语料版本和检索参数。
- **验收**　用一条命令重跑调试集，生成逐题结果和指标汇总。

## 第 3 阶段 · 工具调用与可靠执行

### Day 15　[对话参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [ ] 将订单查询封装为只读工具，用户身份取自后端认证上下文。
- **验收**　正确订单、订单不存在、越权三种场景都有测试。



### Day 16　[对话参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [ ] 查看一次完整工具调用记录，限制总步数、总时长和重复调用。
- **验收**　模拟工具一直超时与重复查询，证明请求能终止。



### Day 17　[协议参考](https://docs.spring.io/spring-ai/reference/tools/mcp.html)

- [ ] 将订单查询独立为本地 MCP Server，客户端发现工具并调用。
- **验收**　本地方法与 MCP 结果一致；服务断开时不编造状态。



### Day 18　[协议参考](https://docs.spring.io/spring-ai/reference/tools/mcp.html)

- [ ] 把查规则和查订单串起来，多个订单时要求澄清。
- **验收**　单订单、多订单、无订单和工具不可用分别演示。



### Day 19　[对话参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [ ] 设计售后草稿、待确认、已提交、已失效状态。确认绑定用户、订单、动作和有效期。
- **验收**　未确认、过期、篡改订单均不能提交，提交前重查资格。



### Day 20　[源码参考](https://github.com/spring-projects/spring-ai)

- [ ] 用唯一业务键实现模拟售后申请幂等，模拟写入后响应丢失。
- **验收**　并发重复确认 10 次只生成一条记录，重试查回原结果。



### Day 21　[技术参考](https://docs.spring.io/spring-ai/reference/tools/mcp.html)

- [ ] 联调查条款、查订单、用户确认与提交申请的完整流程。
- **验收**　模拟 MCP 断开后恢复，验证失败时未提交，恢复后经确认只生成一条申请。

## 第 4 阶段 · 评测、部署与项目验收

### Day 22　[观测参考](https://docs.spring.io/spring-ai/reference/observability/)

- [ ] 串联检索、模型、工具、确认的 traceId，日志默认隐藏敏感正文。
- **验收**　能从一次失败反查节点、时长、调用次数和模型用量。



### Day 23　[观测参考](https://docs.spring.io/spring-ai/reference/observability/)

- [ ] 建立 20 个任务用例，验证最终状态、引用、工具行为和拒绝动作。
- **验收**　输出通过数、总数及各失败原因，区分业务成功与 HTTP 成功。



### Day 24　[源码参考](https://github.com/spring-projects/spring-ai)

- [ ] 用固定工具响应做可复现回归，再选择少量真模型请求做重复实验。
- **验收**　报告分开列模拟测试与真模型结果，记录模型和提示词版本。



### Day 25　[入门参考](https://docs.spring.io/spring-ai/reference/get-started/quickstart.html)

- [ ] 可选用 Ollama 小模型对比 10 条分类题。时间不足就修复高频失败。
- **验收**　同题对比正确数、耗时和资源占用，标注冷启动。



### Day 26　[技术参考](https://docs.spring.io/spring-ai/reference/observability/)

- [ ] 为每次任务设置模型调用次数和 Token 预算。
- **验收**　分别触发两种限制，确认达到上限后不再发起新调用，日志可区分终止原因。

### Day 27　[源码参考](https://github.com/spring-projects/spring-ai)

- [ ] 补齐 README、环境变量样例、建表、种子数据和启动脚本。
- **验收**　从空数据库跑通演示，检查仓库无密钥、无真实客户数据。



### Day 28　[技术参考](https://docs.spring.io/spring-ai/reference/observability/)

- [ ] 复盘两个失败案例，记录复现步骤、根因和修复方案。
- **验收**　每个案例补一条回归测试，保留修复前后的测试结果。

### Day 29　[技术参考](https://docs.spring.io/spring-ai/reference/agents/chat-client.html)

- [ ] 在本地模拟模型超时和限流，验证服务降级与恢复。
- **验收**　模型不可用时仍可通过普通接口查询本人订单，恢复后对话正常，未产生重复申请。

### Day 30　[技术参考](https://docs.spring.io/spring-ai/reference/index.html)

- [ ] 按 README 从空环境启动项目，重跑知识库与售后流程测试，整理架构图及实验报告。
- **验收**　核对引用、权限、幂等和故障恢复结果，记录未解决问题及下一步改进计划。

## 实验记录模板

每行存一题。允许多个正确条款时以条款 ID 去重，避免同一条款切出多块抬高分数。

`case_id, split, tenant, question, expected_ids, expected_action, retrieved_ids, cited_ids, actual_action, elapsed_ms, input_tokens, output_tokens, verdict, notes`

- Recall@5 只对有标准证据的问题计算。逐题用前五条中命中的标准条款数除以该题标准条款总数，再取平均。
- 无答案和越权分别报告正确拒绝数与总数。人工复核回答中每个关键结论是否有证据支持，引用存在不等于引用正确。
- 对比方案使用同一份语料、问题和模型。留出集一旦用于调参，就应准备新的独立样本。小样本仅说明本次实验表现。
- 任务成功要求最终状态正确且没有额外写操作。越权读取与未经确认写入单列，出现一次就优先修复。

**延伸阅读**　[MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) · [Spring AI 官方文档](https://docs.spring.io/spring-ai/reference/index.html)
