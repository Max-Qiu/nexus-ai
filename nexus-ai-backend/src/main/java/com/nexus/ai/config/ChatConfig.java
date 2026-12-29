package com.nexus.ai.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.observation.ChatModelObservationConvention;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.model.deepseek.autoconfigure.DeepSeekChatProperties;
import org.springframework.ai.model.deepseek.autoconfigure.DeepSeekConnectionProperties;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/** 复用 Spring AI 的连接和模型配置，仅定制 DeepSeek 流式请求。 */
@Configuration(proxyBeanMethods = false)
class ChatConfig {

    @Bean
    DeepSeekChatModel deepSeekChatModel(DeepSeekConnectionProperties common, DeepSeekChatProperties chat,
            WebClient.Builder webClient, ObjectProvider<RestClient.Builder> restClient, ToolCallingManager tools,
            ObjectProvider<RetryTemplate> retries, ObjectProvider<ObservationRegistry> observations,
            ObjectProvider<ChatModelObservationConvention> convention) {
        // Spring AI 收到 [DONE] 后会取消上游，此时 gzip 尾部可能尚未到达。非流式调用使用独立的 RestClient。
        WebClient.Builder streaming = webClient.clone().defaultHeader(HttpHeaders.ACCEPT_ENCODING, "identity");
        DeepSeekApi.Builder api = DeepSeekApi.builder()
                .baseUrl(StringUtils.hasText(chat.getBaseUrl()) ? chat.getBaseUrl() : common.getBaseUrl())
                .apiKey(StringUtils.hasText(chat.getApiKey()) ? chat.getApiKey() : common.getApiKey())
                .completionsPath(chat.getCompletionsPath()).betaPrefixPath(chat.getBetaPrefixPath())
                .restClientBuilder(restClient.getIfAvailable(RestClient::builder)).webClientBuilder(streaming);

        DeepSeekChatModel.Builder model = DeepSeekChatModel.builder().deepSeekApi(api.build()).options(chat.toOptions())
                .toolCallingManager(tools);
        retries.ifUnique(model::retryTemplate);
        observations.ifUnique(model::observationRegistry);
        DeepSeekChatModel result = model.build();
        convention.ifAvailable(result::setObservationConvention);
        return result;
    }

    /** 构建客户端不会发送模型请求。每次对话从独立的 prompt() 开始，避免把用户输入放进共享配置。 */
    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }
}
