package com.nexus.ai;

import java.util.List;

import com.nexus.ai.ticket.TicketCategory;
import com.nexus.ai.ticket.TicketClassification;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.converter.BeanOutputConverter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 直接使用虚构的模型回答，整个类无需启动 Spring 或访问 DeepSeek。 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day03ValidationTest {

    private final BeanOutputConverter<TicketClassification> converter = new BeanOutputConverter<>(
            TicketClassification.class);

    @Order(1)
    @Test
    void inspectSchema() {
        String rules = TicketCategory.promptRules();
        System.out.println("分类规则：\n" + rules);
        String schema = converter.getJsonSchema();
        System.out.println("数据结构：" + schema);
        System.out.println("模型格式指令：" + converter.getFormat());
        assertThat(schema).contains("category", "confidence", "reason");
        assertThat(TicketCategory.values()).extracting(TicketCategory::getCode).doesNotHaveDuplicates();
        for (TicketCategory category : TicketCategory.values()) {
            assertThat(rules).contains(category.name(), category.getName(), category.getDescription());
            assertThat(schema).contains("\"" + category.name() + "\"");
        }
    }

    @Order(2)
    @Test
    void convertAndValidate() {
        String json = """
                {"category":"LOGISTICS","confidence":0.96,"reason":"用户询问物流进度"}
                """;
        TicketClassification result = converter.convert(json);
        assertThat(result.category()).isEqualTo(TicketCategory.LOGISTICS);
        assertThat(result.confidence()).isEqualByComparingTo("0.96");
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(result)).isEmpty();
        }
        System.out.println("转换后的对象：" + result);
    }

    @Order(3)
    @Test
    void entityWithLocalModel() {
        // 用固定回答替代远程推理，真实运行 ChatClient 的格式指令构建与反序列化。
        ChatModel model = prompt -> {
            String json = """
                    {"category":"CANCEL_ORDER","confidence":0.97,"reason":"用户要求撤单"}
                    """;
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
        };
        TicketClassification result = ChatClient.create(model).prompt().user("帮我撤单。").call()
                .entity(TicketClassification.class);
        assertThat(result.category()).isEqualTo(TicketCategory.CANCEL_ORDER);
        System.out.println("自动转换结果：" + result);
    }

    @Order(4)
    @ParameterizedTest
    @ValueSource(strings = {"非法 JSON", """
            {"category":"MONEY_BACK","confidence":0.9,"reason":"申请退款"}
            """})
    void rejectInvalidJsonOrEnum(String json) {
        assertThatThrownBy(() -> converter.convert(json)).isInstanceOf(RuntimeException.class);
    }

    @Order(5)
    @Test
    void rejectInvalidFields() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            TicketClassification missing = converter.convert("{}");
            assertThat(validator.validate(missing)).extracting(error -> error.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("category", "confidence", "reason");

            TicketClassification invalid = converter.convert("""
                    {"category":"REFUND","confidence":1.5,"reason":"   "}
                    """);
            assertThat(validator.validate(invalid)).extracting(error -> error.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("confidence", "reason");
        }
    }

    @Order(6)
    @Test
    void validFormatCanStillBeWrong() {
        // 工单为“我不是要退款，只想查物流”。三个字段都合法，但分类与人工标注不同。
        TicketClassification result = converter.convert("""
                {"category":"REFUND","confidence":0.99,"reason":"用户提到了退款"}
                """);
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(result)).isEmpty();
        }
        assertThat(result.category()).isNotEqualTo(TicketCategory.LOGISTICS);
    }
}
