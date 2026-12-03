package dev.jasagent.sidecar;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用假的通行证服务和假的上游核对出站规则：大模型主机无证放行，其它主机无证拒绝，
 * 有效证才转发，同一张证第二次不转发。这些用例不监听 18721、18731、18732、18741 或 18751。
 */
class SidecarEgressTest {
    /**
     * 测试用的证明文。日志断言要确认这串不会出现。
     */
    private static final String TICKET = "ticket-do-not-log-9f3a";
    /**
     * 测试用的授权值。它应该跟到上游，但不应该出现在日志里。
     */
    private static final String BEARER = "Bearer test-token";

    private RecordingUpstream upstream;
    private ScriptedOffice office;
    private MockMvc mvc;

    /**
     * 每个用例都从新的上游和通行证替身开始，避免上一张证的核销影响下一例。
     */
    @BeforeEach
    void setUp() {
        upstream = new RecordingUpstream();
        office = new ScriptedOffice();
        EgressService service = new EgressService(LlmAllowlist.parse(""), office, upstream, TestNameResolver.defaults());
        mvc = MockMvcBuilders.standaloneSetup(new EgressController(service), new HealthController()).build();
    }

    /**
     * 发出一次 {@code /v1/forward} 并等到虚拟线程把响应写完。健康检查不走这条路径。
     *
     * @param builder 已经带好目的地址和正文的请求
     * @return 异步结束后的结果
     */
    private MvcResult completed(RequestBuilder builder) throws Exception {
        MvcResult result = mvc.perform(builder).andReturn();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (result.getRequest().isAsyncStarted() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertFalse(result.getRequest().isAsyncStarted(), "forward did not finish");
        return result;
    }

    /**
     * 对已经完成的结果套用状态和正文断言。
     *
     * @param result 异步结束后的结果
     * @param matchers 状态、正文等断言
     */
    private static void expect(MvcResult result, ResultMatcher... matchers) throws Exception {
        for (ResultMatcher matcher : matchers) {
            matcher.match(result);
        }
    }

    /**
     * {@code /health} 不访问通行证，也不转发。带上证明文头也不会核销。
     */
    @Test
    void healthDoesNotForwardOrRedeem() throws Exception {
        mvc.perform(get(EgressPaths.HEALTH).header(EgressHeaders.TICKET, TICKET))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"up\"}"));
        assertEquals(0, upstream.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
    }

    /**
     * api.deepseek.com 和 api.x.ai 不带证也转发，并且不去问 agentpass。
     */
    @Test
    void modelHostWithoutTicketIsForwarded() throws Exception {
        office.throwOnCall = true;
        for (String url : List.of(
                "https://api.deepseek.com/chat/completions",
                "https://api.x.ai/v1/chat/completions",
                "https://API.X.AI/v1/models")) {
            expect(completed(post(EgressPaths.FORWARD)
                            .header(EgressHeaders.URL, url)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ping\":true}")),
                    status().isOk(),
                    content().string("llm-ok"));
        }
        assertEquals(3, upstream.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
        assertEquals("api.x.ai", upstream.lastUri.getHost());
        assertEquals("203.0.113.10", upstream.lastAddresses.get(0).getHostAddress());
        assertFalse(headerNamed(upstream.lastHeaders, EgressHeaders.TICKET));
    }

    /**
     * 额外名单里的主机同样无证转发。名单外的相似名字不行。
     */
    @Test
    void extraAllowlistHostWithoutTicketIsForwarded() throws Exception {
        EgressService service = new EgressService(LlmAllowlist.parse("hooks.example.com"), new ScriptedOffice(), upstream, TestNameResolver.defaults());
        byte[] payload = "ping".getBytes(StandardCharsets.UTF_8);
        try (EgressExchange outcome = service.forward(new ForwardRequest("POST", "https://hooks.example.com/hook",
                Map.of(), "", "", "", "", "", ""), new ByteArrayInputStream(payload), payload.length)) {
            assertTrue(outcome.forwarded());
            assertEquals(200, outcome.status());
        }
        assertEquals(1, upstream.calls);
        assertEquals("hooks.example.com", upstream.lastUri.getHost());
    }

    /**
     * 其它主机不带证时拒绝，上游收不到请求，agentpass 也不会被问到。
     * {@code X-Forwarded-Host} 不能把名单外的地址伪装成大模型主机。
     */
    @Test
    void otherHostWithoutTicketIsRejected() throws Exception {
        office.throwOnCall = true;
        for (String url : List.of(
                "https://example.com/v1",
                "https://api.deepseek.com.evil.com/chat/completions",
                "https://evil.api.x.ai/v1")) {
            expect(completed(post(EgressPaths.FORWARD)
                            .header(EgressHeaders.URL, url)
                            .header("X-Forwarded-Host", "api.deepseek.com")
                            .content("secret")),
                    status().isUnauthorized(),
                    content().json("{\"admitted\":false,\"reason\":\"missing-ticket\"}"));
        }
        assertEquals(0, upstream.calls);
        assertEquals(0, office.verifies);
    }

    /**
     * 用户信息不能借大模型主机的名字混过放行，这种地址直接拒绝并且不转发。
     */
    @Test
    void userInfoDoesNotBypassAllowlist() throws Exception {
        office.throwOnCall = true;
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://api.deepseek.com@evil.example/chat")),
                status().isBadRequest(),
                content().json("{\"admitted\":false,\"reason\":\"bad-target\"}"));
        assertEquals(0, upstream.calls);
    }

    /**
     * 有效证先校验再核销，然后才把正文送到上游。通行证头不到上游，授权头要到。
     * 日志里不能出现证明文和测试令牌。
     */
    @Test
    void validTicketIsForwarded() throws Exception {
        ListAppender<ILoggingEvent> logs = attachLogs();
        try {
            expect(completed(post(EgressPaths.FORWARD)
                            .header(EgressHeaders.URL, "https://example.com/hook?x=1")
                            .header(EgressHeaders.TICKET, TICKET)
                            .header(EgressHeaders.TENANT, "local")
                            .header(EgressHeaders.USER, "alice")
                            .header(EgressHeaders.SESSION, "session-1")
                            .header(EgressHeaders.EXECUTION, "exec-1")
                            .header(EgressHeaders.TOOL, "web.fetch")
                            .header("Authorization", BEARER)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"n\":1}")),
                    status().isOk(),
                    content().string("llm-ok"));
            assertEquals(1, upstream.calls);
            assertEquals(1, office.verifies);
            assertEquals(1, office.redeems);
            assertEquals("https://example.com/hook?x=1", office.last.target());
            assertEquals("local", office.last.tenantId());
            assertEquals("alice", office.last.userId());
            assertEquals("session-1", office.last.sessionId());
            assertEquals("exec-1", office.last.executionId());
            assertEquals("web.fetch", office.last.toolName());
            assertEquals("{\"n\":1}", new String(upstream.lastBody, StandardCharsets.UTF_8));
            assertFalse(headerNamed(upstream.lastHeaders, EgressHeaders.TICKET));
            assertFalse(valuesContain(upstream.lastHeaders, TICKET));
            assertTrue(valuesContain(upstream.lastHeaders, BEARER));
            String text = logText(logs);
            assertFalse(text.contains(TICKET));
            assertFalse(text.contains("test-token"));
        } finally {
            detachLogs(logs);
        }
    }

    /**
     * 只有 {@code X-Jasagent-Pass} 时同样可以核销并转发。
     */
    @Test
    void passHeaderIsForwardedOnce() throws Exception {
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://example.com/pass")
                        .header(EgressHeaders.PASS, TICKET)
                        .content("once")),
                status().isOk());
        assertEquals(1, upstream.calls);
        assertEquals(1, office.redeems);
        assertFalse(headerNamed(upstream.lastHeaders, EgressHeaders.PASS));
    }

    /**
     * 同一张证第二次校验会看到已用，上游只在第一次收到请求。
     */
    @Test
    void sameTicketIsRejectedTheSecondTime() throws Exception {
        String url = "https://example.com/once";
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, url)
                        .header(EgressHeaders.TICKET, TICKET)
                        .content("first")),
                status().isOk());
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, url)
                        .header(EgressHeaders.TICKET, TICKET)
                        .content("second")),
                status().isForbidden(),
                content().json("{\"admitted\":false,\"reason\":\"used\"}"));
        assertEquals(1, upstream.calls);
        assertEquals("first", new String(upstream.lastBody, StandardCharsets.UTF_8));
        assertTrue(office.verifies >= 2);
    }

    /**
     * 伪证、过期和目标不匹配都不转发。
     */
    @Test
    void forgedExpiredAndMismatchedTicketsAreNotForwarded() throws Exception {
        office.preset = TicketVerdict.invalid(EgressReasons.PROOF_INVALID);
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://example.com/forged")
                        .header(EgressHeaders.TICKET, "forged")),
                status().isUnauthorized(),
                content().json("{\"admitted\":false,\"reason\":\"proof-invalid\"}"));
        office.preset = new TicketVerdict(true, false, true, true, true, true, true, true, false, "expired");
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://example.com/expired")
                        .header(EgressHeaders.TICKET, "expired")),
                status().isForbidden(),
                content().json("{\"admitted\":false,\"reason\":\"expired\"}"));
        office.preset = new TicketVerdict(true, false, false, true, false, true, true, true, false, "target-mismatch");
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://example.com/mismatch")
                        .header(EgressHeaders.TICKET, "mismatch")),
                status().isForbidden(),
                content().json("{\"admitted\":false,\"reason\":\"target-mismatch\"}"));
        assertEquals(0, upstream.calls);
    }

    /**
     * 大模型主机即使带了证也不核销，避免一次模型调用把别的证用掉。
     */
    @Test
    void modelHostDoesNotRedeemPresentedTicket() throws Exception {
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://api.deepseek.com/chat/completions")
                        .header(EgressHeaders.TICKET, TICKET)
                        .content("model")),
                status().isOk());
        assertEquals(1, upstream.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
    }

    /**
     * 显式写出 {@code :443} 仍按默认端口免证，不去问 agentpass，也不核销出示的证。
     */
    @Test
    void explicitDefaultPortStaysExempt() throws Exception {
        office.throwOnCall = true;
        for (String url : List.of(
                "https://api.deepseek.com:443/chat/completions",
                "https://api.x.ai:443/v1/chat/completions",
                "https://API.DeepSeek.COM:443/chat/completions")) {
            expect(completed(post(EgressPaths.FORWARD)
                            .header(EgressHeaders.URL, url)
                            .header(EgressHeaders.TICKET, TICKET)
                            .content("model")),
                    status().isOk(),
                    content().string("llm-ok"));
        }
        assertEquals(3, upstream.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
        assertEquals("https://api.deepseek.com/chat/completions", upstream.lastUri.toString());
    }

    /**
     * 明文 http 在免证拨号、校验和核销之前拒绝。带证的大模型主机和其它主机都是 {@code forbidden-target}。
     * {@code ftp} 仍然是 {@code bad-target}，两条不混用。
     */
    @Test
    void plainHttpIsForbiddenBeforeTicketOrAllowlist() throws Exception {
        office.throwOnCall = true;
        for (String url : List.of(
                "http://api.deepseek.com/chat/completions",
                "http://api.deepseek.com:443/chat/completions",
                "http://api.x.ai/v1/chat/completions",
                "http://example.com/hook",
                "HTTP://example.com/a")) {
            expect(completed(post(EgressPaths.FORWARD)
                            .header(EgressHeaders.URL, url)
                            .header(EgressHeaders.TICKET, TICKET)
                            .content("no")),
                    status().isForbidden(),
                    content().json("{\"admitted\":false,\"reason\":\"forbidden-target\"}"));
        }
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "ftp://example.com/file")
                        .header(EgressHeaders.TICKET, TICKET)),
                status().isBadRequest(),
                content().json("{\"admitted\":false,\"reason\":\"bad-target\"}"));
        assertEquals(0, upstream.calls);
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
    }

    /**
     * 免证名单上的非默认 https 端口不带证时收 {@code missing-ticket}，不拨号。
     * 带证且和证一致才转发，不是 {@code forbidden-target}。
     */
    @Test
    void nonDefaultHttpsPortNeedsTicket() throws Exception {
        office.throwOnCall = true;
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, "https://api.deepseek.com:80/chat/completions")
                        .content("no")),
                status().isUnauthorized(),
                content().json("{\"admitted\":false,\"reason\":\"missing-ticket\"}"));
        String url = "https://api.deepseek.com:8443/chat/completions";
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, url)
                        .content("no")),
                status().isUnauthorized(),
                content().json("{\"admitted\":false,\"reason\":\"missing-ticket\"}"));
        assertEquals(0, upstream.calls);
        assertEquals(0, office.verifies);
        office.throwOnCall = false;
        expect(completed(post(EgressPaths.FORWARD)
                        .header(EgressHeaders.URL, url)
                        .header(EgressHeaders.TICKET, TICKET)
                        .content("yes")),
                status().isOk(),
                content().string("llm-ok"));
        assertEquals(1, upstream.calls);
        assertEquals(1, office.verifies);
        assertEquals(1, office.redeems);
        assertEquals(url, office.last.target());
    }

    /**
     * 额外免证主机同样只在 https 默认端口免证。其它端口走持证路径，明文 http 直接拒绝。
     */
    @Test
    void extraAllowlistHostOnlyExemptOnDefaultHttpsPort() throws Exception {
        EgressService service = new EgressService(LlmAllowlist.parse("hooks.example.com"), office, upstream,
                TestNameResolver.defaults());
        office.throwOnCall = true;
        byte[] payload = "ping".getBytes(StandardCharsets.UTF_8);
        try (EgressExchange outcome = service.forward(new ForwardRequest("POST", "https://hooks.example.com:443/hook",
                Map.of(), TICKET, "", "", "", "", ""), new ByteArrayInputStream(payload), payload.length)) {
            assertTrue(outcome.forwarded());
        }
        assertEquals(0, office.verifies);
        assertEquals(0, office.redeems);
        try (EgressExchange outcome = service.forward(new ForwardRequest("POST", "https://hooks.example.com:8443/hook",
                Map.of(), "", "", "", "", "", ""), new ByteArrayInputStream(payload), payload.length)) {
            assertFalse(outcome.forwarded());
            assertEquals(401, outcome.status());
            String text = new String(outcome.body().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"reason\":\"missing-ticket\""));
            assertFalse(text.contains("forbidden-target"));
        }
        assertEquals(0, office.verifies);
        office.throwOnCall = false;
        try (EgressExchange outcome = service.forward(new ForwardRequest("POST", "https://hooks.example.com:8443/hook",
                Map.of(), TICKET, "", "", "", "", ""), new ByteArrayInputStream(payload), payload.length)) {
            assertTrue(outcome.forwarded());
        }
        assertEquals(1, office.verifies);
        assertEquals(1, office.redeems);
        int calls = upstream.calls;
        try (EgressExchange outcome = service.forward(new ForwardRequest("POST", "http://hooks.example.com/hook",
                Map.of(), TICKET, "", "", "", "", ""), new ByteArrayInputStream(payload), payload.length)) {
            assertFalse(outcome.forwarded());
            assertEquals(403, outcome.status());
            String text = new String(outcome.body().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"reason\":\"forbidden-target\""));
        }
        assertEquals(calls, upstream.calls);
        assertEquals(1, office.verifies);
        assertEquals(1, office.redeems);
    }

    /**
     * 把出站服务的日志接到内存列表，用来确认没有写下证明文。
     *
     * @return 已经挂上的列表
     */
    private static ListAppender<ILoggingEvent> attachLogs() {
        Logger logger = (Logger) LoggerFactory.getLogger(EgressService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    /**
     * 取下日志列表，避免影响后面的用例。
     *
     * @param appender 先前挂上的列表
     */
    private static void detachLogs(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(EgressService.class);
        logger.detachAppender(appender);
        appender.stop();
    }

    /**
     * 把记到的日志拼成一段文本。只用于检查某些串不存在。
     *
     * @param appender 日志列表
     * @return 全部格式化消息
     */
    private static String logText(ListAppender<ILoggingEvent> appender) {
        StringBuilder text = new StringBuilder();
        for (ILoggingEvent event : appender.list) {
            text.append(event.getFormattedMessage()).append('\n');
        }
        return text.toString();
    }

    /**
     * 判断头映射里有没有这个名字，忽略大小写。
     *
     * @param headers 送到上游的头
     * @param name 要找的头
     * @return 找到时为真
     */
    private static boolean headerNamed(Map<String, List<String>> headers, String name) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断任一取值是否包含给定文本。用来确认授权头还在、证明文不在。
     *
     * @param headers 送到上游的头
     * @param needle 要找的文本
     * @return 某个值包含它时为真
     */
    private static boolean valuesContain(Map<String, List<String>> headers, String needle) {
        for (List<String> values : headers.values()) {
            for (String value : values) {
                if (value != null && value.contains(needle)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 记下上游实际收到的请求，不拨号。
     */
    private static final class RecordingUpstream implements UpstreamClient {
        private int calls;
        private URI lastUri;
        private List<InetAddress> lastAddresses = List.of();
        private Map<String, List<String>> lastHeaders = Map.of();
        private byte[] lastBody = new byte[0];

        /**
         * 记下这一次并返回固定正文，表示转发已经发生。
         *
         * @param method 方法
         * @param uri 规范地址
         * @param addresses 已经检查过的地址
         * @param headers 过滤后的头
         * @param body 正文流
         * @param contentLength 声明的长度
         * @return 200 和 {@code llm-ok}
         */
        @Override
        public UpstreamResponse exchange(String method, URI uri, List<InetAddress> addresses, Map<String, List<String>> headers,
                                          InputStream body, long contentLength) {
            calls++;
            lastUri = uri;
            lastAddresses = addresses == null ? List.of() : List.copyOf(addresses);
            lastHeaders = headers == null ? Map.of() : headers;
            lastBody = read(body);
            return UpstreamResponse.reached(200, "text/plain;charset=UTF-8",
                    new ByteArrayInputStream("llm-ok".getBytes(StandardCharsets.UTF_8)));
        }

        /**
         * 测试替身把流收下来，方便断言正文。生产路径不这样做。
         *
         * @param body 调用方交来的流，可以是空
         * @return 读到的字节；没有流时是空数组
         */
        private static byte[] read(InputStream body) {
            if (body == null) {
                return new byte[0];
            }
            try {
                return body.readAllBytes();
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    /**
     * 按预设报告或一次性内存状态回答校验和核销，不连接 18741。
     */
    private static final class ScriptedOffice implements TicketOffice {
        private TicketVerdict preset;
        private final Map<String, Boolean> used = new LinkedHashMap<>();
        private int verifies;
        private int redeems;
        private TicketCall last;
        private boolean throwOnCall;

        /**
         * 返回预设报告，或按这张证有没有核销过现造一份。
         *
         * @param call 绑定字段
         * @param ticket 证明文
         * @return 校验报告
         */
        @Override
        public TicketVerdict verify(TicketCall call, String ticket) {
            if (throwOnCall) {
                throw new AssertionError("agentpass must not be called");
            }
            verifies++;
            last = call;
            if (preset != null) {
                return preset;
            }
            if (!TICKET.equals(ticket)) {
                return TicketVerdict.invalid(EgressReasons.PROOF_INVALID);
            }
            if (used.containsKey(ticket)) {
                return new TicketVerdict(true, true, false, true, true, true, true, true, false, EgressReasons.SERVER_REPLAY);
            }
            return TicketVerdict.ready();
        }

        /**
         * 第一次把证标成已用并成功；之后或预设失败时不成功。
         *
         * @param call 绑定字段
         * @param ticket 证明文
         * @return 核销结果
         */
        @Override
        public TicketRedeem redeem(TicketCall call, String ticket) {
            if (throwOnCall) {
                throw new AssertionError("agentpass must not be called");
            }
            redeems++;
            last = call;
            if (preset != null) {
                return new TicketRedeem(false, preset);
            }
            if (!TICKET.equals(ticket) || used.containsKey(ticket)) {
                return new TicketRedeem(false, new TicketVerdict(true, true, false, true, true, true, true, true, false,
                        EgressReasons.SERVER_REPLAY));
            }
            used.put(ticket, Boolean.TRUE);
            return new TicketRedeem(true, TicketVerdict.ready());
        }
    }
}
