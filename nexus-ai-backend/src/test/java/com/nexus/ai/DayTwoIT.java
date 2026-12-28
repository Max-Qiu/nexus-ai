package com.nexus.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 原生 HTTP 调用会产生费用。在 IDEA 中单独运行本测试，与 {@link DayOneIT#firstChat()} 对照。
 * 两次生成的文本可以不同，重点对照请求参数和响应字段。
 */
@SpringBootTest
@ActiveProfiles("local")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class DayTwoIT {

    private static final String SYSTEM = "你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。";
    private static final String QUESTION = "我的订单还没有发货，可以取消吗？";

    private final Environment environment;

    @Test
    void httpClientChat() throws Exception {
        // 第一步：按 DeepSeek 的字段名构造 JSON。Jackson 负责处理引号、换行等转义。
        JsonMapper mapper = new JsonMapper();
        String prefix = "spring.ai.deepseek.chat.";
        String model = environment.getRequiredProperty(prefix + "model");
        int maxTokens = environment.getRequiredProperty(prefix + "max-tokens", Integer.class);
        String thinking = environment.getRequiredProperty(prefix + "thinking.type");
        ObjectNode requestBody = mapper.createObjectNode();
        requestBody.put("model", model);
        ArrayNode messages = requestBody.putArray("messages");
        messages.addObject().put("role", "system").put("content", SYSTEM);
        messages.addObject().put("role", "user").put("content", QUESTION);
        requestBody.put("max_tokens", maxTokens);
        requestBody.putObject("thinking").put("type", thinking);
        requestBody.put("stream", false);
        String body = mapper.writeValueAsString(requestBody);
        System.out.println("请求体：" + body);

        // 第二步：密钥仅放在请求头。建连和等待响应分别设置超时。
        String apiKey = environment.getRequiredProperty("spring.ai.deepseek.api-key");
        String baseUrl = environment.getProperty("spring.ai.deepseek.base-url", "https://api.deepseek.com");
        URI endpoint = URI.create(baseUrl + "/chat/completions");
        String json;
        long elapsedMs;
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            long startNanos = System.nanoTime();
            json = DayTwoHttp.send(client, endpoint, apiKey, body, Duration.ofSeconds(30));
            elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        }

        // 第三步：从第一条候选结果取回答，从顶层 usage 取整次调用的用量。
        JsonNode root = mapper.readTree(json);
        System.out.println("原始响应：" + json);
        JsonNode choice = root.path("choices").path(0);
        String answer = choice.path("message").path("content").asString();
        String reason = choice.path("finish_reason").asString();
        JsonNode usage = root.path("usage");
        int inputTokens = usage.path("prompt_tokens").asInt();
        int outputTokens = usage.path("completion_tokens").asInt();
        int totalTokens = usage.path("total_tokens").asInt();

        System.out.printf("""
                [HttpClient] 模型 %s，耗时 %d ms
                回答：%s
                结束原因：%s
                Token 用量：输入 %d，输出 %d，总计 %d%n""", root.path("model").asString(), elapsedMs, answer, reason, inputTokens,
                outputTokens, totalTokens);
        assertThat(reason).as("本次期望正常结束，length 表示回答可能被截断").isEqualToIgnoringCase("stop");
        assertThat(answer).isNotBlank();
        assertThat(inputTokens).isPositive();
        assertThat(outputTokens).isPositive();
        assertThat(totalTokens).isEqualTo(inputTokens + outputTokens);
    }
}
