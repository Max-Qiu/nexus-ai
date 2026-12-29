package com.nexus.ai;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Day 4 第二、三阶段：对照文本流与完整响应流。复用 Day 1 的本地配置。
 * 在 IDEA 中单独运行一个方法会向 DeepSeek 发送一次计费请求，运行整个类会发送两次。
 */
@SpringBootTest
@ActiveProfiles("local")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day04IT {

    private static final String SYSTEM = "你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。";
    private static final String QUESTION = "我的订单还没有发货，可以取消吗？";

    private final ChatClient.Builder builder;

    /** 对照 Day04ReactorTest.streamAndAssembleReply()，用真实的模型文本流替换本地延迟片段。 */
    @Order(1)
    @Test
    void streamChat() {
        ChatClient client = builder.build();

        // 沿用 Day 1 的消息。stream 选择流式调用，content 提取文本片段，此处尚未订阅。
        Flux<String> chunks = client.prompt().system(SYSTEM).user(QUESTION).stream().content();

        // 回调可能在其他线程执行。片段的大小由服务和客户端决定，片段数不能当作 Token 用量。
        AtomicInteger chunkCount = new AtomicInteger();
        AtomicLong firstChunkMs = new AtomicLong();
        System.out.print("客服回答：");
        long startNanos = System.nanoTime();
        Mono<String> fullReply = chunks.doOnNext(chunk -> {
            if (chunkCount.incrementAndGet() == 1) {
                firstChunkMs.set(Duration.ofNanos(System.nanoTime() - startNanos).toMillis());
            }
            // 保留原有空格与换行，每段到达就刷新控制台，避免等待全文生成。
            System.out.print(chunk);
            System.out.flush();
        }).collect(StringBuilder::new, StringBuilder::append).map(StringBuilder::toString);

        // collect 在正常完成后才给出全文。只在测试线程用 block 订阅并限时等待，避免再次订阅触发重复请求。
        String answer = fullReply.block(Duration.ofSeconds(60));
        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        System.out.printf("%n首段耗时 %d ms，总耗时 %d ms，文本片段 %d 个%n", firstChunkMs.get(), elapsedMs, chunkCount.get());
        assertThat(answer).as("拼接后的客服回答").isNotBlank();
    }

    /** 第三阶段：一次订阅同时打印正文、拼接全文和收集元数据，避免为了统计用量再次调用模型。 */
    @Order(2)
    @Test
    void streamChatResponse() {
        ChatClient client = builder.build();
        Flux<ChatResponse> responses = client.prompt().system(SYSTEM).user(QUESTION).stream().chatResponse();

        // collect 为每次订阅创建独立的统计对象，按顺序处理每个响应，正常完成后才向测试线程交付汇总结果。
        System.out.print("客服回答：");
        long startNanos = System.nanoTime();
        StreamReport report = responses.collect(() -> new StreamReport(startNanos), StreamReport::accept)
                .block(Duration.ofSeconds(60));
        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();

        assertThat(report).isNotNull();
        report.printSummary(elapsedMs);
        assertThat(report.answer.toString()).as("拼接后的客服回答").isNotBlank();
        assertThat(report.model).as("响应中的模型名称").isNotBlank();
        // 流正常完成也可能是模型触及长度上限。本次客服问答预期自然结束。
        assertThat(report.finishReason).as("模型结束原因").isEqualToIgnoringCase("STOP");
    }

    /** 单次对话的统计。收集器按序接收响应，测试线程等到收集结束才读取字段。 */
    @RequiredArgsConstructor
    private static final class StreamReport {

        private final long startNanos;
        private final StringBuilder answer = new StringBuilder();
        private int responseCount;
        private int textCount;
        private long firstTextMs;
        private String model;
        private String finishReason;
        private Usage usage;

        void accept(ChatResponse response) {
            responseCount++;
            // 先读取请求级元数据。仅含用量的响应可能没有候选结果，也可能没有正文。
            ChatResponseMetadata metadata = response.getMetadata();
            if (metadata.getModel() != null && !metadata.getModel().isBlank()) {
                model = metadata.getModel();
            }
            // 保留最后一份实际用量，跳过框架的空占位，避免重复累加同一次请求的统计。
            Usage current = metadata.getUsage();
            if (current != null && !(current instanceof EmptyUsage)) {
                usage = current;
            }

            Generation result = response.getResult();
            if (result == null) {
                return;
            }
            // 结束原因属于候选结果。即使这一段没有文本，也要先读取它。
            String reason = result.getMetadata().getFinishReason();
            if (reason != null && !reason.isBlank()) {
                finishReason = reason;
            }
            String text = result.getOutput().getText();
            if (text == null || text.isEmpty()) {
                return;
            }
            // 保留单独出现的空格和换行。忽略开头没有正文的响应，首段耗时从请求开始算到首个非空文本。
            if (++textCount == 1) {
                firstTextMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            }
            answer.append(text);
            System.out.print(text);
            System.out.flush();
        }

        void printSummary(long elapsedMs) {
            System.out.printf("%n模型 %s，结束原因 %s%n", model, finishReason);
            System.out.printf("响应 %d 个，文本片段 %d 个，首段耗时 %d ms，总耗时 %d ms%n", responseCount, textCount, firstTextMs,
                    elapsedMs);
            if (usage == null) {
                System.out.println("本次流式响应未提供 Token 用量");
            } else {
                System.out.printf("Token 用量：输入 %d，输出 %d，总计 %d%n", usage.getPromptTokens(), usage.getCompletionTokens(),
                        usage.getTotalTokens());
            }
        }
    }
}
