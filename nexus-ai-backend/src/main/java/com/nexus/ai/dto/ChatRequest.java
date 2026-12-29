package com.nexus.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 客服对话请求。系统指令和浏览器会话归属由服务端管理。
 *
 * @param message 用户问题，非空白且最多 2000 个字符
 * @param conversationId 当前浏览器会话内的对话编号，1 到 64 位字母、数字、下划线或短横线，省略时不读写历史
 */
public record ChatRequest(@NotBlank @Size(max = 2000) String message,
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String conversationId) {
}
