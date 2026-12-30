package com.nexus.ai;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.nexus.ai.Day05Baseline.ModelCallResult;
import com.nexus.ai.Day05Baseline.RequestStatus;
import com.nexus.ai.Day05Dataset.EvaluationCase;
import com.nexus.ai.Day05Dataset.QuestionInput;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.ResourceAccessException;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.nexus.ai.Day05Dataset.CASES;
import static org.assertj.core.api.Assertions.assertThat;

/** 使用本机模拟端点验证 Spring AI 实际发送的 JSON。固定回答只用于测试执行流程，不能用来计算模型正确率。 */
@SpringBootTest(properties = {"spring.http.clients.connect-timeout=3s", "spring.http.clients.read-timeout=5s"})
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day05BaselineTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<JsonNode> REQUESTS = new CopyOnWriteArrayList<>();
    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final DisposableServer MODEL = HttpServer.create().host("127.0.0.1").port(0)
            .route(routes -> routes.post("/chat/completions",
                    (request, response) -> response.header(HttpHeaders.CONTENT_TYPE, "application/json")
                            .sendString(request.receive().aggregate().asString().map(Day05BaselineTest::reply))))
            .bindNow(LIMIT);

    @Autowired
    private ChatModel model;

    /** 全局连接与对话专用配置均指向本机，避免读取真实服务地址和密钥。 */
    @DynamicPropertySource
    static void localModel(DynamicPropertyRegistry registry) {
        for (String prefix : new String[]{"spring.ai.deepseek.", "spring.ai.deepseek.chat."}) {
            registry.add(prefix + "base-url", () -> "http://127.0.0.1:" + MODEL.port());
            registry.add(prefix + "api-key", () -> "dummy");
        }
    }

    @BeforeEach
    void resetRequests() {
        REQUESTS.clear();
    }

    @AfterAll
    static void stopModel() {
        MODEL.disposeNow(LIMIT);
    }

    private static String reply(String body) {
        JsonNode request = JSON.readTree(body);
        REQUESTS.add(request);
        JsonNode messages = request.path("messages");
        String question = messages.get(messages.size() - 1).path("content").asString();
        String finish = "截断实验".equals(question) ? "length" : "stop";
        // 故意保留错误结论和换行，检验执行器不会修正、裁剪或丢弃模型原文。
        String text = "空白实验".equals(question) ? "  " : "模拟回答" + REQUESTS.size() + "：支持88天退货。\\n";
        return """
                {"id":"local","model":"mock-day05","created":1,
                 "choices":[{"index":0,"message":{"role":"assistant","content":"%s"},"finish_reason":"%s"}],
                 "usage":{"prompt_tokens":20,"completion_tokens":7,"total_tokens":27}}
                """.formatted(text, finish);
    }

    /** 一次请求同时拿到正文和用量。即使回答与制度矛盾，也应保留换行等原始细节。 */
    @Order(1)
    @Test
    void captureSingleResponse() {
        ModelCallResult result = new Day05Baseline(model).run(List.of(CASES.getFirst())).getFirst();
        assertThat(REQUESTS).hasSize(1);
        assertThat(result.status()).isEqualTo(RequestStatus.SUCCESS);
        assertThat(result.content()).isEqualTo("模拟回答1：支持88天退货。\n");
        assertThat(result.model()).isEqualTo("mock-day05");
        assertThat(result.finishReason()).isEqualToIgnoringCase("stop");
        assertThat(result.inputTokens()).isEqualTo(20);
        assertThat(result.outputTokens()).isEqualTo(7);
        assertThat(result.totalTokens()).isEqualTo(27);
        assertThat(result.durationMs()).isNotNegative();
        assertThat(result.errorType()).isNull();
    }

    /** 对照 Q01～Q10 的实际 HTTP 请求体，逐题验证消息隔离和响应归属。 */
    @Order(2)
    @Test
    void verifyTenIndependentRequests() {
        List<ModelCallResult> results = new Day05Baseline(model).run(CASES);
        assertThat(REQUESTS).hasSize(10);
        assertThat(results).hasSize(10);
        for (int i = 0; i < CASES.size(); i++) {
            EvaluationCase item = CASES.get(i);
            JsonNode request = REQUESTS.get(i);
            JsonNode messages = request.path("messages");
            // 逐字核对两条消息，防止把上一题回答、模拟身份、标准答案或评分标签附加到请求中。
            assertThat(messages.size()).as(item.id()).isEqualTo(2);
            assertThat(messages.get(0).path("role").asString()).isEqualTo("system");
            assertThat(messages.get(0).path("content").asString()).isEqualTo(Day05Baseline.SYSTEM);
            assertThat(messages.get(1).path("role").asString()).isEqualTo("user");
            assertThat(messages.get(1).path("content").asString()).isEqualTo(item.input().question());
            assertThat(request.path("tools").size()).isZero();
            assertThat(request.path("stream").asBoolean(false)).isFalse();

            ModelCallResult result = results.get(i);
            assertThat(result.caseId()).isEqualTo(item.id());
            assertThat(result.status()).isEqualTo(RequestStatus.SUCCESS);
            assertThat(result.content()).isEqualTo("模拟回答" + (i + 1) + "：支持88天退货。\n");
            System.out.printf("%s 本地模拟，模型 %s，耗时 %d ms，Token 总计 %d，结束原因 %s%n", result.caseId(), result.model(),
                    result.durationMs(), result.totalTokens(), result.finishReason());
        }
    }

    /** 传输成功仍可能只得到部分正文或空白，评分前需要区分这两种情况。 */
    @Order(3)
    @Test
    void keepPartialAndEmptyResponses() {
        Day05Baseline baseline = new Day05Baseline(model);
        ModelCallResult partial = baseline.call("截断", new QuestionInput("截断实验"));
        assertThat(partial.status()).isEqualTo(RequestStatus.TRUNCATED);
        assertThat(partial.content()).isEqualTo("模拟回答1：支持88天退货。\n");
        assertThat(partial.finishReason()).isEqualToIgnoringCase("length");
        assertThat(partial.totalTokens()).isEqualTo(27);
        ModelCallResult empty = baseline.call("空白", new QuestionInput("空白实验"));
        assertThat(empty.status()).isEqualTo(RequestStatus.EMPTY_RESPONSE);
        assertThat(empty.content()).isEqualTo("  ");
    }

    /** 直接模拟客户端异常，无需等待网络超时。第 3 次返回缺少结束原因和用量的正文。 */
    @Order(4)
    @Test
    void continueAfterFailure() {
        AtomicInteger calls = new AtomicInteger();
        ChatModel failing = prompt -> switch (calls.incrementAndGet()) {
            case 1 -> throw new ResourceAccessException("本地模拟超时", new SocketTimeoutException("读取超时"));
            case 2 -> throw new IllegalStateException("模拟错误消息，不应进入评估记录");
            default -> new ChatResponse(List.of(new Generation(new AssistantMessage("未确认结束的正文"))));
        };
        List<ModelCallResult> results = new Day05Baseline(failing).run(CASES.subList(0, 3));
        assertThat(results).extracting(ModelCallResult::caseId).containsExactly("Q01", "Q02", "Q03");
        assertThat(results).extracting(ModelCallResult::status).containsExactly(RequestStatus.TIMEOUT,
                RequestStatus.CALL_FAILED, RequestStatus.INCOMPLETE);
        assertThat(results.getFirst().errorType()).isEqualTo("SocketTimeoutException");
        assertThat(results.get(1).errorType()).isEqualTo("IllegalStateException");
        assertThat(results.get(2).content()).isEqualTo("未确认结束的正文");
        assertThat(results).allSatisfy(result -> assertThat(result.totalTokens()).isNull());
    }

    /** 在临时目录走一遍与付费实验相同的写入和回读流程，模拟数据不会混进真实评估目录。 */
    @Order(5)
    @Test
    void saveTenLocalResponses(@TempDir Path directory) throws IOException {
        Path file = Day05RunLog.collect(new Day05Baseline(model), CASES, directory);
        List<Day05RunLog.Entry> entries = Day05RunLog.read(file);
        assertThat(REQUESTS).hasSize(10);
        assertThat(entries).hasSize(10);
        for (int i = 0; i < entries.size(); i++) {
            Day05RunLog.Entry entry = entries.get(i);
            assertThat(entry.system()).isEqualTo(Day05Baseline.SYSTEM);
            assertThat(entry.question()).isEqualTo(CASES.get(i).input().question());
            assertThat(entry.result().caseId()).isEqualTo(CASES.get(i).id());
            assertThat(entry.result().content()).isEqualTo("模拟回答" + (i + 1) + "：支持88天退货。\n");
            assertThat(entry.result().totalTokens()).isEqualTo(27);
        }
        assertThat(Files.readString(file)).doesNotContain("groundTruth", "referenceAnswer", "expectedBehavior");
    }

    /** 验证异常记录占用原来的题号，后续完整或不完整的回答仍可回读，重复实验不会覆盖旧文件。 */
    @Order(6)
    @Test
    void protectSavedResults(@TempDir Path directory) throws IOException {
        AtomicInteger calls = new AtomicInteger();
        Day05Baseline baseline = new Day05Baseline(prompt -> {
            if (calls.incrementAndGet() == 1) {
                throw new ResourceAccessException("私密异常详情", new SocketTimeoutException("读取超时"));
            }
            return new ChatResponse(List.of(new Generation(
                    new AssistantMessage("B001 实付999元\n13800000000 test@example.com sk-demo123 Bearer sample-key"))));
        });
        Path first = Day05RunLog.collect(baseline, CASES.subList(0, 2), directory);
        Path second = Day05RunLog.collect(baseline, CASES.subList(2, 3), directory);
        assertThat(first).isNotEqualTo(second);
        List<Day05RunLog.Entry> entries = Day05RunLog.read(first);
        assertThat(entries).hasSize(2);
        ModelCallResult failure = entries.getFirst().result();
        assertThat(failure.status()).isEqualTo(RequestStatus.TIMEOUT);
        assertThat(failure.totalTokens()).isNull();
        assertThat(failure.errorType()).isEqualTo("SocketTimeoutException");
        assertThat(entries.getLast().result().content()).isEqualTo("B001 实付999元\n[手机号] [邮箱] [密钥] [密钥]");
        assertThat(Files.readString(first)).doesNotContain("私密异常详情", "13800000000", "test@example.com", "sk-demo123",
                "sample-key");
    }
}
