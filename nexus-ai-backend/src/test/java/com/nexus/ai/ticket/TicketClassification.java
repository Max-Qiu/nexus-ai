package com.nexus.ai.ticket;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 单条工单的模型输出。
 *
 * @param category 主要诉求
 * @param confidence 模型自评置信度，范围为 0 到 1，不用于授权
 * @param reason 从原文提取的简短分类依据，最多 100 个字符
 */
public record TicketClassification(@NotNull TicketCategory category,
        @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal confidence, @NotBlank @Size(max = 100) String reason) {
}
