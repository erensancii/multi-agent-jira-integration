package com.agentcontrol.app;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoundedHttpTest {
    @Test
    void acceptsAnExactLimitAndRejectsAnOversizedStreamingBody() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write(new byte[8]);
            }
        });
        server.start();
        try (var client = HttpClient.newHttpClient()) {
            var request = request(server, Duration.ofSeconds(3));
            assertEquals(8, BoundedHttp.send(client, request, 8).body().length);
            var error = assertThrows(IOException.class, () -> BoundedHttp.send(client, request, 7));
            assertTrue(error.getMessage().contains("byte limit"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void timesOutWhenHeadersArriveButTheBodyDoesNotFinish() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var release = new CountDownLatch(1);
        var startedBody = new CountDownLatch(1);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                startedBody.countDown();
                release.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try (var client = HttpClient.newHttpClient()) {
            try {
                assertThrows(HttpTimeoutException.class, () -> BoundedHttp.send(client, request(server, Duration.ofSeconds(2)), 8));
                assertEquals(0, startedBody.getCount());
            } finally {
                release.countDown();
            }
        } finally {
            server.stop(0);
        }
    }

    private static HttpRequest request(HttpServer server, Duration timeout) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"))
                .timeout(timeout).GET().build();
    }
}
