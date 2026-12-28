package com.nexus.ai;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 只连接本机随机端口，使用虚构凭据，不加载本地密钥。 */
class DayTwoTimeoutTest {

    @Test
    void requestTimeout() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // 让服务接收请求后保持等待，直到测试结束时关闭连接。
        server.createContext("/chat/completions", exchange -> exchange.getRequestBody().readAllBytes());
        server.start();
        URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThatThrownBy(() -> DayTwoHttp.send(client, uri, "dummy", "{}", Duration.ofMillis(500)))
                    .isInstanceOf(IOException.class).hasMessageContaining("模型请求超时")
                    .hasCauseInstanceOf(HttpTimeoutException.class);
        } finally {
            server.stop(0);
        }
    }
}
