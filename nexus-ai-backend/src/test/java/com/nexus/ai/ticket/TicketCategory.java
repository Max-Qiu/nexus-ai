package com.nexus.ai.ticket;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 模型只能选择一个主要诉求，分类结果不代表已授权执行操作。
 */
@Getter
@RequiredArgsConstructor
public enum TicketCategory {
    CANCEL_ORDER(1, "取消订单", "撤销订单或要求停止发货。"), REFUND(2, "退款", "仅退款或咨询退款进度。"), RETURN_GOODS(3, "退货",
            "退回实物，同时要求退款也归入此类。"), EXCHANGE_GOODS(4, "换货",
                    "更换商品、颜色或规格。"), LOGISTICS(5, "物流查询", "查询发货、运输、配送或签收状态。"), OTHER(99, "其他", "其他诉求或信息不足。");

    /**
     * 用于持久化和接口传输的稳定编码，与枚举声明顺序无关。
     */
    private final Integer code;

    /**
     * 展示给用户的中文分类名称。
     */
    private final String name;

    /**
     * 帮助模型区分相近诉求的分类规则。
     */
    private final String description;

    /**
     * 使用英文枚举名作为模型输出值，与 JSON Schema 保持一致。
     */
    public static String promptRules() {
        return Arrays.stream(values())
                .map(category -> "%s（%s）：%s".formatted(category.name(), category.getName(), category.getDescription()))
                .collect(Collectors.joining("\n"));
    }
}
