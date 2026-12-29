package com.nexus.ai.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring AI 根据当前环境的 DeepSeek 配置提供 Builder，密钥由自动配置读取。 */
@Configuration(proxyBeanMethods = false)
class ChatConfig {

    /** 构建客户端不会发送模型请求。每次对话从独立的 prompt() 开始，避免把用户输入放进共享配置。 */
    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }
}
