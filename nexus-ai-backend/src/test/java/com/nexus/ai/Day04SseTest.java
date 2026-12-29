package com.nexus.ai;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.ByteBufFlux;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.nexus.ai.dto.ChatRequest;

import static org.assertj.core.api.Assertions.assertThat;

/** 两段 HTTP 都在本机随机端口运行，使用虚构密钥和模拟 DeepSeek 响应。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "logging.level.org.springframework.ai.chat.model.MessageAggregator=OFF")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day04SseTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static final AtomicReference<String> LAST_ENCODING = new AtomicReference<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicReference<JsonNode> LAST_MESSAGES = new AtomicReference<>();
    private static final Sinks.Empty<Void> CONTINUE = Sinks.empty();
    private static final CountDownLatch CANCELLED = new CountDownLatch(1);
    private static final CountDownLatch TURN_CANCELLED = new CountDownLatch(1);
    private static final String FIRST = chunk("您好", null);
    private static final String STOP = chunk("", "stop");
    private static final String USAGE = """
            data: {"id":"local","model":"deepseek-flash","created":1,"choices":[],\
            "usage":{"prompt_tokens":10,"completion_tokens":3,"total_tokens":13}}

            """;
    private static final String END = "data: [DONE]\n\n";

    private static final DisposableServer MODEL = HttpServer.create().host("127.0.0.1").port(0).compress(true)
            .route(routes -> routes.post("/chat/completions", (request, response) -> {
                REQUESTS.incrementAndGet();
                LAST_ENCODING.set(request.requestHeaders().get(HttpHeaders.ACCEPT_ENCODING));
                Flux<String> frames = request.receive().aggregate().asString().flatMapMany(Day04SseTest::reply);
                return response.header("Content-Type", "text/event-stream").send(ByteBufFlux.fromString(frames),
                        buffer -> true);
            })).bindNow(LIMIT);

    @LocalServerPort
    private int port;

    /** 同时覆盖全局和对话专用配置，防止测试环境中的真实地址或密钥参与本地实验。 */
    @DynamicPropertySource
    static void localModel(DynamicPropertyRegistry registry) {
        for (String prefix : new String[]{"spring.ai.deepseek.", "spring.ai.deepseek.chat."}) {
            registry.add(prefix + "base-url", () -> "http://127.0.0.1:" + MODEL.port());
            registry.add(prefix + "api-key", () -> "dummy");
        }
    }

    @AfterAll
    static void stopModel() {
        MODEL.disposeNow(LIMIT);
    }

    private static String chunk(String text, String reason) {
        return """
                data: {"id":"local","model":"deepseek-flash","created":1,\
                "choices":[{"index":0,"delta":{"role":"assistant","content":"%s"},"finish_reason":%s}]}

                """.formatted(text, reason == null ? "null" : "\"" + reason + "\"");
    }

    private static Flux<String> reply(String body) {
        // 直接检查发给模型的消息列表，避免根据模型回答猜测历史是否泄露。
        JsonNode messages = JSON.readTree(body).path("messages");
        LAST_MESSAGES.set(messages);
        String question = messages.get(messages.size() - 1).path("content").asString();
        if (question.equals("encoding-test")) {
            // 模拟 [DONE] 已到达、HTTP 响应尚未结束的情况。
            return Flux.just(FIRST, STOP, USAGE, END).concatWith(Mono.never());
        }
        if (question.equals("memory-cancel")) {
            return Flux.just(FIRST).concatWith(Mono.never()).doOnCancel(TURN_CANCELLED::countDown);
        }
        if (question.startsWith("memory-")) {
            return Flux.just(FIRST, chunk("，已记录", null), STOP, USAGE, END);
        }
        if (body.contains("cancel-test")) {
            // 保持模型连接打开。只有下游断开后取消传回本机模型，测试才会通过。
            return Flux.just(FIRST).concatWith(Mono.never()).doOnCancel(CANCELLED::countDown);
        }
        if (body.contains("broken-test")) {
            return Flux.just(FIRST, END);
        }
        if (body.contains("length-test")) {
            return Flux.just(FIRST, chunk("", "length"), END);
        }
        if (body.contains("error-test")) {
            return Flux.just(FIRST, "data: invalid-json\n\n");
        }
        // 收到第一段后测试才放行余下数据，若接口缓存全文后一次返回，这里就会超时。
        return Flux.just(FIRST).concatWith(
                CONTINUE.asMono().thenMany(Flux.just(chunk(" ", null), chunk("请提供订单号", null), STOP, USAGE, END)));
    }

    private WebClient.ResponseSpec request(String message) {
        return WebClient.create().post().uri("http://127.0.0.1:" + port + "/api/chat/stream")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(new ChatRequest(message, null)).retrieve();
    }

    private Flux<ServerSentEvent<String>> events(String message) {
        return request(message).bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
        });
    }

    /** 客户端收到首段后才放行后续响应，验证真正的逐段传输和单次上游调用。 */
    @Order(1)
    @Test
    void streamBeforeModelCompletes() {
        int before = REQUESTS.get();
        StepVerifier.create(events("stream-test")).assertNext(event -> {
            assertThat(event.event()).isEqualTo("delta");
            assertThat(event.data()).isEqualTo("{\"text\":\"您好\"}");
            CONTINUE.tryEmitEmpty();
        }).assertNext(event -> assertThat(event.data()).isEqualTo("{\"text\":\" \"}"))
                .assertNext(event -> assertThat(event.data()).contains("请提供订单号")).assertNext(event -> {
                    assertThat(event.event()).isEqualTo("done");
                    assertThat(event.data()).contains("deepseek-flash", "STOP", "\"totalTokens\":13", "firstTextMs",
                            "elapsedMs");
                }).expectComplete().verify(LIMIT);
        assertThat(REQUESTS.get()).isEqualTo(before + 1);
    }

    /** 参数校验必须先于模型调用，避免无效输入消耗配额。 */
    @Order(2)
    @Test
    void rejectBlankBeforeCallingModel() {
        int before = REQUESTS.get();
        assertThat(request("  ").onStatus(status -> status.value() == 400, response -> Mono.empty()).toBodilessEntity()
                .block(LIMIT).getStatusCode().value()).isEqualTo(400);
        assertThat(REQUESTS.get()).isEqualTo(before);
    }

    /** 模拟上游结束传输却漏掉模型结束原因，验证客户端收到 error 而非 done。 */
    @Order(3)
    @Test
    void reportMissingFinishReason() {
        StepVerifier.create(events("broken-test")).assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("error")).expectComplete().verify(LIMIT);
    }

    /** 客户端取消后，等待模拟模型侧的回调，确认取消跨越了两段 HTTP 连接。 */
    @Order(4)
    @Test
    void cancelAfterFirstEvent() throws InterruptedException {
        StepVerifier.create(events("cancel-test")).assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .thenCancel().verify(LIMIT);
        assertThat(CANCELLED.await(5, TimeUnit.SECONDS)).as("模拟模型应观察到连接取消").isTrue();
    }

    /** 模型触及长度上限时，客户端需要知道文本可能被截断，缺失的用量保持为 null。 */
    @Order(5)
    @Test
    void preserveLengthWithoutUsage() {
        StepVerifier.create(events("length-test")).assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .assertNext(event -> {
                    assertThat(event.event()).isEqualTo("done");
                    assertThat(event.data()).contains("LENGTH", "\"totalTokens\":null");
                }).expectComplete().verify(LIMIT);
    }

    /** 首段发出后无法改写 HTTP 状态码，后续解码异常通过脱敏的业务事件告知客户端。 */
    @Order(6)
    @Test
    void rejectInvalidUpstreamFrame() {
        StepVerifier.create(events("error-test")).assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .assertNext(event -> {
                    assertThat(event.event()).isEqualTo("error");
                    assertThat(event.data()).contains("回答生成中断").doesNotContain("invalid-json");
                }).expectComplete().verify(LIMIT);
    }

    /** 模拟一个独立浏览器，共享自己的 SESSION Cookie，不向其他浏览器传递。 */
    private final class Browser {
        private String sessionId;

        Flux<ServerSentEvent<String>> stream(String conversationId, String message) {
            WebClient.RequestBodySpec post = WebClient.create().post()
                    .uri("http://127.0.0.1:" + port + "/api/chat/stream").contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM);
            if (sessionId != null) {
                post.cookie("SESSION", sessionId);
            }
            return post.bodyValue(new ChatRequest(message, conversationId)).exchangeToFlux(response -> {
                ResponseCookie cookie = response.cookies().getFirst("SESSION");
                if (cookie != null) {
                    sessionId = cookie.getValue();
                }
                return response.bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                });
            });
        }

        List<String> ask(String conversationId, String message) {
            List<ServerSentEvent<String>> events = stream(conversationId, message).collectList().block(LIMIT);
            assertThat(events).isNotEmpty();
            assertThat(events.getLast().event()).isEqualTo("done");
            return LAST_MESSAGES.get().valueStream()
                    .map(item -> item.path("role").asString() + ":" + item.path("content").asString())
                    .filter(line -> !line.startsWith("system:")).toList();
        }
    }

    /** 同一窗口第二次调用必须携带上一轮问答，且助手的两个片段应合并为一条消息。 */
    @Order(7)
    @Test
    void rememberCompleteTurn() {
        Browser browser = new Browser();
        assertThat(browser.ask("order", "memory-A001")).containsExactly("user:memory-A001");
        assertThat(browser.ask("order", "memory-follow")).containsExactly("user:memory-A001", "assistant:您好，已记录",
                "user:memory-follow");
    }

    /** 同一个浏览器可切换窗口，不同浏览器使用相同编号也互不可见。 */
    @Order(8)
    @Test
    void isolateBrowsersAndConversations() {
        Browser alice = new Browser();
        Browser bob = new Browser();
        alice.ask("order", "memory-A001");
        assertThat(alice.ask("refund", "memory-refund")).containsExactly("user:memory-refund");
        assertThat(bob.ask("order", "memory-B002")).containsExactly("user:memory-B002");
        assertThat(alice.ask("order", "memory-checkA")).containsExactly("user:memory-A001", "assistant:您好，已记录",
                "user:memory-checkA");
        assertThat(bob.ask("order", "memory-checkB")).containsExactly("user:memory-B002", "assistant:您好，已记录",
                "user:memory-checkB");
    }

    /** 窗口保留最近三轮。截断的追问不能挤掉成功问答，省略编号则完全跳过记忆。 */
    @Order(9)
    @Test
    void boundHistoryAndDiscardTruncatedTurn() {
        Browser browser = new Browser();
        for (int i = 1; i <= 4; i++) {
            browser.ask("order", "memory-" + i);
        }
        browser.ask("order", "length-test");
        assertThat(browser.ask(null, "memory-single")).containsExactly("user:memory-single");
        assertThat(browser.ask("order", "memory-5")).containsExactly("user:memory-2", "assistant:您好，已记录",
                "user:memory-3", "assistant:您好，已记录", "user:memory-4", "assistant:您好，已记录", "user:memory-5");
    }

    /** 已经发出部分正文后取消或报错，下一轮仍从最后一次正常结束的回答继续。 */
    @Order(10)
    @Test
    void discardCancelledAndFailedTurns() throws InterruptedException {
        Browser browser = new Browser();
        browser.ask("order", "memory-A001");
        StepVerifier.create(browser.stream("order", "memory-cancel"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("delta")).thenCancel().verify(LIMIT);
        assertThat(TURN_CANCELLED.await(5, TimeUnit.SECONDS)).isTrue();
        StepVerifier.create(browser.stream("order", "error-test"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("error")).expectComplete().verify(LIMIT);
        assertThat(browser.ask("order", "memory-again")).containsExactly("user:memory-A001", "assistant:您好，已记录",
                "user:memory-again");
    }

    /** 让订单窗口停在首段，验证同一窗口拒绝重复提交，另一窗口仍能独立完成。 */
    @Order(11)
    @Test
    void rejectConcurrentTurnOnlyInSameWindow() {
        Browser browser = new Browser();
        browser.ask("order", "memory-A001");
        StepVerifier.create(browser.stream("order", "memory-cancel"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("delta")).then(() -> {
                    StepVerifier.create(browser.stream("order", "memory-duplicate"))
                            .assertNext(event -> assertThat(event.event()).isEqualTo("error")).expectComplete()
                            .verify(LIMIT);
                    assertThat(browser.ask("refund", "memory-refund")).containsExactly("user:memory-refund");
                }).thenCancel().verify(LIMIT);
    }

    /** 普通 WebClient 访问同一个地址仍按默认方式协商压缩，只有 DeepSeek 流使用 identity。 */
    @Order(12)
    @Test
    void disableCompressionOnlyForDeepSeekStream(@Autowired WebClient.Builder builder) {
        StepVerifier.create(events("encoding-test")).assertNext(event -> assertThat(event.event()).isEqualTo("delta"))
                .assertNext(event -> assertThat(event.event()).isEqualTo("done")).expectComplete().verify(LIMIT);
        assertThat(LAST_ENCODING.get()).isEqualTo("identity");

        builder.build().post().uri("http://127.0.0.1:" + MODEL.port() + "/chat/completions")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"messages\":[{\"content\":\"memory-control\"}]}")
                .retrieve().toBodilessEntity().block(LIMIT);
        assertThat(LAST_ENCODING.get()).contains("gzip");
    }
}
