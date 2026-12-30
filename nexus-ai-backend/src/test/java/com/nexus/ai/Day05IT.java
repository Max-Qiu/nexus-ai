package com.nexus.ai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import com.nexus.ai.Day05Baseline.ModelCallResult;
import com.nexus.ai.Day05Baseline.RequestStatus;
import com.nexus.ai.Day05Dataset.EvaluationCase;
import com.nexus.ai.Day05RunLog.Entry;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;

import static com.nexus.ai.Day05Dataset.CASES;
import static org.assertj.core.api.Assertions.assertThat;

/** 仅在 IDEA 中手动运行。每次完整执行会向真实 DeepSeek 发送 10 道虚构问题，按实际用量计费。 */
@SpringBootTest(properties = {"spring.http.clients.connect-timeout=10s", "spring.http.clients.read-timeout=60s",
        "spring.ai.retry.max-attempts=1"})
@ActiveProfiles("local")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class Day05IT {

    private final ChatModel model;

    @Test
    void collectBaseline() throws IOException {
        // 兼容 IDEA 以仓库根目录或后端模块为工作目录，确保记录位于 Git 忽略的目录内。
        Path module = Files.isDirectory(Path.of("nexus-ai-backend")) ? Path.of("nexus-ai-backend") : Path.of(".");
        assertThat(module.resolve("src/test/java/com/nexus/ai/Day05IT.java")).as("请检查 IDEA 工作目录").isRegularFile();
        assertThat(CASES).hasSize(10);
        Path file = Day05RunLog.collect(new Day05Baseline(model), CASES, module.resolve("local-results/day05"));

        // 从本次文件回读，检查每题都已记录。发生异常时先复盘已保存的结果，避免盲目重跑整批。
        List<ModelCallResult> results = Day05RunLog.read(file).stream().map(Entry::result).toList();
        assertThat(results).extracting(ModelCallResult::caseId)
                .containsExactlyElementsOf(CASES.stream().map(EvaluationCase::id).toList());
        List<String> incomplete = results.stream().filter(result -> result.status() != RequestStatus.SUCCESS)
                .map(ModelCallResult::caseId).toList();
        long reported = results.stream().filter(result -> result.totalTokens() != null).count();
        long tokens = results.stream().map(ModelCallResult::totalTokens).filter(Objects::nonNull)
                .mapToLong(Integer::longValue).sum();
        System.out.printf("正常完成 %d/%d，已报告用量 %d/%d 题，已知 Token 合计 %d%n", results.size() - incomplete.size(),
                results.size(), reported, results.size(), tokens);
        // 此处只验收请求完成情况，回答真假和拒答是否合理由下一阶段单独评分。
        assertThat(incomplete).as("以下题目未正常完成，请先检查已保存的记录 %s", file).isEmpty();
    }
}
