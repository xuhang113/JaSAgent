package dev.jasagent.sidecar;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 核对 {@code /v1/forward} 在免证拨号、校验和核销之前拒绝不受信任目的地，
 * 并且只连接已经检查过的地址。响应头按安全名单抄回。这些用例不占用约定端口。
 */
class SidecarDestinationTest {
    /**
     * 测试用的证明文。只放在请求里，不写进日志断言之外的地方。
     */
    private static final String TICKET = "ticket-sample";

    /**
     * 带点的 IPv4 映射字面量必须能解析成目的地，随后按嵌入地址拒绝，不能在解析主机时变成 {@code bad-target}。
     * 用 https，这样拒绝来自目的地检查，而不是明文 http 这一条。
     */
    @Test
    void mappedLiteralsReachTheDestinationCheck() throws Exception {
        Destination destination = Destination.parse("https://[::ffff:127.0.0.1]/");
        assertNotNull(destination);
        assertEquals("::ffff:127.0.0.1", destination.host());
        assertEquals("https://[::ffff:127.0.0.1]/", destination.canonical());
        assertEquals("::ffff:127.0.0.1", HostNames.canonical("[::ffff:127.0.0.1]"));
        try (EgressExchange exchange = forward(guarded(), "https://[::ffff:127.0.0.1]/")) {
            assertForbidden(exchange);
        }
        try (EgressExchange exchange = forward(guarded(), "https://[::ffff:10.0.0.1]/")) {
            assertForbidden(exchange);
        }
        try (EgressExchange exchange = forward(guarded(), "http://[::ffff:127.0.0.1]/")) {
            assertForbidden(exchange);
        }
    }

    /**
     * 地址不合法仍是 {@code bad-target}（400）。不受信任的目的地是另一条原因，状态是 403。
     */
    @Test
    void badTargetStaysDistinctFromForbiddenTarget() throws Exception {
        RecordingClient client = new RecordingClient();
        CountingOffice office = new CountingOffice();
        office.throwOnCall = true;
        EgressService service = new EgressService(LlmAllowlist.parse(""), office, client, TestNameResolver.defaults());
        for (String url : List.of("http://user@127.0.0.1/secret", "file:///tmp/x", "not-a-url", "ftp://example.com/")) {
            try (EgressExchange exchange = forward(service, url)) {
                assertFalse(exchange.forwarded());
                assertEquals(400, exchange.status());
                assertTrue(body(exchange).contains("\"reason\":\"bad-target\""));
            }
        }
        try (EgressExchange exchange = forward(service, "TRACE", "http://127.0.0.1/trace", TICKET)) {
            assertEquals(405, exchange.status());
            assertTrue(body(exchange).contains("\"reason\":\"method-not-allowed\""));
        }
        assertEquals(0, client.calls);
        assertEquals(0, office.verifies);
    }

    /**
     * 回环、未指定、链路本地、私网、CGNAT、ULA、组播、集群名和集群后缀都拒绝。
     * 即使免证名单里写了这些主机，并且请求带了证，也不拨号、不问 agentpass。
     */
    @Test
    void untrustedTargetsAreRejectedBeforeDialOrTicket() throws Exception {
        EgressService service = guarded();
        for (String url : forbiddenUrls()) {
            try (EgressExchange exchange = forward(service, url)) {
                assertForbidden(exchange);
            }
        }
        RecordingClient client = clientOf(service);
        CountingOffice office = officeOf(service);
        assertEquals(0, client.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
    }

    /**
     * JDK 把映射地址留在 IPv6 对象上、并且不标回环或站点本地时，仍按嵌入的 IPv4 拒绝。
     */
    @Test
    void mappedInet6ObjectsAreClassifiedAsEmbeddedIpv4() throws Exception {
        byte[] loopback = mapped(new byte[] {127, 0, 0, 1});
        byte[] rfc1918 = mapped(new byte[] {10, 0, 0, 1});
        byte[] cgnat = mapped(new byte[] {100, 64, 0, 1});
        byte[] linkLocal = mapped(new byte[] {(byte) 169, (byte) 254, (byte) 169, (byte) 254});
        for (byte[] raw : List.of(loopback, rfc1918, cgnat, linkLocal)) {
            InetAddress address = Inet6Address.getByAddress("mapped", raw, -1);
            assertTrue(address instanceof Inet6Address);
            assertFalse(address.isLoopbackAddress());
            assertFalse(address.isSiteLocalAddress());
            assertTrue(UntrustedDestinations.untrusted(address));
            CountingOffice office = new CountingOffice();
            office.throwOnCall = true;
            RecordingClient client = new RecordingClient();
            NameResolver resolver = host -> {
                if (!"mapped.example".equals(host)) {
                    throw new UnknownHostException("no address");
                }
                return List.of(address);
            };
            EgressService service = new EgressService(LlmAllowlist.parse("mapped.example"), office, client, resolver);
            try (EgressExchange exchange = forward(service, "https://mapped.example/a")) {
                assertForbidden(exchange);
            }
            assertEquals(0, client.calls);
            assertEquals(0, office.verifies);
        }
    }

    /**
     * 文档地址、映射后的公网地址，以及各网段边界外的地址在 https 上可以继续走通行证。
     * 交给客户端的每一个地址都已经通过检查。同样的主机写成明文 http 时，在拨号和核销之前拒绝。
     */
    @Test
    void publicTargetsReachTheClientWithOnlyCheckedAddresses() throws Exception {
        RecordingClient client = new RecordingClient();
        CountingOffice office = new CountingOffice();
        EgressService service = new EgressService(LlmAllowlist.parse(""), office, client, TestNameResolver.defaults());
        List<String> paths = List.of(
                "203.0.113.10/a",
                "[::ffff:203.0.113.10]/a",
                "100.128.0.1/a",
                "100.63.255.255/a",
                "172.15.255.255/a",
                "172.32.0.1/a",
                "8.8.8.8/a",
                "[2001:db8::1]/a",
                "[fb00::1]/a",
                "169.255.1.1/a",
                "223.255.255.255/a");
        for (String path : paths) {
            try (EgressExchange exchange = forward(service, "http://" + path)) {
                assertForbidden(exchange);
            }
        }
        assertEquals(0, client.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
        for (String path : paths) {
            try (EgressExchange exchange = forward(service, "https://" + path)) {
                assertTrue(exchange.forwarded(), path);
                assertEquals(200, exchange.status());
            }
        }
        assertEquals(paths.size(), client.calls);
        assertEquals(paths.size(), office.verifies);
        assertEquals(paths.size(), office.redeems);
        assertEquals(paths.size(), client.seen.size());
        for (InetAddress address : client.seen) {
            assertFalse(UntrustedDestinations.untrusted(address));
        }
        try (EgressExchange exchange = forward(new EgressService(
                LlmAllowlist.parse(""), new CountingOffice(), client, TestNameResolver.defaults()),
                "GET", "https://[::ffff:203.0.113.10]/a", "")) {
            assertFalse(exchange.forwarded());
            assertEquals(401, exchange.status());
            assertTrue(body(exchange).contains("\"reason\":\"missing-ticket\""));
        }
    }

    /**
     * 只是名字里带有集群词、但不是完整服务名或集群后缀时，不按集群拒绝。
     */
    @Test
    void similarNamesAreNotClusterNames() throws Exception {
        RecordingClient client = new RecordingClient();
        EgressService service = new EgressService(LlmAllowlist.parse(""), new CountingOffice(), client, TestNameResolver.defaults());
        for (String url : List.of(
                "https://nacos.example.com/a",
                "https://jasagent-mysql.evil.com/a",
                "https://cluster.local/a",
                "https://foo.svc.evil.com/a")) {
            try (EgressExchange exchange = forward(service, "GET", url, "")) {
                assertEquals(401, exchange.status(), url);
                assertTrue(body(exchange).contains("\"reason\":\"missing-ticket\""));
            }
        }
        assertEquals(0, client.calls);
    }

    /**
     * 解析失败或没有地址时拒绝，不拨号，也不问 agentpass。
     */
    @Test
    void resolveFailureIsForbiddenTarget() throws Exception {
        for (NameResolver resolver : List.<NameResolver>of(
                host -> {
                    throw new UnknownHostException("no address");
                },
                host -> List.of())) {
            RecordingClient client = new RecordingClient();
            CountingOffice office = new CountingOffice();
            office.throwOnCall = true;
            EgressService service = new EgressService(LlmAllowlist.parse("missing.example"), office, client, resolver);
            try (EgressExchange exchange = forward(service, "https://missing.example/a")) {
                assertForbidden(exchange);
            }
            assertEquals(0, client.calls);
            assertEquals(0, office.verifies);
        }
    }

    /**
     * 一次解析同时给出允许地址和禁止地址时，整次拒绝。两个监听都不该收到连接。
     */
    @Test
    void mixedResolutionDoesNotConnect() throws Exception {
        StandInAddresses.ensure();
        int port = ephemeralPort();
        AtomicInteger allowedHits = new AtomicInteger();
        AtomicInteger forbiddenHits = new AtomicInteger();
        HttpServer allowed = server(StandInAddresses.HOST, port, allowedHits, null);
        HttpServer forbidden = server("127.0.0.1", port, forbiddenHits, null);
        NameResolver resolver = host -> {
            if (!"pinned.example".equals(host)) {
                throw new UnknownHostException("no address");
            }
            return List.of(InetAddress.getByName(StandInAddresses.HOST), InetAddress.getByName("127.0.0.1"));
        };
        try {
            allowed.start();
            forbidden.start();
            CountingOffice allowlisted = new CountingOffice();
            allowlisted.throwOnCall = true;
            try (JdkUpstreamClient client = new JdkUpstreamClient(1000)) {
                EgressService service = new EgressService(LlmAllowlist.parse("pinned.example"), allowlisted, client, resolver);
                try (EgressExchange exchange = forward(service, "https://pinned.example:" + port + "/mix")) {
                    assertForbidden(exchange);
                }
                assertEquals(0, allowlisted.verifies);
            }
            CountingOffice ticketed = new CountingOffice();
            ticketed.throwOnCall = true;
            try (JdkUpstreamClient client = new JdkUpstreamClient(1000)) {
                EgressService service = new EgressService(LlmAllowlist.parse(""), ticketed, client, resolver);
                try (EgressExchange exchange = forward(service, "https://pinned.example:" + port + "/mix")) {
                    assertForbidden(exchange);
                }
                assertEquals(0, ticketed.verifies);
                assertEquals(0, ticketed.redeems);
            }
            assertEquals(0, allowedHits.get());
            assertEquals(0, forbiddenHits.get());
        } finally {
            stop(allowed);
            stop(forbidden);
        }
    }

    /**
     * 通过检查之后只连接这一次返回的地址。再次解析即使会得到回环，也不会被拿去拨号。
     * 免证名单上的主机如果不是 https 默认端口，要带证才转发，并且仍然只打已检查的地址。
     */
    @Test
    void allowedResolutionIsPinnedAndNotResolvedAgain() throws Exception {
        try (TestTls tls = TestTls.dns("pinned.example")) {
            int port = ephemeralPort();
            AtomicInteger allowedHits = new AtomicInteger();
            AtomicInteger forbiddenHits = new AtomicInteger();
            AtomicReference<String> hostHeader = new AtomicReference<>();
            HttpsServer allowed = tls.listen(StandInAddresses.HOST, port);
            ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "sidecar-dest-pin");
                thread.setDaemon(true);
                return thread;
            });
            allowed.setExecutor(pool);
            allowed.createContext("/ok", exchange -> {
                allowedHits.incrementAndGet();
                hostHeader.set(exchange.getRequestHeaders().getFirst("Host"));
                byte[] payload = "from-allowed".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            });
            AtomicInteger resolves = new AtomicInteger();
            NameResolver resolver = host -> {
                int count = resolves.incrementAndGet();
                if (!"pinned.example".equals(host)) {
                    throw new UnknownHostException("no address");
                }
                if (count == 1) {
                    return List.of(InetAddress.getByName(StandInAddresses.HOST));
                }
                return List.of(InetAddress.getByName("127.0.0.1"));
            };
            CountingOffice office = new CountingOffice();
            try (ServerSocket loop = new ServerSocket()) {
                loop.bind(new InetSocketAddress("127.0.0.1", port));
                Thread blocked = acceptPlain(loop, forbiddenHits);
                allowed.start();
                try (JdkUpstreamClient client = new JdkUpstreamClient(3000, tls.clientSsl())) {
                    EgressService service = new EgressService(LlmAllowlist.parse("pinned.example"), office, client, resolver);
                    try (EgressExchange exchange = forward(service, "https://pinned.example:" + port + "/ok")) {
                        assertTrue(exchange.forwarded());
                        assertEquals("from-allowed", body(exchange));
                    }
                }
                assertEquals(1, resolves.get());
                assertEquals(1, allowedHits.get());
                assertEquals(0, forbiddenHits.get());
                assertEquals(1, office.verifies);
                assertEquals(1, office.redeems);
                assertEquals("pinned.example:" + port, hostHeader.get());
                blocked.interrupt();
            } finally {
                stop(allowed);
            }
        }
    }

    /**
     * sidecar 自己访问 agentpass 仍走明文 http，不受 {@code /v1/forward} 的方案限制。
     * 经 {@code /v1/forward} 去回环、集群名或明文 http 的文档地址仍拒绝，并且不问 agentpass。
     */
    @Test
    void agentpassSelfCallStaysAllowed() throws Exception {
        StandInAddresses.ensure();
        AtomicInteger verifies = new AtomicInteger();
        AtomicInteger redeems = new AtomicInteger();
        AtomicInteger hits = new AtomicInteger();
        HttpServer pass = server("127.0.0.1", 0, verifies, null);
        pass.removeContext("/");
        pass.createContext(EgressPaths.VERIFY, exchange -> {
            verifies.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            writeJson(exchange, 200, verdictJson(false));
        });
        pass.createContext(EgressPaths.REDEEM, exchange -> {
            redeems.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            writeJson(exchange, 200, redeemJson(true));
        });
        try (TestTls tls = TestTls.standInIp()) {
            HttpsServer upstream = tls.listen(StandInAddresses.HOST, 0);
            ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "sidecar-dest-pass");
                thread.setDaemon(true);
                return thread;
            });
            upstream.setExecutor(pool);
            upstream.createContext("/hook", exchange -> {
                hits.incrementAndGet();
                exchange.getRequestBody().readAllBytes();
                byte[] payload = "from-allowed".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            });
            try {
                pass.start();
                upstream.start();
                int port = upstream.getAddress().getPort();
                String plain = "http://" + StandInAddresses.HOST + ":" + port + "/hook";
                String target = "https://" + StandInAddresses.HOST + ":" + port + "/hook";
                try (HttpTicketOffice office = new HttpTicketOffice("http://127.0.0.1:" + pass.getAddress().getPort(), 2000);
                     JdkUpstreamClient client = new JdkUpstreamClient(3000, tls.clientSsl())) {
                    EgressService service = new EgressService(LlmAllowlist.parse(""), office, client, SystemNameResolver.INSTANCE);
                    try (EgressExchange blocked = forward(service, "http://127.0.0.1:" + port + "/hook")) {
                        assertForbidden(blocked);
                    }
                    try (EgressExchange blocked = forward(service,
                            "http://jasagent-agentpass.jasagent.svc.cluster.local:18741/health")) {
                        assertForbidden(blocked);
                    }
                    try (EgressExchange blocked = forward(service, plain)) {
                        assertForbidden(blocked);
                    }
                    assertEquals(0, verifies.get());
                    assertEquals(0, hits.get());
                    try (EgressExchange allowed = forward(service, target)) {
                        assertTrue(allowed.forwarded());
                        assertEquals("from-allowed", body(allowed));
                    }
                    assertEquals(1, verifies.get());
                    assertEquals(1, redeems.get());
                    assertEquals(1, hits.get());
                }
            } finally {
                stop(pass);
                stop(upstream);
            }
        }
    }

    /**
     * 请求侧丢掉 Cookie、Cookie2、Forwarded、X-Real-IP 和整个 X-Forwarded-*，比较时不分大小写。
     * Authorization 和请求里的 Set-Cookie 仍可跟去。响应侧丢掉逐跳头、Set-Cookie、jasagent 控制头，
     * 以及含回车或换行的值；响应里的 Cookie 和 X-Forwarded-For 仍抄回。
     */
    @Test
    void responseHeadersAreFilteredAndRequestHeadersStay() {
        Map<String, List<String>> request = new LinkedHashMap<>();
        request.put("CoOkIe", List.of("a=b"));
        request.put("Cookie2", List.of("c=d"));
        request.put("Forwarded", List.of("for=203.0.113.9"));
        request.put("X-Real-IP", List.of("203.0.113.9"));
        request.put("X-Forwarded-For", List.of("203.0.113.9"));
        request.put("X-Forwarded-Host", List.of("evil.example"));
        request.put("X-Forwarded-Proto", List.of("http"));
        request.put("X-Forwarded-Port", List.of("8443"));
        request.put("X-Forwarded-Prefix", List.of("/hidden"));
        request.put("Authorization", List.of("Bearer sample"));
        request.put("Set-Cookie", List.of("from-caller=1"));
        request.put("X-Note", List.of("kept"));
        Map<String, List<String>> outbound = UpstreamHeaders.outbound(request);
        assertFalse(namesContain(outbound, "cookie"));
        assertFalse(namesContain(outbound, "cookie2"));
        assertFalse(namesContain(outbound, "forwarded"));
        assertFalse(namesContain(outbound, "x-real-ip"));
        assertFalse(hasForwardedPrefix(outbound));
        assertEquals("Bearer sample", outbound.get("Authorization").get(0));
        assertEquals("from-caller=1", outbound.get("Set-Cookie").get(0));
        assertEquals("kept", outbound.get("X-Note").get(0));

        Map<String, List<String>> raw = sampleHeaders();
        Map<String, List<String>> inbound = UpstreamHeaders.inbound(raw);
        assertEquals("https://example.com/next", inbound.get("Location").get(0));
        assertEquals("sess-1", inbound.get("Mcp-Session-Id").get(0));
        assertEquals("2025-06-18", inbound.get("MCP-Protocol-Version").get(0));
        assertEquals("\"abc\"", inbound.get("ETag").get(0));
        assertEquals(List.of("</a>; rel=\"next\"", "</b>; rel=\"prev\""), inbound.get("Link"));
        assertEquals("kept", inbound.get("X-Note").get(0));
        assertEquals("response-cookie=1", inbound.get("Cookie").get(0));
        assertEquals("203.0.113.8", inbound.get("X-Forwarded-For").get(0));
        assertEquals(List.of("ok"), inbound.get("X-Mix"));
        assertNull(inbound.get("Set-Cookie"));
        assertNull(inbound.get("X-Jasagent-Ticket"));
        assertNull(inbound.get("X-Bad"));
        for (String hop : List.of(
                "Connection", "Keep-Alive", "Proxy-Authenticate", "Proxy-Authorization", "Proxy-Connection",
                "TE", "Trailer", "Transfer-Encoding", "Upgrade", "Host", "Content-Length", "Expect")) {
            assertNull(inbound.get(hop), hop);
        }
    }

    /**
     * 抄回调用方的头来自上游，跳转不会被继续请求。目的主机用公网名字，不把回环写进免证名单。
     */
    @Test
    void safeResponseHeadersAreCopiedToTheCaller() throws Exception {
        HeaderUpstream upstream = new HeaderUpstream();
        EgressService service = new EgressService(LlmAllowlist.parse("example.com"), new CountingOffice(), upstream,
                TestNameResolver.defaults());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new EgressController(service)).build();
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://example.com/next"))
                .andReturn();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (result.getRequest().isAsyncStarted() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertFalse(result.getRequest().isAsyncStarted());
        assertEquals(302, result.getResponse().getStatus());
        assertEquals("moved", result.getResponse().getContentAsString());
        assertEquals(1, upstream.calls);
        assertEquals("203.0.113.10", upstream.lastAddresses.get(0).getHostAddress());
        assertEquals("https://example.com/next", result.getResponse().getHeader("Location"));
        assertEquals("sess-1", result.getResponse().getHeader("Mcp-Session-Id"));
        assertEquals("2025-06-18", result.getResponse().getHeader("MCP-Protocol-Version"));
        assertEquals("\"abc\"", result.getResponse().getHeader("ETag"));
        assertTrue(result.getResponse().getHeaders("Link").contains("</a>; rel=\"next\""));
        assertTrue(result.getResponse().getHeaders("Link").contains("</b>; rel=\"prev\""));
        assertEquals("kept", result.getResponse().getHeader("X-Note"));
        assertEquals("response-cookie=1", result.getResponse().getHeader("Cookie"));
        assertEquals("203.0.113.8", result.getResponse().getHeader("X-Forwarded-For"));
        assertNull(result.getResponse().getHeader("Set-Cookie"));
        assertNull(result.getResponse().getHeader("X-Jasagent-Ticket"));
        assertNull(result.getResponse().getHeader("X-Bad"));
        String joined = String.join("\n", result.getResponse().getHeaderNames());
        for (String name : result.getResponse().getHeaderNames()) {
            for (String value : result.getResponse().getHeaders(name)) {
                joined = joined + "\n" + value;
            }
        }
        for (String sentinel : List.of(
                "set-cookie-sentinel", "keep-alive-sentinel", "basic-sentinel", "chunked-sentinel",
                "websocket-sentinel", "host-sentinel", "9999", "100-continue-sentinel", "bad\r", "also\n")) {
            assertFalse(joined.contains(sentinel), sentinel);
        }
    }

    /**
     * 真实上游返回的安全头能从 HTTP/1.1 响应里读出来，Set-Cookie 仍留在原始头里，抄回前再丢掉。
     */
    @Test
    void wireCopiesHeadersFromThePinnedAddress() throws Exception {
        StandInAddresses.ensure();
        AtomicInteger hits = new AtomicInteger();
        HttpServer upstream = server(StandInAddresses.HOST, 0, hits, null);
        upstream.removeContext("/");
        upstream.createContext("/next", exchange -> {
            hits.incrementAndGet();
            exchange.getResponseHeaders().set("Location", "https://example.com/next");
            exchange.getResponseHeaders().set("Mcp-Session-Id", "sess-1");
            exchange.getResponseHeaders().set("Set-Cookie", "set-cookie-sentinel=1");
            byte[] payload = "moved".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(302, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        try {
            upstream.start();
            int port = upstream.getAddress().getPort();
            URI uri = URI.create("http://example.com:" + port + "/next");
            try (JdkUpstreamClient client = new JdkUpstreamClient(2000);
                 UpstreamResponse response = client.exchange("GET", uri,
                         List.of(InetAddress.getByName(StandInAddresses.HOST)), Map.of(), null, 0)) {
                assertTrue(response.reached());
                assertEquals(302, response.status());
                Map<String, List<String>> inbound = UpstreamHeaders.inbound(response.headers());
                assertEquals("https://example.com/next", header(inbound, "Location"));
                assertEquals("sess-1", header(inbound, "Mcp-Session-Id"));
                assertNotNull(header(response.headers(), "Set-Cookie"));
                assertNull(header(inbound, "Set-Cookie"));
                assertEquals("moved", new String(response.body().readAllBytes(), StandardCharsets.UTF_8));
            }
            assertEquals(1, hits.get());
        } finally {
            stop(upstream);
        }
    }

    /**
     * api.deepseek.com 和 api.x.ai 仍不带证转发，也不问 agentpass。
     */
    @Test
    void modelAllowlistStillForwardsWithoutTicket() throws Exception {
        RecordingClient client = new RecordingClient();
        CountingOffice office = new CountingOffice();
        office.throwOnCall = true;
        EgressService service = new EgressService(LlmAllowlist.parse(""), office, client, TestNameResolver.defaults());
        for (String url : List.of("https://api.deepseek.com/chat/completions", "https://api.x.ai/v1/chat/completions")) {
            try (EgressExchange exchange = forward(service, "POST", url, "")) {
                assertTrue(exchange.forwarded(), url);
            }
        }
        assertEquals(2, client.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
        assertFalse(UntrustedDestinations.untrusted(client.lastAddresses.get(0)));
    }

    /**
     * HTTPS 仍按 URI 主机校验证书，TCP 只打到已经检查过的地址。
     */
    @Test
    void httpsUsesTheCheckedAddressAndOriginalHostname() throws Exception {
        StandInAddresses.ensure();
        Path dir = Files.createTempDirectory("jasagent-sidecar-tls");
        char[] password = UUID.randomUUID().toString().toCharArray();
        Path store = dir.resolve("server.p12");
        try {
            String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
            Process process = new ProcessBuilder(
                    keytool, "-genkeypair", "-alias", "pinned", "-keyalg", "RSA", "-keysize", "2048",
                    "-storetype", "PKCS12", "-keystore", store.toString(),
                    "-storepass", new String(password), "-keypass", new String(password),
                    "-dname", "CN=pinned.example", "-ext", "SAN=dns:pinned.example", "-validity", "1")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            if (process.waitFor() != 0) {
                throw new IllegalStateException("keytool failed");
            }
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(store)) {
                keys.load(in, password);
            }
            KeyManagerFactory keysFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keysFactory.init(keys, password);
            TrustManagerFactory trustFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustFactory.init(keys);
            SSLContext serverSsl = SSLContext.getInstance("TLS");
            serverSsl.init(keysFactory.getKeyManagers(), null, null);
            SSLContext clientSsl = SSLContext.getInstance("TLS");
            clientSsl.init(null, trustFactory.getTrustManagers(), null);
            int port = ephemeralPort();
            AtomicInteger allowedHits = new AtomicInteger();
            AtomicInteger forbiddenHits = new AtomicInteger();
            try (SSLServerSocket https = (SSLServerSocket) serverSsl.getServerSocketFactory().createServerSocket()) {
                https.bind(new InetSocketAddress(StandInAddresses.HOST, port));
                try (ServerSocket loop = new ServerSocket()) {
                    loop.bind(new InetSocketAddress("127.0.0.1", port));
                    Thread allowed = acceptHttps(https, allowedHits);
                    Thread blocked = acceptPlain(loop, forbiddenHits);
                    NameResolver resolver = host -> {
                        if (!"pinned.example".equals(host)) {
                            throw new UnknownHostException("no address");
                        }
                        return List.of(InetAddress.getByName(StandInAddresses.HOST));
                    };
                    CountingOffice office = new CountingOffice();
                    try (JdkUpstreamClient client = new JdkUpstreamClient(3000, clientSsl)) {
                        EgressService service = new EgressService(LlmAllowlist.parse("pinned.example"), office, client, resolver);
                        String url = "https://pinned.example:" + port + "/tls";
                        try (EgressExchange exchange = forward(service, "GET", url, "")) {
                            assertFalse(exchange.forwarded());
                            assertEquals(401, exchange.status());
                            assertTrue(body(exchange).contains("\"reason\":\"missing-ticket\""));
                            assertFalse(body(exchange).contains("forbidden-target"));
                        }
                        assertEquals(0, allowedHits.get());
                        assertEquals(0, office.verifies);
                        try (EgressExchange exchange = forward(service, url)) {
                            assertTrue(exchange.forwarded());
                            assertEquals("ok", body(exchange));
                        }
                    }
                    assertEquals(1, allowedHits.get());
                    assertEquals(0, forbiddenHits.get());
                    assertEquals(1, office.verifies);
                    assertEquals(1, office.redeems);
                    blocked.interrupt();
                    allowed.join(1000);
                }
            }
        } finally {
            java.util.Arrays.fill(password, '\0');
            Files.deleteIfExists(store);
            Files.deleteIfExists(dir);
        }
    }

    /**
     * 免证名单里写上危险主机，通行证一被调用就失败，用来证明拒绝发生在那之前。
     *
     * @return 会在拨号或问 agentpass 时让用例失败的服务
     */
    private static EgressService guarded() {
        CountingOffice office = new CountingOffice();
        office.throwOnCall = true;
        return new EgressService(LlmAllowlist.parse(String.join(",",
                "127.0.0.1", "::1", "0.0.0.0", "::", "10.0.0.1", "192.168.1.1", "169.254.169.254",
                "localhost", "100.64.0.1", "::ffff:127.0.0.1", "::ffff:10.0.0.1",
                "jasagent-mysql", "jasagent-redis", "jasagent-gateway", "jasagent-nacos", "nacos",
                "jasagent-agentpass", "jasagent-web", "jasagent-rag", "jasagent-sidecar",
                "jasagent-otel-collector", "jasagent-prometheus", "jasagent-grafana")),
                office, new RecordingClient(), TestNameResolver.defaults());
    }

    /**
     * 应拒绝的目的地址。映射字面量、缩短写法和集群后缀都在里面。
     *
     * @return 绝对地址
     */
    private static List<String> forbiddenUrls() {
        List<String> urls = new ArrayList<>();
        for (String host : List.of(
                "127.0.0.1", "127.1", "2130706433", "[::1]", "0.0.0.0", "0", "00", "[::]",
                "169.254.169.254", "[fe80::1]", "10.0.0.1", "10.1", "10.0.0", "127.0", "172.16.0.1", "172.31.255.255",
                "192.168.1.1", "100.64.0.1", "100.127.255.255", "[fd00::1]", "[fc00::1]",
                "224.0.0.1", "[ff02::1]", "[::ffff:127.0.0.1]", "[::ffff:10.0.0.1]",
                "[::ffff:169.254.169.254]", "[::ffff:192.168.0.1]", "[::ffff:100.64.0.1]",
                "[::ffff:172.16.0.1]", "[::ffff:224.0.0.1]", "[::ffff:0.0.0.0]", "localhost",
                "jasagent-mysql", "jasagent-redis", "jasagent-gateway", "jasagent-nacos", "nacos",
                "jasagent-agentpass", "jasagent-web", "jasagent-rag", "jasagent-sidecar",
                "jasagent-otel-collector", "jasagent-prometheus", "jasagent-grafana",
                "foo.svc", "foo.cluster.local", "JASAGENT-MYSQL")) {
            urls.add("http://" + host + "/a");
        }
        urls.add("http://jasagent-mysql.jasagent.svc.cluster.local:3306/x");
        urls.add("http://jasagent-agentpass.jasagent.svc.cluster.local:18741/health");
        return urls;
    }

    /**
     * 造一份带安全头、逐跳头和非法值的响应头。
     *
     * @return 原始头
     */
    private static Map<String, List<String>> sampleHeaders() {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("Location", List.of("https://example.com/next"));
        headers.put("Mcp-Session-Id", List.of("sess-1"));
        headers.put("MCP-Protocol-Version", List.of("2025-06-18"));
        headers.put("ETag", List.of("\"abc\""));
        headers.put("Link", List.of("</a>; rel=\"next\"", "</b>; rel=\"prev\""));
        headers.put("X-Note", List.of("kept"));
        headers.put("Cookie", List.of("response-cookie=1"));
        headers.put("X-Forwarded-For", List.of("203.0.113.8"));
        headers.put("X-Mix", List.of("ok", "bad\nvalue"));
        headers.put("Set-Cookie", List.of("set-cookie-sentinel=1"));
        headers.put("X-Jasagent-Ticket", List.of("should-drop"));
        headers.put("Connection", List.of("keep-alive-sentinel"));
        headers.put("Keep-Alive", List.of("timeout=9"));
        headers.put("Proxy-Authenticate", List.of("basic-sentinel"));
        headers.put("Proxy-Authorization", List.of("basic-sentinel"));
        headers.put("Proxy-Connection", List.of("keep-alive-sentinel"));
        headers.put("TE", List.of("trailers"));
        headers.put("Trailer", List.of("X-Note"));
        headers.put("Transfer-Encoding", List.of("chunked-sentinel"));
        headers.put("Upgrade", List.of("websocket-sentinel"));
        headers.put("Host", List.of("host-sentinel"));
        headers.put("Content-Length", List.of("9999"));
        headers.put("Expect", List.of("100-continue-sentinel"));
        headers.put("X-Bad", List.of("bad\r\ninject", "also\nbad"));
        headers.put("Content-Type", List.of("text/plain;charset=UTF-8"));
        return headers;
    }

    /**
     * 用 GET 和测试证转发一次。
     *
     * @param service 出站服务
     * @param url 目的地址
     * @return 还没关闭的结果
     */
    private static EgressExchange forward(EgressService service, String url) {
        return forward(service, "GET", url, TICKET);
    }

    /**
     * 转发一次。证为空时表示调用方没有带证。
     *
     * @param service 出站服务
     * @param method 方法
     * @param url 目的地址
     * @param ticket 证明文，可以是空
     * @return 还没关闭的结果
     */
    private static EgressExchange forward(EgressService service, String method, String url, String ticket) {
        return service.forward(new ForwardRequest(method, url, Map.of(), ticket, "", "", "", "", ""), null, 0);
    }

    /**
     * 确认这次是 {@code forbidden-target}，状态是 403。
     *
     * @param exchange 转发结果
     */
    private static void assertForbidden(EgressExchange exchange) throws Exception {
        assertFalse(exchange.forwarded());
        assertEquals(403, exchange.status());
        String text = body(exchange);
        assertTrue(text.contains("\"reason\":\"forbidden-target\""), text);
        assertFalse(text.contains("bad-target"));
    }

    /**
     * 判断头映射里有没有这个名字，忽略大小写。
     *
     * @param headers 头映射
     * @param name 要找的名字
     * @return 找到时为真
     */
    private static boolean namesContain(Map<String, List<String>> headers, String name) {
        for (String key : headers.keySet()) {
            if (key != null && key.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断有没有 {@code X-Forwarded-} 前缀的头，忽略大小写。
     *
     * @param headers 头映射
     * @return 有这类头时为真
     */
    private static boolean hasForwardedPrefix(Map<String, List<String>> headers) {
        for (String key : headers.keySet()) {
            if (key != null && key.toLowerCase(java.util.Locale.ROOT).startsWith("x-forwarded-")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 按名字找头，忽略大小写。上游实现可能改写大小写，值仍然要在。
     *
     * @param headers 头映射，可以是空
     * @param name 要找的名字
     * @return 第一个值；没有时为空
     */
    private static String header(Map<String, List<String>> headers, String name) {
        if (headers == null || name == null) {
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
     * 读完正文。
     *
     * @param exchange 转发结果
     * @return 正文字符串
     */
    private static String body(EgressExchange exchange) throws Exception {
        return new String(exchange.body().readAllBytes(), StandardCharsets.UTF_8);
    }

    /**
     * 从守卫服务里取出记录用的客户端。
     *
     * @param service {@link #guarded()} 造出的服务
     * @return 同一个客户端
     */
    private static RecordingClient clientOf(EgressService service) {
        return (RecordingClient) readField(service, "upstream");
    }

    /**
     * 从守卫服务里取出计数用的通行证端口。
     *
     * @param service {@link #guarded()} 造出的服务
     * @return 同一个端口
     */
    private static CountingOffice officeOf(EgressService service) {
        return (CountingOffice) readField(service, "office");
    }

    /**
     * 读出服务里的协作对象。只在测试里用，生产代码不反射。
     *
     * @param service 出站服务
     * @param name 字段名
     * @return 字段值
     */
    private static Object readField(EgressService service, String name) {
        try {
            java.lang.reflect.Field field = EgressService.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(service);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * 拼出 IPv4 映射的 16 字节。前十个字节是 0，接着两个 0xff。
     *
     * @param v4 嵌入的四字节
     * @return 十六字节
     */
    private static byte[] mapped(byte[] v4) {
        byte[] raw = new byte[16];
        raw[10] = (byte) 0xff;
        raw[11] = (byte) 0xff;
        System.arraycopy(v4, 0, raw, 12, 4);
        return raw;
    }

    /**
     * 在文档地址上取一个空闲端口，随后可以同时绑到回环。
     *
     * @return 端口
     */
    private static int ephemeralPort() throws Exception {
        StandInAddresses.ensure();
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(StandInAddresses.HOST, 0));
            return socket.getLocalPort();
        }
    }

    /**
     * 在给定地址上开一个会计数的临时服务器。端口为 0 时由系统分配。
     *
     * @param host 绑定地址
     * @param port 端口，0 表示临时端口
     * @param hits 收到请求时加一
     * @param hostHeader 非空时记下 Host 头
     * @return 尚未启动的服务器
     */
    private static HttpServer server(String host, int port, AtomicInteger hits, AtomicReference<String> hostHeader) throws Exception {
        if (StandInAddresses.HOST.equals(host)) {
            StandInAddresses.ensure();
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(host, port), 0);
        ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "sidecar-dest-test");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(pool);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            if (hostHeader != null) {
                hostHeader.set(exchange.getRequestHeaders().getFirst("Host"));
            }
            byte[] payload = "from-allowed".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        return server;
    }

    /**
     * 停掉临时服务器并关闭线程池。
     *
     * @param server 测试自己启动的服务器，可以是空
     */
    private static void stop(HttpServer server) {
        if (server == null) {
            return;
        }
        server.stop(0);
        if (server.getExecutor() instanceof ExecutorService pool) {
            pool.shutdownNow();
        }
    }

    /**
     * 写出 JSON。调用方已经读完请求体。
     *
     * @param exchange 当前交换
     * @param status 状态码
     * @param json 正文
     */
    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws java.io.IOException {
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }

    /**
     * 造一份可以通过的校验报告。
     *
     * @param used 是否已经用过
     * @return JSON
     */
    private static String verdictJson(boolean used) {
        return "{\"proofValid\":true,\"used\":" + used + ",\"expired\":false,\"userMatch\":true,"
                + "\"targetMatch\":true,\"tenantMatch\":true,\"sessionMatch\":true,\"executionMatch\":true,"
                + "\"accepted\":" + (!used) + ",\"reason\":null}";
    }

    /**
     * 造一份核销成功的响应。
     *
     * @param redeemed 是否核销成功
     * @return JSON
     */
    private static String redeemJson(boolean redeemed) {
        return "{\"redeemed\":" + redeemed + ",\"proofValid\":true,\"used\":true,\"expired\":false,"
                + "\"userMatch\":true,\"targetMatch\":true,\"tenantMatch\":true,\"sessionMatch\":true,"
                + "\"executionMatch\":true,\"accepted\":true,\"reason\":\"redeemed\"}";
    }

    /**
     * 接受一次 TLS 连接并回一段短响应。
     *
     * @param server 已经绑定的 TLS 套接字
     * @param hits 收到连接时加一
     * @return 守护线程
     */
    private static Thread acceptHttps(SSLServerSocket server, AtomicInteger hits) {
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                hits.incrementAndGet();
                InputStream in = socket.getInputStream();
                byte[] buf = new byte[2048];
                int total = 0;
                while (total < 4 || !ended(buf, total)) {
                    int count = in.read(buf, total, buf.length - total);
                    if (count < 0) {
                        return;
                    }
                    total += count;
                }
                byte[] payload = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".getBytes(StandardCharsets.US_ASCII);
                socket.getOutputStream().write(payload);
                socket.getOutputStream().flush();
            } catch (Exception ex) {
                // 用例结束时关闭套接字会打断等待，不把可能含地址的消息送出去。
            }
        }, "sidecar-dest-tls");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * 回环上的监听。一旦收到连接就计数，用来证明没有打到禁止地址。
     *
     * @param server 回环套接字
     * @param hits 收到连接时加一
     * @return 守护线程
     */
    private static Thread acceptPlain(ServerSocket server, AtomicInteger hits) {
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                hits.incrementAndGet();
                socket.close();
            } catch (Exception ex) {
                // 没人连接时，测试结束会关掉套接字。
            }
        }, "sidecar-dest-loop");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * 判断已经读到的请求头是否到了空行。
     *
     * @param buf 已读字节
     * @param total 有效长度
     * @return 看到 CRLF CRLF 时为真
     */
    private static boolean ended(byte[] buf, int total) {
        for (int i = 0; i + 3 < total; i++) {
            if (buf[i] == '\r' && buf[i + 1] == '\n' && buf[i + 2] == '\r' && buf[i + 3] == '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * 记下客户端收到的地址，不拨号。
     */
    private static final class RecordingClient implements UpstreamClient {
        private int calls;
        private List<InetAddress> lastAddresses = List.of();
        private final List<InetAddress> seen = new ArrayList<>();

        /**
         * 记下地址并返回固定正文。不受信任的地址算作用例失败。
         *
         * @param method 方法
         * @param uri 规范地址
         * @param addresses 已经检查过的地址
         * @param headers 请求头
         * @param body 正文
         * @param contentLength 长度
         * @return 200 和 {@code ok}
         */
        @Override
        public UpstreamResponse exchange(String method, URI uri, List<InetAddress> addresses, Map<String, List<String>> headers,
                                          InputStream body, long contentLength) {
            calls++;
            lastAddresses = addresses == null ? List.of() : List.copyOf(addresses);
            seen.addAll(lastAddresses);
            for (InetAddress address : lastAddresses) {
                if (UntrustedDestinations.untrusted(address)) {
                    throw new AssertionError("untrusted address reached the client");
                }
            }
            return UpstreamResponse.reached(200, "text/plain", new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)));
        }
    }

    /**
     * 按调用次数回答校验和核销。可以设成一调用就失败。
     */
    private static final class CountingOffice implements TicketOffice {
        private int verifies;
        private int redeems;
        private boolean throwOnCall;

        /**
         * 返回可以转发的报告，或在不该被调用时失败。
         *
         * @param call 绑定字段
         * @param ticket 证明文
         * @return 可接受的报告
         */
        @Override
        public TicketVerdict verify(TicketCall call, String ticket) {
            if (throwOnCall) {
                throw new AssertionError("agentpass must not be called");
            }
            verifies++;
            return TicketVerdict.ready();
        }

        /**
         * 返回核销成功，或在不该被调用时失败。
         *
         * @param call 绑定字段
         * @param ticket 证明文
         * @return 核销成功
         */
        @Override
        public TicketRedeem redeem(TicketCall call, String ticket) {
            if (throwOnCall) {
                throw new AssertionError("agentpass must not be called");
            }
            redeems++;
            return new TicketRedeem(true, TicketVerdict.ready());
        }
    }

    /**
     * 返回一份带安全头和哨兵头的 302，不拨号。
     */
    private static final class HeaderUpstream implements UpstreamClient {
        private int calls;
        private List<InetAddress> lastAddresses = List.of();

        /**
         * 记下地址并返回 302。
         *
         * @param method 方法
         * @param uri 规范地址
         * @param addresses 已经检查过的地址
         * @param headers 请求头
         * @param body 正文
         * @param contentLength 长度
         * @return 带样例头的响应
         */
        @Override
        public UpstreamResponse exchange(String method, URI uri, List<InetAddress> addresses, Map<String, List<String>> headers,
                                          InputStream body, long contentLength) {
            calls++;
            lastAddresses = addresses == null ? List.of() : List.copyOf(addresses);
            return UpstreamResponse.reached(302, "text/plain;charset=UTF-8", sampleHeaders(),
                    new ByteArrayInputStream("moved".getBytes(StandardCharsets.UTF_8)));
        }
    }
}
