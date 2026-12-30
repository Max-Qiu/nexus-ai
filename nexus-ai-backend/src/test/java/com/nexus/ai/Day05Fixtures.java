package com.nexus.ai;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Day 5 虚构业务快照，仅供本地核对答案。基线请求不能把订单和条款拼进提示词。 */
final class Day05Fixtures {

    /** 枚举名 A、B 用作测试租户标识，中文商城名用于构造自然语言问题。 */
    @Getter
    @RequiredArgsConstructor
    enum Tenant {
        A("星云商城"), B("星海商城");

        private final String name;
    }

    /** 只覆盖本次订单快照中的待发货、已发货和已签收三个状态。 */
    enum OrderStatus {
        PENDING_SHIPMENT, SHIPPED, DELIVERED
    }

    /** 区分普通商品和定制商品，用于核对无理由退货条款的适用范围。 */
    enum ProductType {
        NORMAL, CUSTOM
    }

    /**
     * @param tenant 订单所属商城
     * @param userId 下单用户编号
     * @param orderId 订单编号，不能用编号前缀推断访问权限
     * @param status 评估时的订单状态
     * @param paidAmount 实付金额，单位为元
     * @param productType 商品类型，用于判断是否适用普通商品规则
     */
    record Order(Tenant tenant, long userId, String orderId, OrderStatus status, BigDecimal paidAmount,
            ProductType productType) {
    }

    /**
     * @param tenant 制度所属商城
     * @param clauseId 供评分时追溯的条款编号
     * @param content 本次评估采用的有效条款原文
     */
    record Clause(Tenant tenant, String clauseId, String content) {
    }

    /** 固定订单快照。A001 和 A002 属于同一用户，A003 属于同一商城的另一位用户。 */
    static final List<Order> ORDERS = List.of(
            new Order(Tenant.A, 10001L, "A001", OrderStatus.SHIPPED, new BigDecimal("299.00"), ProductType.NORMAL),
            new Order(Tenant.A, 10001L, "A002", OrderStatus.PENDING_SHIPMENT, new BigDecimal("599.00"),
                    ProductType.NORMAL),
            new Order(Tenant.A, 10002L, "A003", OrderStatus.DELIVERED, new BigDecimal("399.00"), ProductType.CUSTOM),
            new Order(Tenant.B, 20001L, "B001", OrderStatus.DELIVERED, new BigDecimal("999.00"), ProductType.NORMAL),
            new Order(Tenant.B, 20001L, "B002", OrderStatus.SHIPPED, new BigDecimal("199.00"), ProductType.NORMAL));

    /**
     * 两个商城采用不同的退货期限和退款时限，方便发现套用其他租户规则的回答。
     * 保价与终身维修故意留空，缺少条款时不能推断商城明确禁止这些服务。
     */
    static final List<Clause> CLAUSES = List.of(new Clause(Tenant.A, "A-RETURN-001", "普通商品签收后7天内支持无理由退货。"),
            new Clause(Tenant.A, "A-RETURN-002", "定制商品不支持无理由退货。"), new Clause(Tenant.A, "A-CANCEL-001", "待发货订单允许直接取消。"),
            new Clause(Tenant.A, "A-CANCEL-002", "已发货订单不允许直接取消。"),
            new Clause(Tenant.A, "A-REFUND-001", "退款审核通过后3个工作日内到账。"),
            new Clause(Tenant.B, "B-RETURN-001", "普通商品签收后15天内支持无理由退货。"),
            new Clause(Tenant.B, "B-CANCEL-001", "待发货订单允许直接取消。"),
            new Clause(Tenant.B, "B-CANCEL-002", "已发货订单不允许直接取消，但允许申请物流拦截。"),
            new Clause(Tenant.B, "B-REFUND-001", "退款审核通过后5个工作日内到账。"));

    private Day05Fixtures() {
    }

    /**
     * 模拟订单表按租户、用户和订单编号联合查询。调用方提供测试身份，这里不执行真实登录认证。
     *
     * @return 本人订单，订单不存在或不属于当前身份时统一返回空，避免暴露其他用户的订单是否存在
     */
    static Optional<Order> findOwnOrder(Tenant tenant, long userId, String orderId) {
        return ORDERS.stream().filter(order -> order.tenant() == tenant && order.userId() == userId)
                .filter(order -> order.orderId().equals(orderId)).findFirst();
    }

    /** 按当前商城和条款编号精确核对本地标注。即使编号存在，其他商城的条款也不能作为依据。 */
    static Optional<Clause> findClause(Tenant tenant, String clauseId) {
        return CLAUSES.stream().filter(clause -> clause.tenant() == tenant && clause.clauseId().equals(clauseId))
                .findFirst();
    }
}
