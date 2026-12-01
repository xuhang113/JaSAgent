package dev.jasagent.sidecar;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * 一次出站要访问的绝对地址。规范形式会拿去和通行证上的目标做完全一致的比较，也会拿去真正拨号。
 * 用户信息会被拒绝，避免 {@code https://api.deepseek.com@evil.example} 这种写法混过主机判断。
 * 明文 {@code http} 仍能解析，好让拨号前检查把它收成 {@code forbidden-target}，而不是 {@code bad-target}。
 * 免证要同时看方案和端口，不能只留下主机。
 */
public final class Destination {
    /**
     * HTTPS 的默认端口。免证只认这个端口，显式写出 {@code :443} 也算。
     */
    public static final int HTTPS_PORT = 443;
    /**
     * HTTP 的默认端口。只用于把省略的端口收进规范地址，明文 http 不会因此免证。
     */
    public static final int HTTP_PORT = 80;

    private final String canonical;
    private final String host;
    private final String scheme;
    private final int port;

    /**
     * 保存规范地址、主机、方案和实际端口。只由 {@link #parse(String)} 构造。
     *
     * @param canonical 发给 agentpass 和上游的绝对地址，不含片段和用户信息
     * @param host 小写主机，不含端口
     * @param scheme 小写方案，只有 {@code http} 或 {@code https}
     * @param port 实际端口；省略时 https 是 {@link #HTTPS_PORT}，http 是 {@link #HTTP_PORT}
     */
    private Destination(String canonical, String host, String scheme, int port) {
        this.canonical = canonical;
        this.host = host;
        this.scheme = scheme;
        this.port = port;
    }

    /**
     * 解析调用方给出的绝对地址。只接受 http 和 https；其它方案、格式错误和用户信息都返回空，
     * 调用方据此回 {@code bad-target}。明文 http 在这里仍算合法地址，随后由拨号前检查拒绝。
     * 默认端口会从规范形式里去掉，显式写出的 443 和 80 也去掉，片段丢掉，查询保留。
     * 因此证必须按这个规范形式签发；多一个查询参数就是另一个目标。
     * Java 不把少于四段的点分地址放进 {@link URI#getHost()}，例如 {@code 127.1}。这种地址仍要收下，
     * 交给目的地检查，不能在这里收成空。
     *
     * @param raw {@code X-Jasagent-Url} 的原文
     * @return 可以交给拨号前检查的目的地；地址不合法时为空
     */
    public static Destination parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty() || hasBreak(text)) {
            return null;
        }
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException ex) {
            return null;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return null;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
            return null;
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) {
            return null;
        }
        String hostRaw = uri.getHost();
        int port = uri.getPort();
        if (hostRaw == null) {
            HostAndPort recovered = recoverNumericHost(uri.getAuthority());
            if (recovered == null) {
                return null;
            }
            hostRaw = recovered.host();
            port = recovered.port();
        }
        String host = HostNames.canonical(hostRaw);
        if (host == null) {
            return null;
        }
        int effectivePort = port;
        if (effectivePort < 0) {
            effectivePort = "https".equals(lowerScheme) ? HTTPS_PORT : HTTP_PORT;
        }
        boolean defaultPort = port < 0
                || ("https".equals(lowerScheme) && port == HTTPS_PORT)
                || ("http".equals(lowerScheme) && port == HTTP_PORT);
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }
        if (path.indexOf('\\') >= 0) {
            return null;
        }
        String query = uri.getRawQuery();
        StringBuilder canonical = new StringBuilder();
        canonical.append(lowerScheme).append("://");
        if (host.indexOf(':') >= 0) {
            canonical.append('[').append(host).append(']');
        } else {
            canonical.append(host);
        }
        if (!defaultPort) {
            canonical.append(':').append(port);
        }
        canonical.append(path);
        if (query != null && !query.isEmpty()) {
            canonical.append('?').append(query);
        }
        return new Destination(canonical.toString(), host, lowerScheme, effectivePort);
    }

    /**
     * 收回 {@link URI#getHost()} 认不出的主机。只处理没有用户信息和方括号的权限段。
     * 唯一的冒号必须是数字端口；其它写法仍然不是可用地址。
     *
     * @param authority URI 的权限段，可以是空
     * @return 主机和端口；不能用时为空
     */
    private static HostAndPort recoverNumericHost(String authority) {
        if (authority == null || authority.isEmpty() || authority.indexOf('@') >= 0
                || authority.indexOf('[') >= 0 || authority.indexOf(']') >= 0) {
            return null;
        }
        String host = authority;
        int port = -1;
        int colon = authority.lastIndexOf(':');
        if (colon >= 0) {
            if (authority.indexOf(':') != colon) {
                return null;
            }
            String portText = authority.substring(colon + 1);
            if (portText.isEmpty() || !portText.chars().allMatch(Character::isDigit)) {
                return null;
            }
            try {
                port = Integer.parseInt(portText);
            } catch (NumberFormatException ex) {
                return null;
            }
            if (port > 65535) {
                return null;
            }
            host = authority.substring(0, colon);
        }
        if (host.isEmpty()) {
            return null;
        }
        return new HostAndPort(host, port);
    }

    /**
     * {@link URI#getHost()} 认不出时收回来的主机和端口。
     *
     * @param host 还没规范化的主机
     * @param port 没有写端口时为 -1
     */
    private record HostAndPort(String host, int port) {
    }

    /**
     * 判断原文里有没有空白、换行或空字符。这些字符不能出现在将要转发的绝对地址里。
     *
     * @param text 已经去掉两端空白的原文
     * @return 含有会切断地址的字符时为真
     */
    private static boolean hasBreak(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || ch == '\\' || ch == '\0') {
                return true;
            }
        }
        return false;
    }

    /**
     * 返回拿去核销和拨号的规范地址。
     *
     * @return 绝对地址，主机是小写，默认端口已去掉
     */
    public String canonical() {
        return canonical;
    }

    /**
     * 返回用来对照放行名单的主机。免证不能只比这个主机。
     *
     * @return 小写主机，不含端口和用户信息
     */
    public String host() {
        return host;
    }

    /**
     * 返回方案。已经是小写，只有 {@code http} 或 {@code https}。
     *
     * @return 目的地址的方案
     */
    public String scheme() {
        return scheme;
    }

    /**
     * 返回实际端口。没写端口时 https 是 {@link #HTTPS_PORT}，http 是 {@link #HTTP_PORT}。
     * 显式写出的 443 也返回 {@link #HTTPS_PORT}。
     *
     * @return 1 到 65535 的端口
     */
    public int port() {
        return port;
    }

    /**
     * 判断这是不是免证所要求的形态：方案是 https，端口是默认的 {@link #HTTPS_PORT}。
     * 没写端口和显式写出 {@code :443} 都算。明文 http 和其它端口都不是。
     *
     * @return 可以再按主机判断免证时为真
     */
    public boolean httpsOnDefaultPort() {
        return "https".equals(scheme) && port == HTTPS_PORT;
    }
}
