package dev.jasagent.sidecar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.util.List;
import java.util.Set;

/**
 * 决定一次出站请求是直接转发、核销后转发，还是拒绝。
 * 进程内时钟和只读工具不进入这里；本服务只处理已经离开 agent 进程的 HTTP。
 * 免证拨号、问 agentpass 和核销之前，先按主机字面量和解析出的每个地址拒绝不受信任目的地，
 * 再拒绝明文 http。免证只认 https 的默认端口 {@link Destination#HTTPS_PORT}，显式写出 {@code :443} 也算。
 * 大模型主机在这个端口上不访问 agentpass。其它主机缺证、伪证、过期、已用或目标不一致时不拨号。
 * 这条规则只用于 {@code /v1/forward} 的上游。sidecar 自己访问 agentpass 不经过这里。
 * 日志只写原因和主机，不写证明文、授权头、查询串和正文。
 */
public final class EgressService {
    private static final Logger log = LoggerFactory.getLogger(EgressService.class);
    /**
     * 允许转发的方法。TRACE 会把请求头回给上游，CONNECT 不在这条 HTTP 入口上处理。
     */
    private static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE");

    private final LlmAllowlist allowlist;
    private final TicketOffice office;
    private final UpstreamClient upstream;
    private final NameResolver names;

    /**
     * 绑定免证名单、通行证端口、上游客户端和主机解析器。构造时不拨号，也不解析。
     *
     * @param allowlist 大模型主机和额外主机
     * @param office 已有 agentpass 的校验和核销
     * @param upstream 获准之后的转发实现，只应连接已经检查过的地址
     * @param names 把主机收成地址的解析器；只用于 {@code /v1/forward} 的上游
     */
    public EgressService(LlmAllowlist allowlist, TicketOffice office, UpstreamClient upstream, NameResolver names) {
        this.allowlist = allowlist;
        this.office = office;
        this.upstream = upstream;
        this.names = names;
    }

    /**
     * 处理一次出站。先做和 028 同一道拨号前检查：不受信任的地址，以及明文 http，都在免证拨号、
     * 问 agentpass 和核销之前拒绝，不拨号，也不消耗证。带证的明文 http 同样停在这一步。
     * 通过之后，只有 https 默认端口 {@link Destination#HTTPS_PORT} 上的免证主机直接转发，并且不核销随请求带来的证。
     * 显式写出 {@code :443} 算默认端口。免证名单上的其它 https 端口走持证路径。
     * 其它主机先校验，通过后再核销，只有核销成功才转发。校验未通过时不转发；除了服务不可达，仍会尝试核销以便 agentpass 记下这次使用。
     * 副作用：可能解析主机、调用通行证服务和上游。拒绝或失败时上游不会收到请求，正文流也不会被读走。
     *
     * @param request 目的地址、方法、证明文和绑定字段；正文不在这个对象里
     * @param body 要转发的正文流。拒绝时不读它。GET、HEAD 或长度为 0 时可以是空
     * @param contentLength 正数是已知长度，0 表示没有正文，负数表示长度未知
     * @return 上游响应流或拒绝 JSON。{@code forwarded} 为假时上游没有成功返回。调用方负责关闭
     */
    public EgressExchange forward(ForwardRequest request, InputStream body, long contentLength) {
        Destination destination = Destination.parse(request.url());
        if (destination == null) {
            log.info("egress rejected reason={} host={}", EgressReasons.BAD_TARGET, "-");
            return EgressExchange.rejected(EgressReasons.BAD_TARGET);
        }
        if (!METHODS.contains(request.method())) {
            log.info("egress rejected reason={} host={}", EgressReasons.METHOD_NOT_ALLOWED, destination.host());
            return EgressExchange.rejected(EgressReasons.METHOD_NOT_ALLOWED);
        }
        UntrustedDestinations.Checked checked = UntrustedDestinations.check(destination.host(), names);
        if (!checked.allowed() || plainHttp(destination)) {
            log.info("egress rejected reason={} host={}", EgressReasons.FORBIDDEN_TARGET, destination.host());
            return EgressExchange.rejected(EgressReasons.FORBIDDEN_TARGET);
        }
        if (allowlist.permits(destination)) {
            log.info("egress forwarded host={} allow=llm", destination.host());
            return send(request, destination, checked.addresses(), body, contentLength);
        }
        if (request.ticket().isBlank()) {
            log.info("egress rejected reason={} host={}", EgressReasons.MISSING_TICKET, destination.host());
            return EgressExchange.rejected(EgressReasons.MISSING_TICKET);
        }
        TicketCall call = new TicketCall(request.tenantId(), request.userId(), request.sessionId(),
                request.executionId(), destination.canonical(), request.toolName());
        TicketVerdict verdict = verify(call, request.ticket());
        if (!verdict.admissible()) {
            if (!EgressReasons.UNREACHABLE.equals(verdict.reason())) {
                redeemQuietly(call, request.ticket());
            }
            String reason = TicketVerdict.explain(verdict);
            log.info("egress rejected reason={} host={}", reason, destination.host());
            return EgressExchange.rejected(reason);
        }
        TicketRedeem redeemed = redeem(call, request.ticket());
        if (!redeemed.redeemed()) {
            String reason = TicketVerdict.explain(redeemed.verdict());
            log.info("egress rejected reason={} host={}", reason, destination.host());
            return EgressExchange.rejected(reason);
        }
        log.info("egress forwarded host={} allow=ticket", destination.host());
        return send(request, destination, checked.addresses(), body, contentLength);
    }

    /**
     * 判断方案是不是明文 http。这种目的地不能免证，也不能进入校验、核销或拨号。
     * {@code ftp} 等无法解析的方案不会到这里，它们在更早的时候已经是 {@code bad-target}。
     *
     * @param destination 已经解析的目的地
     * @return 方案不是 https 时为真
     */
    private static boolean plainHttp(Destination destination) {
        return !"https".equals(destination.scheme());
    }

    /**
     * 向通行证服务校验。客户端抛错时当成不可达，不把异常消息写进日志。
     *
     * @param call 绑定字段
     * @param ticket 证明文
     * @return 校验报告；失败时是不可达报告
     */
    private TicketVerdict verify(TicketCall call, String ticket) {
        try {
            TicketVerdict verdict = office.verify(call, ticket);
            return verdict == null ? TicketVerdict.unreachable() : verdict;
        } catch (RuntimeException ex) {
            log.info("agentpass verify failed kind={}", ex.getClass().getSimpleName());
            return TicketVerdict.unreachable();
        }
    }

    /**
     * 向通行证服务核销。客户端抛错时当成没有核销成功。
     *
     * @param call 绑定字段
     * @param ticket 证明文
     * @return 核销结果；失败时未核销
     */
    private TicketRedeem redeem(TicketCall call, String ticket) {
        try {
            TicketRedeem redeemed = office.redeem(call, ticket);
            return redeemed == null ? TicketRedeem.unreachable() : redeemed;
        } catch (RuntimeException ex) {
            log.info("agentpass redeem failed kind={}", ex.getClass().getSimpleName());
            return TicketRedeem.unreachable();
        }
    }

    /**
     * 校验未通过时补一次核销，让 agentpass 有机会记下伪证、过期或目标不匹配。
     * 这次核销的结果不改变拒绝决定。服务不可达时不要调用本方法。
     *
     * @param call 绑定字段
     * @param ticket 证明文
     */
    private void redeemQuietly(TicketCall call, String ticket) {
        try {
            office.redeem(call, ticket);
        } catch (RuntimeException ex) {
            log.info("agentpass redeem failed kind={}", ex.getClass().getSimpleName());
        }
    }

    /**
     * 把已经获准的请求送到上游。头在这里滤掉通行证。正文按流送出，响应也按流交回。
     * 只把已经检查过的地址交给客户端，客户端不得再按 URI 解析。
     * 连接失败变成 502，不附带异常原文，也不读取正文来拼错误信息。
     *
     * @param request 原始出站请求
     * @param destination 已经解析的目的地
     * @param addresses 通过检查的地址，连接只能打到这些地址
     * @param body 正文流，可以是空
     * @param contentLength 正数是已知长度，0 表示没有正文，负数表示长度未知
     * @return 上游结果，或未转发的失败结果。调用方负责关闭
     */
    private EgressExchange send(ForwardRequest request, Destination destination, List<InetAddress> addresses,
                                InputStream body, long contentLength) {
        InputStream payload = noBody(request.method(), contentLength) ? null : body;
        long length = payload == null ? 0 : contentLength;
        UpstreamResponse response = null;
        try {
            response = upstream.exchange(request.method(), URI.create(destination.canonical()), addresses,
                    UpstreamHeaders.outbound(request.headers()), payload, length);
            if (response == null || !response.reached()) {
                if (response != null) {
                    response.close();
                }
                log.info("egress upstream failed host={}", destination.host());
                return EgressExchange.rejected(EgressReasons.UPSTREAM_FAILED);
            }
            return EgressExchange.forwarded(response);
        } catch (RuntimeException ex) {
            if (response != null) {
                response.close();
            }
            log.info("egress upstream failed host={} kind={}", destination.host(), ex.getClass().getSimpleName());
            return EgressExchange.rejected(EgressReasons.UPSTREAM_FAILED);
        }
    }

    /**
     * 判断这次获准的请求要不要带正文。GET 和 HEAD 不带；长度为 0 也不带。
     *
     * @param method 已经规范成大写的方法
     * @param contentLength 调用方声明的长度
     * @return 不向上游写正文时为真
     */
    private static boolean noBody(String method, long contentLength) {
        return "GET".equals(method) || "HEAD".equals(method) || contentLength == 0;
    }
}
