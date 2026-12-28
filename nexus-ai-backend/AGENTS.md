# Nexus AI 后端编码规范

## Java 与 Lombok

- 源码、测试和 Java 示例使用显式类型，禁用 `var` 和 Lombok `val`。类名用大驼峰，方法和变量用小驼峰，常量用大写下划线。数值名称体现单位，如 `timeoutMs`。
- Spring 业务组件使用 Lombok `@RequiredArgsConstructor` 和 `private final` 字段进行构造器注入，避免字段注入。实体逐行调用 setter。Spring AI 等构建器可链式调用。
- 中文注释解释设计原因和边界条件。接口方法、DTO 和配置字段用中文 Javadoc 说明含义、单位和约束。record 组件用 `@param` 说明。控制台提示使用中文。

## Spring 与接口

- Controller 接收并校验请求，调用 Service 后转换响应。Service 负责业务校验、事务和数据访问，避免循环依赖。
- 查询用 GET，创建用 POST，完整更新用 PUT，删除用 DELETE。请求按用途命名为 `XxxQueryRequest`、`XxxCreateRequest` 等，响应 `XxxVO` 只暴露必要字段。
- 同一前缀下的多个配置项用 `@ConfigurationProperties` 统一绑定，保留默认值和单位说明。密钥不设默认值，禁止写入源码、日志或 Git。

## Spring AI 与测试

- 按学习日命名的 Java 类使用两位数字编号，例如 `Day01IT`、`Day02Http` 和 `Day03ValidationTest`。
- 分开构建系统指令和用户消息。模型输出经 Java 校验后再使用，权限、订单归属、操作资格和用户确认由后端核验。
- 配置合理的超时和重试次数。保留异常原因，区分超时、服务错误和响应解析失败。使用 try-with-resources 关闭自行创建的流和连接。
- 用 `System.nanoTime()` 计算调用耗时，记录模型名、耗时、Token 用量和结束原因。保存请求和回答前先脱敏。
- 普通测试不访问付费模型。真实调用测试以 `IT` 结尾，在 IDEA 中单独运行。测试密钥仅放在 Git 忽略的 `src/test/resources/application-local.yml`。

## 格式化与提交

- 使用 UTF-8、LF、4 空格缩进和 120 列目标行宽。Spotless 使用 `eclipse-formatter.xml`，保留行注释与 Javadoc 排版。只增删必要的 import，分组排序交给 IDEA。
- 在 `nexus-ai-backend/` 执行 `mvn spotless:check` 检查格式。未经明确授权不对整个项目运行 `mvn spotless:apply`。
- 遵循[根目录提交规则](../AGENTS.md)，每次提交须等待用户明确指令。获授权后用 `-DspotlessFiles` 限定拟提交的 Java 文件，复核暂存差异并保留未暂存的改动。
