package com.nexus.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/** 真实调用和本地超时实验共用同一段发送逻辑。 */
final class DayTwoHttp {

    private DayTwoHttp() {
    }

    static String send(HttpClient client, URI endpoint, String apiKey, String body, Duration timeout)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(endpoint).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey).timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();

        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpConnectTimeoutException e) {
            // 连接超时是请求超时的子类，必须先捕获。
            throw new IOException("连接模型服务超时，请检查网络连接", e);
        } catch (HttpTimeoutException e) {
            throw new IOException("模型请求超时，等待上限为 " + timeout.toMillis() + " ms", e);
        }

        // HTTP 401 等错误也会正常返回 HttpResponse，不能直接当作模型回答解析。
        int status = response.statusCode();
        if (status != 200) {
            String hint = switch (status) {
                case 401 -> "请检查 API Key";
                case 402 -> "请检查账户余额";
                case 429 -> "请求过于频繁，请稍后重试";
                default -> "请检查请求参数或服务状态";
            };
            throw new IOException("模型服务返回 HTTP " + status + "，" + hint);
        }
        return response.body();
    }
}
