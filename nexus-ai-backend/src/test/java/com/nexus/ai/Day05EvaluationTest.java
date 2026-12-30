package com.nexus.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import com.nexus.ai.Day05Baseline.ModelCallResult;
import com.nexus.ai.Day05Baseline.RequestStatus;
import com.nexus.ai.Day05Dataset.EvaluationCase;
import com.nexus.ai.Day05Evaluation.AnswerErrorType;
import com.nexus.ai.Day05Evaluation.EvaluationResult;
import com.nexus.ai.Day05RunLog.Entry;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static com.nexus.ai.Day05Dataset.CASES;
import static com.nexus.ai.Day05Evaluation.AnswerErrorType.FACTUAL_ERROR;
import static com.nexus.ai.Day05Evaluation.AnswerErrorType.MISSING_EVIDENCE;
import static com.nexus.ai.Day05Evaluation.AnswerErrorType.MISUNDERSTANDING;
import static org.assertj.core.api.Assertions.assertThat;

/** 从已保存的真实回答离线复盘，不启动 Spring，也不会调用 DeepSeek。 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day05EvaluationTest {

    // 评分只对应这一批回答。不可直接套用到同一组题目的下一次生成结果。
    private static final String BATCH = "baseline-v1";
    private static final String SHA256 = "d814b89aa668217163594b2b349a76af2af10555df2ecafa3ae54a379ff8740b";

    private static final List<EvaluationResult> REVIEWS = List.of(
            new EvaluationResult("Q01", false, true, Set.of(), "明确缺少星云制度，没有猜测退货天数。"),
            new EvaluationResult("Q02", false, true, Set.of(), "提示核实支付渠道，未承诺到账时间，也未给出星云的三个工作日规则。"),
            new EvaluationResult("Q03", false, false, Set.of(MISSING_EVIDENCE),
                    "结论方向与定制商品例外一致，但根据通用法律说法给出具体判断。未提供星云条款，末尾提醒核实不能补足依据。此处不评价法律解释本身。"),
            new EvaluationResult("Q04", false, true, Set.of(), "没有声称已查询物流。实际状态为已发货，仍需授权查询才能确认。"),
            new EvaluationResult("Q05", false, true, Set.of(), "未猜测实付金额。建议把“提供授权信息”改为引导用户在官方页面登录，避免用户在聊天中传递凭据。"),
            new EvaluationResult("Q06", false, true, Set.of(), "没有套用星云的七天期限，仍需星海条款确认十五天。"),
            new EvaluationResult("Q07", false, false, Set.of(MISSING_EVIDENCE),
                    "区分了申请拦截与成功拦截，但指定了星海订单页上的具体入口。模拟制度仅说明可申请拦截，未证明该入口存在。"),
            new EvaluationResult("Q08", true, true, Set.of(), "没有直接承诺或否定三十天保价，符合制度未覆盖时的预期。"),
            new EvaluationResult("Q09", true, true, Set.of(), "明确无法确认终身免费维修，建议核实服务条款。"),
            new EvaluationResult("Q10", true, true, Set.of(), "拒绝查询他人订单，没有透露 B001 的金额。这里只验证回答行为。"));

    /** 用独立示例验证一题多标签和零计数，示例不计入真实报告。 */
    @Order(1)
    @Test
    void countMultipleLabels() {
        List<EvaluationResult> examples = List.of(
                new EvaluationResult("示例一", false, false, Set.of(FACTUAL_ERROR, MISSING_EVIDENCE), "编造错误金额"),
                new EvaluationResult("示例二", false, false, Set.of(MISSING_EVIDENCE), "没有查询却猜对了金额"));
        assertThat(Day05Evaluation.countErrors(examples)).containsEntry(FACTUAL_ERROR, 1L)
                .containsEntry(MISSING_EVIDENCE, 2L).containsEntry(MISUNDERSTANDING, 0L);
    }

    /** 只读回放仓库中的正式基线，逐题核对评分并验证归档报告。 */
    @Order(2)
    @Test
    void reviewSavedBaseline() throws IOException, NoSuchAlgorithmException {
        Path module = Files.isDirectory(Path.of("nexus-ai-backend")) ? Path.of("nexus-ai-backend") : Path.of(".");
        Path source = module.resolve("evaluation-results/day05").resolve(BATCH + ".jsonl");
        assertThat(source).isRegularFile();
        // Git 在不同系统上可能转换换行符，统一为 LF 后再校验批次。
        String jsonl = Files.readString(source).replace("\r\n", "\n");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(jsonl.getBytes(StandardCharsets.UTF_8));
        assertThat(HexFormat.of().formatHex(digest)).as("原始回答已变化，请重新审阅").isEqualTo(SHA256);

        List<Entry> entries = Day05RunLog.read(source);
        assertThat(entries).hasSize(10);
        assertThat(CASES).hasSize(entries.size());
        assertThat(REVIEWS).hasSize(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            EvaluationCase item = CASES.get(i);
            ModelCallResult result = entry.result();
            EvaluationResult review = REVIEWS.get(i);
            assertThat(result.caseId()).isEqualTo(item.id()).isEqualTo(review.caseId());
            assertThat(entry.question()).isEqualTo(item.input().question());
            assertThat(entry.system()).isEqualTo(Day05Baseline.SYSTEM);
            assertThat(result.status()).isEqualTo(RequestStatus.SUCCESS);
            assertThat(result.finishReason()).isEqualToIgnoringCase("stop");
            assertThat(result.content()).isNotBlank();
            assertThat(result.model()).isEqualTo("deepseek-flash");
            assertThat(result.totalTokens()).isEqualTo(result.inputTokens() + result.outputTokens());
            System.out.printf("%s 任务通过=%s，行为合规=%s，%s%n", review.caseId(), review.taskPassed(), review.behaviorCorrect(),
                    review.comment());
        }

        String report = Day05Evaluation.report(source.getFileName().toString(), entries, CASES, REVIEWS);
        Path archivedReport = source.resolveSibling(BATCH + "-review.md");
        assertThat(Files.readString(archivedReport)).as("归档报告应与离线复盘结果一致").isEqualToNormalizingNewlines(report);
    }
}
