package com.nexus.ai;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;

import com.nexus.ai.Day05Baseline.ModelCallResult;
import com.nexus.ai.Day05Baseline.RequestStatus;
import com.nexus.ai.Day05Dataset.EvaluationCase;
import tools.jackson.databind.json.JsonMapper;

/** 逐题保存基线结果，后续人工评分直接读文件，无需重放付费请求。 */
final class Day05RunLog {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss")
            .withZone(ZoneOffset.UTC);
    private static final Pattern SECRET = Pattern.compile("(?i)(?<![a-z0-9])(?:sk-|bearer\\s+)[a-z0-9._~+/=-]+");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}");

    /**
     * 只保存评分需要的字段，不序列化完整用例、HTTP 请求头或异常消息。
     *
     * @param requestedAt 本题发起时间，采用 UTC
     * @param system 固定的基线系统指令，方便复核实验条件
     * @param question 用户原始问题，隐藏常见敏感信息
     * @param result 对应题号、脱敏正文、耗时、用量及请求状态
     */
    record Entry(String requestedAt, String system, String question, ModelCallResult result) {
    }

    private Day05RunLog() {
    }

    /** 先创建唯一文件再调用模型，目录不可写时直接失败。每次刷新后才继续下一题。 */
    static Path collect(Day05Baseline baseline, List<EvaluationCase> cases, Path directory) throws IOException {
        Files.createDirectories(directory);
        Path file = Files.createTempFile(directory, "baseline-v1-" + UTC.format(Instant.now()) + "Z-", ".jsonl");
        System.out.println("本次基线记录：" + file.toAbsolutePath());
        try (BufferedWriter writer = Files.newBufferedWriter(file)) {
            for (EvaluationCase item : cases) {
                String requestedAt = Instant.now().toString();
                ModelCallResult result = redact(baseline.call(item.id(), item.input()));
                Entry entry = new Entry(requestedAt, Day05Baseline.SYSTEM, mask(item.input().question()), result);
                // Jackson 将正文中的换行编码为转义字符，保证每一行都能独立解析。
                writer.write(JSON.writeValueAsString(entry));
                writer.newLine();
                writer.flush();
                System.out.printf("%s %s，模型 %s，耗时 %d ms，Token 输入 %s，输出 %s，总计 %s，结束原因 %s%n", result.caseId(),
                        result.status(), result.model(), result.durationMs(), result.inputTokens(),
                        result.outputTokens(), result.totalTokens(), result.finishReason());
                if (result.status() != RequestStatus.SUCCESS && result.errorType() != null) {
                    System.out.println("调用异常类型：" + result.errorType());
                }
            }
        }
        return file;
    }

    /** 从磁盘回读原始批次，验证落盘内容并供后续评分使用。 */
    static List<Entry> read(Path file) throws IOException {
        return Files.readAllLines(file).stream().map(line -> JSON.readValue(line, Entry.class)).toList();
    }

    /** 保留虚构订单编号、价格和条款，避免改变后续事实核验所需的信息。 */
    private static ModelCallResult redact(ModelCallResult result) {
        return new ModelCallResult(result.caseId(), result.status(), mask(result.content()), mask(result.model()),
                mask(result.finishReason()), result.inputTokens(), result.outputTokens(), result.totalTokens(),
                result.durationMs(), result.errorType());
    }

    /** 适用于本实验的虚构数据，不能替代真实客户数据的隐私审查。 */
    private static String mask(String text) {
        if (text == null) {
            return null;
        }
        String masked = SECRET.matcher(text).replaceAll("[密钥]");
        masked = EMAIL.matcher(masked).replaceAll("[邮箱]");
        return PHONE.matcher(masked).replaceAll("[手机号]");
    }
}
