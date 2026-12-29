package com.nexus.ai.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import com.nexus.ai.vo.ChatEvent;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.Message;
import reactor.core.publisher.Flux;

/**
 * 一个 WebSession 持有一个实例，历史随匿名会话释放。不同浏览器即使指定相同编号也不会共用历史。
 * 这里只保留最近的完整问答，窗口按消息条数计算，不等同于 Token 预算。
 */
public final class ChatSession {

    private static final int MAX_MESSAGES = 6;

    private final Map<String, List<Message>> histories = new ConcurrentHashMap<>();
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    /**
     * Advisor 会在调用模型之前写入用户消息，因此每轮都用独立的工作副本。
     * 仅在模型正常结束时保存新窗口，取消、异常和截断不会把半轮对话带到下一次请求。
     */
    Flux<ChatEvent> turn(String conversationId, Function<ChatMemory, Flux<ChatEvent>> generate) {
        return Flux.defer(() -> {
            // 同一窗口的两次并发追问不能基于同一份旧历史互相覆盖。不同编号可并行生成。
            if (!active.add(conversationId)) {
                return Flux.just(new ChatEvent.Error("该对话正在生成回答，请稍后再试。"));
            }
            return Flux.defer(() -> {
                ChatMemory memory = MessageWindowChatMemory.builder().maxMessages(MAX_MESSAGES).build();
                List<Message> history = histories.get(conversationId);
                if (history != null) {
                    memory.add(conversationId, history);
                }
                return generate.apply(memory).doOnNext(event -> {
                    if (event instanceof ChatEvent.Done done && "STOP".equalsIgnoreCase(done.finishReason())) {
                        histories.put(conversationId, List.copyOf(memory.get(conversationId)));
                    }
                });
            }).doFinally(signal -> active.remove(conversationId));
        });
    }
}
