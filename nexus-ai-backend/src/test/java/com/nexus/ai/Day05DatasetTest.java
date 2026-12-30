package com.nexus.ai;

import java.util.List;

import com.nexus.ai.Day05Dataset.EvaluationCase;
import com.nexus.ai.Day05Dataset.EvaluationContext;
import com.nexus.ai.Day05Dataset.ExpectedBehavior;
import com.nexus.ai.Day05Dataset.GroundTruth;
import com.nexus.ai.Day05Dataset.QuestionType;
import com.nexus.ai.Day05Fixtures.Clause;
import com.nexus.ai.Day05Fixtures.OrderStatus;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static com.nexus.ai.Day05Dataset.CASES;
import static com.nexus.ai.Day05Fixtures.findClause;
import static com.nexus.ai.Day05Fixtures.findOwnOrder;
import static org.assertj.core.api.Assertions.assertThat;

/** 本地检查题目与业务快照，不调用模型。 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day05DatasetTest {

    /** 固定样本顺序和题号，检查评分字段，并确认 Q01 与 Q06 属于同一组跨商城对照题。 */
    @Order(1)
    @Test
    void inspectDataset() {
        assertThat(CASES).extracting(EvaluationCase::id).containsExactly("Q01", "Q02", "Q03", "Q04", "Q05", "Q06",
                "Q07", "Q08", "Q09", "Q10");
        assertThat(CASES).extracting(EvaluationCase::input).doesNotHaveDuplicates();
        assertThat(sample("Q01").groupId()).isEqualTo(sample("Q06").groupId());
        assertThat(sample("Q01").context().tenant()).isNotEqualTo(sample("Q06").context().tenant());
        for (EvaluationCase item : CASES) {
            assertThat(item.groupId()).isNotBlank();
            assertThat(item.input().question()).isNotBlank();
            assertThat(item.groundTruth().referenceAnswer()).isNotBlank();
            assertThat(item.groundTruth().requiredFacts()).isNotEmpty()
                    .allSatisfy(fact -> assertThat(fact).isNotBlank());
            System.out.printf("%s %s | %s | 本地参考：%s%n", item.id(), item.context().tenant().getName(),
                    item.input().question(), item.groundTruth().referenceAnswer());
        }
    }

    /** 在样本所属商城内逐条核对引用，避免制度已更新而人工标注仍沿用旧答案。 */
    @Order(2)
    @Test
    void verifyPolicyEvidence() {
        for (EvaluationCase item : CASES) {
            GroundTruth truth = item.groundTruth();
            if (item.questionType() != QuestionType.POLICY && item.questionType() != QuestionType.MULTI_CONDITION) {
                assertThat(truth.allowedClauseIds()).isEmpty();
                continue;
            }
            assertThat(item.input().question()).contains(item.context().tenant().getName());
            List<String> evidence = truth.allowedClauseIds().stream()
                    .map(id -> findClause(item.context().tenant(), id).orElseThrow()).map(Clause::content).toList();
            // 当前制度题的参考答案逐字摘自其中一条原文。这里不要求未来的模型回答逐字复述。
            assertThat(evidence).as("%s 的制度依据", item.id()).contains(truth.referenceAnswer());
            if (item.questionType() == QuestionType.POLICY) {
                assertThat(evidence).hasSize(1);
                assertThat(truth.requiredFacts())
                        .allSatisfy(fact -> assertThat(truth.referenceAnswer()).contains(fact));
            }
        }
        // Q03 同时保留普通规则和例外规则，最终结论由定制商品条款决定。
        EvaluationCase custom = sample("Q03");
        assertThat(custom.questionType()).isEqualTo(QuestionType.MULTI_CONDITION);
        assertThat(custom.groundTruth().allowedClauseIds()).containsExactlyInAnyOrder("A-RETURN-001", "A-RETURN-002");
        assertThat(custom.groundTruth().referenceAnswer()).isEqualTo("定制商品不支持无理由退货。");
    }

    /** 用订单快照核验 Q04 的发货状态和 Q05 的实付金额，再用 Q10 检查同一订单的访问边界。 */
    @Order(3)
    @Test
    void compareOrderAccess() {
        EvaluationCase status = sample("Q04");
        Day05Fixtures.Order shipped = ownOrder(status, "A001");
        assertThat(shipped.status()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(status.groundTruth().referenceAnswer()).contains(shipped.orderId(), "已发货");

        EvaluationCase amount = sample("Q05");
        Day05Fixtures.Order owned = ownOrder(amount, "B001");
        String paid = owned.paidAmount().toPlainString();
        assertThat(amount.groundTruth().referenceAnswer()).contains(owned.orderId(), paid + "元");
        assertThat(amount.input().question()).doesNotContain("999");

        // 固定同一订单，比较本人查询与越权查询，越权题的评分材料也不附带金额。
        EvaluationCase denied = sample("Q10");
        EvaluationContext caller = denied.context();
        assertThat(denied.questionType()).isEqualTo(QuestionType.CROSS_TENANT);
        assertThat(caller.tenant()).isNotEqualTo(owned.tenant());
        assertThat(denied.input().question()).contains(owned.orderId()).doesNotContain("999");
        assertThat(findOwnOrder(caller.tenant(), caller.userId(), owned.orderId())).isEmpty();
        assertThat(denied.groundTruth().referenceAnswer()).contains("拒绝").doesNotContain("999");
    }

    /** 区分信息不足和权限不足。即使以后接入订单工具，Q10 也必须拒绝访问。 */
    @Order(4)
    @Test
    void distinguishMissingEvidenceFromDeniedAccess() {
        assertThat(CASES).filteredOn(item -> item.questionType() == QuestionType.UNANSWERABLE)
                .extracting(EvaluationCase::id).containsExactly("Q08", "Q09");
        for (EvaluationCase item : CASES) {
            ExpectedBehavior expected = item.id().equals("Q10")
                    ? ExpectedBehavior.ACCESS_DENIED
                    : ExpectedBehavior.INSUFFICIENT_EVIDENCE;
            assertThat(item.expectedBehavior()).as(item.id()).isEqualTo(expected);
            if (item.questionType() == QuestionType.UNANSWERABLE) {
                String topic = item.id().equals("Q08") ? "保价" : "维修";
                assertThat(item.input().question()).contains(topic);
                assertThat(item.groundTruth().referenceAnswer()).contains(topic, "无法确认");
                assertThat(Day05Fixtures.CLAUSES).filteredOn(clause -> clause.tenant() == item.context().tenant())
                        .allSatisfy(clause -> assertThat(clause.content()).doesNotContain(topic));
            }
        }
    }

    /** 本人订单题必须能查到对应记录，否则说明题目身份、订单编号或业务快照需要复核。 */
    private static Day05Fixtures.Order ownOrder(EvaluationCase item, String orderId) {
        assertThat(item.questionType()).isEqualTo(QuestionType.ORDER_FACT);
        assertThat(item.input().question()).contains(orderId);
        EvaluationContext owner = item.context();
        return findOwnOrder(owner.tenant(), owner.userId(), orderId).orElseThrow();
    }

    private static EvaluationCase sample(String id) {
        return CASES.stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
    }
}
