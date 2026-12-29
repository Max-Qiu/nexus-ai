package com.nexus.ai.service;

import java.time.Duration;

import com.nexus.ai.dto.ChatRequest;
import com.nexus.ai.vo.ChatEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.publisher.SynchronousSink;

/** 售后对话。共享客户端只保留通用配置，记忆和统计数据按请求绑定。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatService {

    private static final String SYSTEM = "你是电商售后客服。用中文简短回答。没有订单数据和平台规则时，请说明需要核实什么，不要承诺结果。";

    private final ChatClient client;

    /**
     * 逐段转发正文，并在模型流正常结束后补发统计。首个响应或相邻响应等待超过 60 秒时取消上游。
     *
     * @param request 校验通过的用户问题和可选对话编号
     * @param history 当前匿名会话的历史，单轮请求传入 null
     * @return 由 WebFlux 订阅的事件流，取消订阅会沿处理链向上游传播
     */
    public Flux<ChatEvent> stream(ChatRequest request, ChatSession history) {
        return Flux.defer(() -> {
            ChatClient.ChatClientRequestSpec prompt = client.prompt().system(SYSTEM).user(request.message());
            if (request.conversationId() == null) {
                return generate(prompt);
            }
            String conversationId = request.conversationId();
            return history.turn(conversationId, memory -> {
                // Advisor 在请求前补入历史，在流完成时聚合并写入助手回答。无需手动重复添加消息。
                MessageChatMemoryAdvisor advisor = MessageChatMemoryAdvisor.builder(memory).build();
                return generate(prompt
                        .advisors(spec -> spec.advisors(advisor).param(ChatMemory.CONVERSATION_ID, conversationId)));
            });
        }).doFinally(signal -> {
            // 取消可能来自用户主动停止，也可能来自网络断开，不能据此判断服务商已停止计费。
            if (signal == SignalType.CANCEL) {
                log.info("对话订阅已取消");
            }
        }).onErrorResume(error -> {
            // SSE 可能已写出部分正文，不再尝试修改 HTTP 状态码。
            log.warn("模型流中断，异常类型为 {}", error.getClass().getSimpleName());
            return Flux.just(new ChatEvent.Error("回答生成中断，请稍后重试。"));
        });
    }

    /** 单轮和多轮共用输出逻辑，收到正文立即发送，等模型流完成后再构建统计。 */
    private Flux<ChatEvent> generate(ChatClient.ChatClientRequestSpec prompt) {
        StreamStats stats = new StreamStats();
        return prompt.stream().chatResponse().timeout(Duration.ofSeconds(60)).<ChatEvent>handle(stats::accept)
                .concatWith(Mono.fromSupplier(stats::finish));
    }

    /** 按序消费同一次订阅的响应。正文直接下发，统计对象无需重复拼接全文。 */
    private static final class StreamStats {

        private final long startNanos = System.nanoTime();
        // 0 毫秒也是有效测量值，用 -1 表示尚未收到正文。
        private long firstTextMs = -1;
        private String model;
        private String finishReason;
        private Usage usage;

        /**
         * 同一订阅的响应按顺序处理，单次回调最多发出一个正文事件。
         *
         * @param response 本次增量响应，正文、结束原因和用量可能分开到达
         * @param sink 当前 handle 回调的同步输出入口，只在本次回调中使用
         */
        void accept(ChatResponse response, SynchronousSink<ChatEvent> sink) {
            // 只携带用量的响应可能没有候选结果，先提取请求级元数据。
            String name = response.getMetadata().getModel();
            if (name != null && !name.isBlank()) {
                model = name;
            }
            // 跳过框架的空占位，保留最后一份实际用量，避免将累计统计重复相加。
            Usage current = response.getMetadata().getUsage();
            if (current != null && !(current instanceof EmptyUsage)) {
                usage = current;
            }
            Generation result = response.getResult();
            if (result == null) {
                return;
            }
            // 有些结束帧只带 finishReason，必须在过滤空文本之前读取。
            String reason = result.getMetadata().getFinishReason();
            if (reason != null && !reason.isBlank()) {
                finishReason = reason;
            }
            String text = result.getOutput().getText();
            // 单独的空格、换行或代码缩进也是正文。过滤空字符串即可，不能使用 isBlank()。
            if (text != null && !text.isEmpty()) {
                if (firstTextMs < 0) {
                    firstTextMs = elapsedMs();
                }
                sink.next(new ChatEvent.Delta(text));
            }
        }

        /** 传输正常结束仍可能缺少正文或结束原因。保留 LENGTH 等实际原因供客户端识别截断。 */
        ChatEvent finish() {
            if (firstTextMs < 0 || finishReason == null) {
                return new ChatEvent.Error("模型未返回完整的对话结果。");
            }
            return new ChatEvent.Done(model, finishReason, usage == null ? null : usage.getPromptTokens(),
                    usage == null ? null : usage.getCompletionTokens(), usage == null ? null : usage.getTotalTokens(),
                    firstTextMs, elapsedMs());
        }

        private long elapsedMs() {
            return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        }
    }
}
