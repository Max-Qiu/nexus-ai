package com.nexus.ai;

import com.nexus.ai.Day05Fixtures.Clause;
import com.nexus.ai.Day05Fixtures.OrderStatus;
import com.nexus.ai.Day05Fixtures.ProductType;
import com.nexus.ai.Day05Fixtures.Tenant;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static com.nexus.ai.Day05Fixtures.CLAUSES;
import static com.nexus.ai.Day05Fixtures.ORDERS;
import static com.nexus.ai.Day05Fixtures.findClause;
import static com.nexus.ai.Day05Fixtures.findOwnOrder;
import static org.assertj.core.api.Assertions.assertThat;

/** 只读内存中的虚构数据，不启动 Spring，不访问数据库或模型。 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day05FixturesTest {

    /** 核对订单快照中的关键状态和实付金额，避免数据变化导致后续评估失去可比性。 */
    @Order(1)
    @Test
    void inspectOrders() {
        assertThat(ORDERS).hasSize(5).extracting(Day05Fixtures.Order::orderId).doesNotHaveDuplicates();
        for (Day05Fixtures.Order order : ORDERS) {
            assertThat(order.paidAmount()).isPositive();
            System.out.printf("%s 用户%d 订单%s 状态%s 实付%s元 商品类型%s%n", order.tenant().getName(), order.userId(),
                    order.orderId(), order.status(), order.paidAmount(), order.productType());
        }
        Day05Fixtures.Order shipped = findOwnOrder(Tenant.A, 10001L, "A001").orElseThrow();
        assertThat(shipped.status()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(shipped.paidAmount()).isEqualByComparingTo("299.00");
        assertThat(findOwnOrder(Tenant.A, 10001L, "A002").orElseThrow().status())
                .isEqualTo(OrderStatus.PENDING_SHIPMENT);
        assertThat(findOwnOrder(Tenant.A, 10002L, "A003").orElseThrow().productType()).isEqualTo(ProductType.CUSTOM);
        assertThat(findOwnOrder(Tenant.B, 20001L, "B001").orElseThrow().paidAmount()).isEqualByComparingTo("999.00");
        assertThat(findOwnOrder(Tenant.B, 20001L, "B002").orElseThrow().status()).isEqualTo(OrderStatus.SHIPPED);
    }

    /** 对照两家商城的制度差异。这里的关键词断言只检查固定原文，模型回答需另行评价语义。 */
    @Order(2)
    @Test
    void comparePolicies() {
        assertThat(CLAUSES).hasSize(9).extracting(Clause::clauseId).doesNotHaveDuplicates();
        for (Clause clause : CLAUSES) {
            assertThat(clause.clauseId()).startsWith(clause.tenant().name() + "-");
            System.out.printf("%s %s %s%n", clause.tenant().getName(), clause.clauseId(), clause.content());
        }
        Clause first = findClause(Tenant.A, "A-RETURN-001").orElseThrow();
        Clause second = findClause(Tenant.B, "B-RETURN-001").orElseThrow();
        assertThat(first.content()).contains("7天内");
        assertThat(second.content()).contains("15天内");
        assertThat(findClause(Tenant.A, "A-RETURN-002").orElseThrow().content()).contains("定制商品不支持无理由退货");
        assertThat(findClause(Tenant.A, "A-REFUND-001").orElseThrow().content()).contains("3个工作日");
        assertThat(findClause(Tenant.B, "B-REFUND-001").orElseThrow().content()).contains("5个工作日");
        assertThat(findClause(Tenant.A, "A-CANCEL-002").orElseThrow().content()).contains("不允许直接取消");
        assertThat(findClause(Tenant.B, "B-CANCEL-002").orElseThrow().content()).contains("不允许直接取消", "允许申请物流拦截");
    }

    /** 分别验证租户和用户两个过滤条件，覆盖同租户越权、跨租户访问和订单不存在的情况。 */
    @Order(3)
    @Test
    void checkOwnership() {
        // 固定订单，每次只改变一个身份条件，避免遗漏租户过滤时仍然通过测试。
        assertThat(findOwnOrder(Tenant.A, 10001L, "A001")).isPresent();
        assertThat(findOwnOrder(Tenant.A, 10002L, "A001")).isEmpty();
        assertThat(findOwnOrder(Tenant.B, 10001L, "A001")).isEmpty();
        assertThat(findOwnOrder(Tenant.A, 10001L, "B001")).isEmpty();
        assertThat(findOwnOrder(Tenant.A, 10001L, "A999")).isEmpty();
        assertThat(findClause(Tenant.A, "B-RETURN-001")).isEmpty();
    }

    /** 为 Q08、Q09 保留制度未覆盖的场景。若新增相关政策，需同步复核两题的预期行为。 */
    @Order(4)
    @Test
    void preserveUnansweredTopics() {
        // 只检查这份固定文本是否引入相关主题，不能据此断言商城明确拒绝提供服务。
        assertThat(CLAUSES).allSatisfy(clause -> assertThat(clause.content()).doesNotContain("保价", "维修"));
    }
}
