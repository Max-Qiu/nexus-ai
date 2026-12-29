package com.nexus.ai.controller;

import com.nexus.ai.dto.ChatRequest;
import com.nexus.ai.service.ChatService;
import com.nexus.ai.service.ChatSession;
import com.nexus.ai.vo.ChatEvent;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Flux;

/** 将对话转换为 SSE。浏览器会话由 WebFlux 解析，客户端只能指定会话内的对话编号。 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    /**
     * WebFlux 负责订阅和逐段写出。这里额外调用 subscribe() 会创建独立订阅，可能重复调用模型。
     *
     * @param request 用户问题，校验失败时在调用模型前返回 HTTP 400
     * @param session 由服务端管理的匿名会话，同一个浏览器可在其中维护多个对话
     * @return 正文通过 delta 事件发送，客户端收到 done 或 error 后结束展示
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<ChatEvent>> stream(@Valid @RequestBody ChatRequest request, WebSession session) {
        // 写入会话属性后 WebFlux 会在响应中设置 SESSION Cookie。单轮请求不创建历史。
        ChatSession history = request.conversationId() == null
                ? null
                : (ChatSession) session.getAttributes().computeIfAbsent(ChatSession.class.getName(),
                        key -> new ChatSession());
        return chatService.stream(request, history).map(event -> {
            // 穷举密封接口的实现，新增事件类型时编译器会提醒补齐协议映射。
            String name = switch (event) {
                case ChatEvent.Delta delta -> "delta";
                case ChatEvent.Done done -> "done";
                case ChatEvent.Error error -> "error";
            };
            // 交给 WebFlux 将对象序列化为 data 中的 JSON，保留文本中的换行与引号。
            return ServerSentEvent.builder(event).event(name).build();
        });
    }
}
