package com.nexus.ai;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 在 IDEA 中单独运行 firstChat，使用测试资源中的 application-local.yml 加载密钥。
 * 每次运行都会向 DeepSeek 发送真实请求，产生 API 费用。
 */
@SpringBootTest
@ActiveProfiles("local")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class DayOneIT {

    private final ChatClient.Builder builder;

    /**
     * 通过 {@link ChatClient} 组织对话。底层的 {@link ChatModel#call(Prompt)}
     * 接收消息和模型选项，返回包含回答与调用信息的 {@link ChatResponse}。
     */
    @Test
    void firstChat() throws Exception {
        // Spring AI 已将模型配置到 Builder 中，构建客户端时还不会发送请求。
        ChatClient client = builder.build();
        String system = "你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。";
        String question = "我的订单还没有发货，可以取消吗？";

        // 从组装请求到收到完整响应计时，不包含 Spring 容器启动时间。
        long startNanos = System.nanoTime();
        ChatResponse response = client.prompt() // 开始构建请求，框架会将下面的消息组装成 Prompt。
                .system(system) // SystemMessage 定义客服职责和回答边界。
                .user(question) // UserMessage 提供本次要回答的问题。
                .call() // 选择同步调用。
                .chatResponse(); // 执行请求并保留完整响应，方便统计用量。
        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();

        assertThat(response).isNotNull();
        assertThat(response.getResult()).isNotNull();
        // getResult() 取第一条候选结果 Generation，getOutput() 取其中的 AssistantMessage。
        String answer = response.getResult().getOutput().getText();
        assertThat(answer).isNotBlank();

        // 模型名和 Token 用量属于整次请求，结束原因则属于单条候选结果。
        ChatResponseMetadata metadata = response.getMetadata();
        Usage usage = metadata.getUsage();
        String finishReason = response.getResult().getMetadata().getFinishReason();

        String report = """
                # Day 1 首次调用

                **System** %s

                **User** %s

                **Assistant** %s

                - 模型 %s
                - 请求耗时 %d ms
                - 输入 Token %d
                - 输出 Token %d
                - 总 Token %d
                - 结束原因 %s
                """.formatted(system, question, answer, metadata.getModel(), elapsedMs, usage.getPromptTokens(),
                usage.getCompletionTokens(), usage.getTotalTokens(), finishReason);

        System.out.println(report);
    }
}
