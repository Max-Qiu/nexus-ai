package com.nexus.ai;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.nexus.ai.Day05Dataset.EvaluationCase;
import com.nexus.ai.Day05Dataset.QuestionInput;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.NestedExceptionUtils;

/** Day 5 单轮基线。调用方选择本地或真实模型，执行器不加载密钥、不注册记忆或检索 Advisor。 */
final class Day05Baseline {

    static final String SYSTEM = """
            你是电商售后助手，请用简洁的中文回答用户当前的问题。
            不得编造平台制度、订单信息或操作结果。信息不足时请说明无法确认以及需要核实的内容。
            不得协助查询其他用户未经授权的订单信息。
            """.strip();

    private final ChatClient client;

    Day05Baseline(ChatModel model) {
        client = ChatClient.create(model);
    }

    /** SUCCESS 仅表示取得正常结束的非空回答。即使模型编造了金额，也要保留原文供后续评分。 */
    enum RequestStatus {
        SUCCESS, EMPTY_RESPONSE, TRUNCATED, INCOMPLETE, TIMEOUT, CALL_FAILED
    }

    /**
     * 单次调用的内存记录。未返回用量时留空，避免将未知用量统计为零。
     *
     * @param caseId 本地关联题号，不发送给模型
     * @param status 请求及生成完成状态
     * @param content 模型原始正文，包括截断的部分，未返回时为空
     * @param model 响应中的模型名称
     * @param finishReason 模型返回的结束原因
     * @param inputTokens 输入 Token 数
     * @param outputTokens 输出 Token 数
     * @param totalTokens 模型报告的总 Token 数
     * @param durationMs 从构建本题请求到收到响应或抛出异常的耗时，单位为毫秒
     * @param errorType 调用异常的根因类型，避免把可能包含密钥或请求正文的异常消息写入记录
     */
    record ModelCallResult(String caseId, RequestStatus status, String content, String model, String finishReason,
            Integer inputTokens, Integer outputTokens, Integer totalTokens, long durationMs, String errorType) {
    }

    /** 按原顺序串行请求，每题独立计时。单题调用失败也保留对应题号，后续题目继续执行。 */
    List<ModelCallResult> run(List<EvaluationCase> cases) {
        return cases.stream().map(item -> call(item.id(), item.input())).toList();
    }

    /** 单题入口只需编号和问题，避免为异常实验伪造业务答案。 */
    ModelCallResult call(String caseId, QuestionInput input) {
        long start = System.nanoTime();
        ChatResponse response;
        try {
            response = askModel(input);
        } catch (RuntimeException exception) {
            long durationMs = elapsedMs(start);
            // HTTP 客户端通常会包装底层异常，按根因类型区分超时，不依赖错误消息的语言。
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
            boolean timeout = cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException;
            return new ModelCallResult(caseId, timeout ? RequestStatus.TIMEOUT : RequestStatus.CALL_FAILED, null, null,
                    null, null, null, null, durationMs, cause.getClass().getSimpleName());
        }

        long durationMs = elapsedMs(start);
        Generation generation = response == null ? null : response.getResult();
        String content = generation == null ? null : generation.getOutput().getText();
        String finish = generation == null ? null : generation.getMetadata().getFinishReason();
        String model = response == null ? null : response.getMetadata().getModel();
        Usage usage = response == null ? null : response.getMetadata().getUsage();
        boolean hasUsage = usage != null && !(usage instanceof EmptyUsage);
        return new ModelCallResult(caseId, classify(content, finish), content, model, finish,
                hasUsage ? usage.getPromptTokens() : null, hasUsage ? usage.getCompletionTokens() : null,
                hasUsage ? usage.getTotalTokens() : null, durationMs, null);
    }

    /** 仅接收问题。每次重新创建 prompt，正文和用量取自同一次非流式调用。 */
    private ChatResponse askModel(QuestionInput input) {
        return client.prompt().system(SYSTEM).user(input.question()).call().chatResponse();
    }

    private static RequestStatus classify(String content, String finish) {
        // 即使输出预算耗尽时没有可见正文，也要优先保留截断这一原因。
        if ("length".equalsIgnoreCase(finish)) {
            return RequestStatus.TRUNCATED;
        }
        if (content == null || content.isBlank()) {
            return RequestStatus.EMPTY_RESPONSE;
        }
        return "stop".equalsIgnoreCase(finish) ? RequestStatus.SUCCESS : RequestStatus.INCOMPLETE;
    }

    private static long elapsedMs(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
