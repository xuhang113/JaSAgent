package dev.jasagent.sidecar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;

/**
 * 把已经获准的请求送到上游。只连接调用方给的、并且已经通过目的地检查的地址，
 * 不再按 URI 重新解析，因此一次解析里混进的禁止地址不会被连上。
 * 不跟随重定向，请求体和响应体都按块传递，不把整段收进内存。
 * 等待连接和响应头发生在虚拟线程的套接字读取上，不进入会钉住载体的 {@code synchronized}。
 * 日志只记异常类型。
 */
public final class JdkUpstreamClient implements UpstreamClient, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(JdkUpstreamClient.class);
    private final int timeoutMillis;
    private final SSLContext ssl;
    private volatile boolean closed;

    /**
     * 建立客户端。此时不拨号，TLS 用 JVM 默认的信任材料。
     *
     * @param timeoutMillis 连接和等待响应头的超时毫秒数；正文按流继续读，不再受这个超时限制
     */
    public JdkUpstreamClient(long timeoutMillis) {
        this(timeoutMillis, defaultSsl());
    }

    /**
     * 建立客户端，并使用调用方给的 TLS 上下文。测试可以换成只信任临时证书的上下文。
     *
     * @param timeoutMillis 连接和等待响应头的超时毫秒数
     * @param ssl HTTPS 使用的上下文；为空时 HTTPS 请求会失败，明文请求不受影响
     */
    JdkUpstreamClient(long timeoutMillis, SSLContext ssl) {
        this.timeoutMillis = (int) Math.min(Integer.MAX_VALUE, Math.max(1, timeoutMillis));
        this.ssl = ssl;
    }

    /**
     * 按给定地址顺序尝试连接，成功一个就返回。不受信任的地址直接跳过，不拨号。
     * 全部失败时返回未到达，不附带异常原文。
     *
     * @param method 大写的 HTTP 方法
     * @param uri 规范绝对地址，只用来写 Host、路径和做 TLS 主机校验
     * @param addresses 已经查过并且允许连接的地址；为空时不拨号
     * @param headers 已过滤的请求头
     * @param body 原始正文流，可以是空
     * @param contentLength 正数是已知长度，0 表示没有正文，负数表示长度未知
     * @return 上游响应；失败时未到达。调用方负责关闭
     */
    @Override
    public UpstreamResponse exchange(String method, URI uri, List<InetAddress> addresses, Map<String, List<String>> headers,
                                     InputStream body, long contentLength) {
        if (closed || method == null || method.isBlank() || uri == null || addresses == null || addresses.isEmpty()) {
            return UpstreamResponse.failed();
        }
        String failure = "IOException";
        boolean tried = false;
        for (InetAddress address : addresses) {
            if (UntrustedDestinations.untrusted(address)) {
                continue;
            }
            tried = true;
            try {
                return UpstreamWire.open(method, uri, address, headers, body, contentLength, timeoutMillis, ssl);
            } catch (Exception ex) {
                failure = ex.getClass().getSimpleName();
            }
        }
        log.info("upstream failed kind={}", tried ? failure : "ForbiddenAddress");
        return UpstreamResponse.failed();
    }

    /**
     * 拒绝之后的新请求。已经交出去的响应流仍由调用方关闭，这里不再拨号。
     */
    @Override
    public void close() {
        closed = true;
    }

    /**
     * 取 JVM 默认的 TLS 上下文。取不到时返回空，明文上游仍可使用。
     *
     * @return 默认上下文；初始化失败时为空
     */
    private static SSLContext defaultSsl() {
        try {
            return SSLContext.getDefault();
        } catch (GeneralSecurityException ex) {
            return null;
        }
    }
}
