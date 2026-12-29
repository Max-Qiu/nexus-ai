package com.nexus.ai.vo;

/** 对话事件的三种数据结构。若客户端主动断开，连接上可能收不到任何结束事件。 */
public sealed interface ChatEvent {

    /**
     * 客户端按到达顺序追加片段，不要对片段逐个执行 trim()。
     *
     * @param text 本次新增的正文，保留原始空格和换行
     */
    record Delta(String text) implements ChatEvent {
    }

    /**
     * 上游已正常结束，客户端仍需根据结束原因判断回答是否完整。缺失的用量不能按零计费。
     *
     * @param model 响应返回的模型名称
     * @param finishReason 模型停止生成的原因，LENGTH 表示可能截断
     * @param promptTokens 输入 Token 数，未提供时为 null
     * @param completionTokens 输出 Token 数，未提供时为 null
     * @param totalTokens 总 Token 数，未提供时为 null
     * @param firstTextMs 从订阅到首段正文的耗时，单位毫秒
     * @param elapsedMs 从订阅到上游完成的耗时，单位毫秒
     */
    record Done(String model, String finishReason, Integer promptTokens, Integer completionTokens, Integer totalTokens,
            long firstTextMs, long elapsedMs) implements ChatEvent {
    }

    /**
     * HTTP 响应可能已经提交，客户端应检查此事件并保留已展示的部分回答。
     *
     * @param message 可直接展示给用户的错误提示，不包含上游响应及凭据
     */
    record Error(String message) implements ChatEvent {
    }
}
