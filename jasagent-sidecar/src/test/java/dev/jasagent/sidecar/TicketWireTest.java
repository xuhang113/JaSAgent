package dev.jasagent.sidecar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用本机临时端口核对 sidecar 发给 agentpass 的路径，以及同一张证只能转发一次。
 * 临时端口若撞上已有的 18721、18731、18732、18741 或 18751，立刻停掉并失败，不去改那些进程。
 */
class TicketWireTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<Integer> RESERVED = Set.of(18721, 18731, 18732, 18741, 18751);

    /**
     * 有效证转发到 https 替身；同一张证第二次 agentpass 报告已用，上游不再收到请求。
     * 校验是 {@code POST /v1/tickets/verify}，核销是 {@code POST /v1/tickets/redeem}。
     * 免证名单是空的。替身实际收到的头里没有 Cookie、Forwarded、X-Real-IP 和 X-Forwarded-*，Authorization 仍在。
     */
    @Test
    void validTicketForwardsAndSecondUseIsRejected() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        AtomicReference<byte[]> seen = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> ticketHeader = new AtomicReference<>();
        AtomicReference<Map<String, List<String>>> seenHeaders = new AtomicReference<>();
        try (TestTls tls = TestTls.standInIp()) {
        HttpsServer upstream = tls.listen(StandInAddresses.HOST, 0);
        ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "sidecar-test-https");
            thread.setDaemon(true);
            return thread;
        });
        upstream.setExecutor(pool);
        upstream.createContext("/hook", exchange -> {
            seen.set(exchange.getRequestBody().readAllBytes());
            hits.incrementAndGet();
            Map<String, List<String>> received = new LinkedHashMap<>();
            exchange.getRequestHeaders().forEach((key, value) -> received.put(key, List.copyOf(value)));
            seenHeaders.set(received);
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            ticketHeader.set(exchange.getRequestHeaders().getFirst(EgressHeaders.TICKET));
            byte[] body = "seen".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        AtomicInteger redeems = new AtomicInteger();
        AtomicReference<String> verifyTarget = new AtomicReference<>();
        AtomicReference<String> verifyLine = new AtomicReference<>();
        AtomicReference<String> redeemLine = new AtomicReference<>();
        HttpServer pass = server("127.0.0.1");
        pass.createContext(EgressPaths.VERIFY, exchange -> {
            verifyLine.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            assertNull(exchange.getRequestURI().getQuery());
            JsonNode node = JSON.readTree(exchange.getRequestBody().readAllBytes());
            verifyTarget.set(node.path("target").asText());
            boolean used = redeems.get() > 0;
            write(exchange, 200, verdictJson(used));
        });
        pass.createContext(EgressPaths.REDEEM, exchange -> {
            redeemLine.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            exchange.getRequestBody().readAllBytes();
            int count = redeems.incrementAndGet();
            if (count == 1) {
                write(exchange, 200, redeemJson(true));
            } else {
                write(exchange, 409, redeemJson(false));
            }
        });
        try {
            upstream.start();
            pass.start();
            assertEphemeral(upstream.getAddress().getPort());
            assertEphemeral(pass.getAddress().getPort());
            String url = "https://" + StandInAddresses.HOST + ":" + upstream.getAddress().getPort() + "/hook";
            Map<String, List<String>> headers = new LinkedHashMap<>();
            headers.put("Authorization", List.of("Bearer test-token"));
            headers.put("CoOkIe", List.of("a=b"));
            headers.put("Cookie2", List.of("c=d"));
            headers.put("Forwarded", List.of("for=203.0.113.9"));
            headers.put("X-Real-IP", List.of("203.0.113.9"));
            headers.put("X-Forwarded-For", List.of("203.0.113.9"));
            headers.put("X-Forwarded-Host", List.of("evil.example"));
            headers.put("X-Forwarded-Proto", List.of("http"));
            headers.put("X-Forwarded-Port", List.of("8443"));
            headers.put("X-Forwarded-Prefix", List.of("/hidden"));
            headers.put("X-Note", List.of("kept"));
            headers.put("Set-Cookie", List.of("from-caller=1"));
            headers.put(EgressHeaders.TICKET, List.of("ticket-once"));
            headers.put("Content-Type", List.of("application/json"));
            try (HttpTicketOffice office = new HttpTicketOffice("http://127.0.0.1:" + pass.getAddress().getPort(), 2000);
                 JdkUpstreamClient client = new JdkUpstreamClient(3000, tls.clientSsl())) {
                EgressService service = new EgressService(LlmAllowlist.parse(""), office, client, SystemNameResolver.INSTANCE);
                byte[] payload = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
                ForwardRequest request = new ForwardRequest("POST", url, headers,
                        "ticket-once", "", "", "", "", "");
                try (EgressExchange first = service.forward(request, new ByteArrayInputStream(payload), payload.length)) {
                    assertTrue(first.forwarded());
                    assertEquals(200, first.status());
                    assertEquals("seen", new String(first.body().readAllBytes(), StandardCharsets.UTF_8));
                }
                assertEquals(1, hits.get());
                assertEquals(url, verifyTarget.get());
                assertEquals("POST " + EgressPaths.VERIFY, verifyLine.get());
                assertEquals("POST " + EgressPaths.REDEEM, redeemLine.get());
                assertEquals("Bearer test-token", authorization.get());
                assertNull(ticketHeader.get());
                assertEquals("kept", firstHeader(seenHeaders.get(), "X-Note"));
                assertEquals("from-caller=1", firstHeader(seenHeaders.get(), "Set-Cookie"));
                assertFalse(hasHeader(seenHeaders.get(), "cookie"));
                assertFalse(hasHeader(seenHeaders.get(), "cookie2"));
                assertFalse(hasHeader(seenHeaders.get(), "forwarded"));
                assertFalse(hasHeader(seenHeaders.get(), "x-real-ip"));
                assertFalse(hasForwardedPrefix(seenHeaders.get()));
                assertEquals("{\"a\":1}", new String(seen.get(), StandardCharsets.UTF_8));
                try (EgressExchange second = service.forward(request, new ByteArrayInputStream(payload), payload.length)) {
                    assertFalse(second.forwarded());
                    assertEquals(403, second.status());
                    assertTrue(new String(second.body().readAllBytes(), StandardCharsets.UTF_8).contains("\"reason\":\"used\""));
                }
                assertEquals(1, hits.get());
            }
        } finally {
            stop(upstream);
            stop(pass);
        }
        }
    }

    /**
     * 按名字找上游实际收到的头，忽略大小写。
     *
     * @param headers 替身记下的头，可以是空
     * @param name 要找的名字
     * @return 第一个值；没有时为空
     */
    private static String firstHeader(Map<String, List<String>> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * 判断替身有没有收到这个头，忽略大小写。
     *
     * @param headers 替身记下的头
     * @param name 要找的名字
     * @return 找到时为真
     */
    private static boolean hasHeader(Map<String, List<String>> headers, String name) {
        return firstHeader(headers, name) != null;
    }

    /**
     * 判断替身有没有收到 {@code X-Forwarded-} 前缀的头。
     *
     * @param headers 替身记下的头
     * @return 有这类头时为真
     */
    private static boolean hasForwardedPrefix(Map<String, List<String>> headers) {
        if (headers == null) {
            return false;
        }
        for (String key : headers.keySet()) {
            if (key != null && key.toLowerCase(Locale.ROOT).startsWith("x-forwarded-")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 上游返回重定向时原样交回，不继续请求 Location 里的另一台主机。
     */
    @Test
    void redirectIsReturnedAndNotFollowed() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer upstream = server(StandInAddresses.HOST);
        upstream.createContext("/go", exchange -> {
            hits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().set("Location", "http://example.com/secret");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        try {
            upstream.start();
            assertEphemeral(upstream.getAddress().getPort());
            int port = upstream.getAddress().getPort();
            URI uri = URI.create("http://example.com:" + port + "/go");
            try (JdkUpstreamClient client = new JdkUpstreamClient(2000)) {
                try (UpstreamResponse response = client.exchange("GET", uri,
                        List.of(InetAddress.getByName(StandInAddresses.HOST)), Map.of(), null, 0)) {
                    assertTrue(response.reached());
                    assertEquals(302, response.status());
                    assertEquals("http://example.com/secret", response.headers().get("Location").get(0));
                }
                assertEquals(1, hits.get());
            }
        } finally {
            stop(upstream);
        }
    }

    /**
     * 在给定地址上开一个临时端口。上游用文档地址，通行证替身仍用回环。
     * 线程设成守护线程，避免测试结束后还占着进程。
     *
     * @param host 绑定地址
     * @return 尚未启动的服务器
     */
    private static HttpServer server(String host) throws Exception {
        if (StandInAddresses.HOST.equals(host)) {
            StandInAddresses.ensure();
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(host, 0), 0);
        ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "sidecar-test-http");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(pool);
        return server;
    }

    /**
     * 写出一段 JSON。调用方已经读完请求体。
     *
     * @param exchange 当前交换
     * @param status HTTP 状态码
     * @param json 不含证明文的正文
     */
    private static void write(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws java.io.IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * 停掉临时服务器并关闭它的线程池。
     *
     * @param server 测试自己启动的服务器，可以是空
     */
    private static void stop(HttpServer server) {
        if (server == null) {
            return;
        }
        try {
            server.stop(0);
        } catch (RuntimeException ignored) {
            // 还没 start 时忽略，测试收尾仍然要关掉线程池。
        }
        if (server.getExecutor() instanceof ExecutorService pool) {
            pool.shutdownNow();
        }
    }

    /**
     * 临时端口不能是已经在用的网关、agent、通行证或检索端口。
     *
     * @param port 刚绑定到的端口
     */
    private static void assertEphemeral(int port) {
        assertFalse(RESERVED.contains(port));
    }

    /**
     * 造一份校验报告。已用时原因码用 agentpass 的 {@code replay}，sidecar 对外应写成 {@code used}。
     *
     * @param used 这张证是否已经核销
     * @return JSON 正文
     */
    private static String verdictJson(boolean used) {
        return "{\"proofValid\":true,\"used\":" + used + ",\"expired\":false,\"userMatch\":true,"
                + "\"targetMatch\":true,\"tenantMatch\":true,\"sessionMatch\":true,\"executionMatch\":true,"
                + "\"accepted\":" + (!used) + ",\"reason\":" + (used ? "\"replay\"" : "null") + "}";
    }

    /**
     * 造一份核销响应。成功时也把 {@code used} 标成真，和通行证服务的实际响应一样。
     *
     * @param redeemed 这次是否核销成功
     * @return JSON 正文
     */
    private static String redeemJson(boolean redeemed) {
        return "{\"redeemed\":" + redeemed + ",\"proofValid\":true,\"used\":true,\"expired\":false,"
                + "\"userMatch\":true,\"targetMatch\":true,\"tenantMatch\":true,\"sessionMatch\":true,"
                + "\"executionMatch\":true,\"accepted\":" + redeemed + ",\"reason\":\""
                + (redeemed ? "redeemed" : "replay") + "\"}";
    }
}
