package dev.jasagent.sidecar;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 判断 {@code /v1/forward} 要拨的上游是不是不受信任。
 * 只看主机字面量和这一次解析出的地址，不另列云元数据主机名。
 * 集群服务名写死在这里，不读 agent 进程的配置，也不在运行时去读其它模块。
 * 这条规则不用于 sidecar 自己访问 agentpass。
 */
final class UntrustedDestinations {
    /**
     * 不应经 {@code /v1/forward} 拨到的集群服务名。只认完整主机，调用前会收成小写。
     */
    private static final Set<String> CLUSTER_NAMES = Set.of(
            "jasagent-mysql",
            "jasagent-redis",
            "jasagent-gateway",
            "jasagent-nacos",
            "nacos",
            "jasagent-agentpass",
            "jasagent-web",
            "jasagent-rag",
            "jasagent-sidecar",
            "jasagent-otel-collector",
            "jasagent-prometheus",
            "jasagent-grafana");
    /**
     * 集群域名后缀。主机以此结尾时和写死的服务名一样拒绝。比较前已经是小写。
     */
    private static final String SVC_SUFFIX = ".svc";
    /**
     * 集群域名的另一后缀。{@code .svc.cluster.local} 同时命中这一条和 {@link #SVC_SUFFIX}。
     */
    private static final String CLUSTER_LOCAL_SUFFIX = ".cluster.local";

    /**
     * 禁止实例化。检查只通过 {@link #check(String, NameResolver)} 完成。
     */
    private UntrustedDestinations() {
    }

    /**
     * 检查主机字面量和解析出的每个地址。命中不受信任目的地、或解析失败时，不允许连接。
     * 全部通过时，返回的地址就是随后唯一可以连接的那些，调用方不得再解析一次。
     *
     * @param host 已经由 {@link Destination} 收下的主机，可以仍带大小写或方括号
     * @param resolver 这一次转发使用的解析器；为空或抛错都视为解析失败
     * @return 通过检查时带上全部地址；应拒绝时 {@link Checked#allowed()} 为假
     */
    static Checked check(String host, NameResolver resolver) {
        String name = normalize(host);
        if (name == null || cluster(name)) {
            return Checked.forbidden();
        }
        InetAddress literal = literal(name);
        if (literal != null && untrusted(literal)) {
            return Checked.forbidden();
        }
        List<InetAddress> resolved;
        try {
            if (resolver == null) {
                return Checked.forbidden();
            }
            resolved = resolver.resolve(name);
        } catch (IOException | RuntimeException ex) {
            return Checked.forbidden();
        }
        if (resolved == null || resolved.isEmpty()) {
            return Checked.forbidden();
        }
        for (InetAddress address : resolved) {
            if (untrusted(address)) {
                return Checked.forbidden();
            }
        }
        return Checked.allowed(resolved);
    }

    /**
     * 判断一个已经解析出的地址是否不受信任。IPv4 映射的 IPv6 先取出嵌入的 IPv4 再归类，
     * 不因为对象本身是 IPv6 就放过。{@code null} 视为不受信任。
     *
     * @param address 解析器或字面量解析得到的地址
     * @return 回环、未指定、链路本地、RFC1918、CGNAT、ULA 或组播时为真
     */
    static boolean untrusted(InetAddress address) {
        if (address == null) {
            return true;
        }
        InetAddress ip = unwrapMapped(address);
        if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress() || ip.isMulticastAddress()) {
            return true;
        }
        byte[] raw = ip.getAddress();
        if (raw.length == 4) {
            return rfc1918(raw) || cgnat(raw);
        }
        if (raw.length == 16) {
            return ula(raw);
        }
        return true;
    }

    /**
     * 判断主机是不是 JDK 会当成地址字面量的写法，包括缩短的点分、纯十进制和 IPv6。
     * 普通域名返回假，避免这里为了识别字面量去查 DNS。
     *
     * @param host 小写主机
     * @return 可以不查 DNS 就交给 {@link InetAddress#getAllByName(String)} 时为真
     */
    static boolean literalForm(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        boolean ipv6 = false;
        boolean dot = false;
        boolean digit = true;
        for (int i = 0; i < host.length(); i++) {
            char ch = host.charAt(i);
            if (ch == ':') {
                ipv6 = true;
                digit = false;
                continue;
            }
            if (ch == '.') {
                dot = true;
                digit = false;
                continue;
            }
            if (ch == 'x') {
                digit = false;
                continue;
            }
            if (ch >= '0' && ch <= '9') {
                continue;
            }
            if (ch >= 'a' && ch <= 'f') {
                digit = false;
                continue;
            }
            return false;
        }
        if (ipv6 || digit) {
            return true;
        }
        if (!dot) {
            return false;
        }
        String[] parts = host.split("\\.", -1);
        if (parts.length < 1 || parts.length > 4) {
            return false;
        }
        for (String part : parts) {
            if (!decimalOrHex(part)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 收成用来比较的主机。去掉空白、方括号和末尾的点，并转成小写。空主机返回空。
     *
     * @param host 调用方给出的主机
     * @return 规范化主机；空白时为空
     */
    private static String normalize(String host) {
        if (host == null) {
            return null;
        }
        String name = host.trim().toLowerCase(Locale.ROOT);
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.startsWith("[") && name.endsWith("]") && name.length() > 2) {
            name = name.substring(1, name.length() - 1);
        }
        return name.isEmpty() ? null : name;
    }

    /**
     * 判断主机是不是写死的集群服务名，或带集群域名后缀。
     *
     * @param host 已经规范化的小写主机
     * @return 应直接拒绝、不必再解析时为真
     */
    private static boolean cluster(String host) {
        return CLUSTER_NAMES.contains(host) || host.endsWith(SVC_SUFFIX) || host.endsWith(CLUSTER_LOCAL_SUFFIX);
    }

    /**
     * 把地址字面量收成 {@link InetAddress}。普通域名返回空，不在这里查 DNS。
     * 字面量解析失败也返回空，交给后面的解析器；解析器再失败就整次拒绝。
     *
     * @param host 规范化主机
     * @return 字面量对应的地址；不是字面量或 JDK 不认时为空
     */
    private static InetAddress literal(String host) {
        if (!literalForm(host)) {
            return null;
        }
        try {
            InetAddress[] found = InetAddress.getAllByName(host);
            if (found == null || found.length == 0) {
                return null;
            }
            for (InetAddress address : found) {
                if (untrusted(address)) {
                    return address;
                }
            }
            return found[0];
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    /**
     * 点分里的一段是不是十进制或 {@code 0x} 十六进制。空段不是。
     *
     * @param part 用点分开的一段
     * @return 可以交给 JDK 当字面量解析时为真
     */
    private static boolean decimalOrHex(String part) {
        if (part == null || part.isEmpty()) {
            return false;
        }
        if (part.startsWith("0x")) {
            if (part.length() == 2) {
                return false;
            }
            for (int i = 2; i < part.length(); i++) {
                char ch = part.charAt(i);
                boolean hex = (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f');
                if (!hex) {
                    return false;
                }
            }
            return true;
        }
        for (int i = 0; i < part.length(); i++) {
            char ch = part.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 把 IPv4 映射的 IPv6 收成嵌入的 IPv4。其它地址原样返回。
     * JDK 有时会把映射地址留在 {@link java.net.Inet6Address} 上，而且不再标成回环或站点本地，
     * 所以不能只靠映射前的那组判断。
     *
     * @param address 原始地址
     * @return 嵌入的 IPv4，或原来的地址
     */
    private static InetAddress unwrapMapped(InetAddress address) {
        byte[] raw = address.getAddress();
        if (raw.length != 16) {
            return address;
        }
        for (int i = 0; i < 10; i++) {
            if (raw[i] != 0) {
                return address;
            }
        }
        if ((raw[10] & 0xff) != 0xff || (raw[11] & 0xff) != 0xff) {
            return address;
        }
        try {
            return InetAddress.getByAddress(new byte[] {raw[12], raw[13], raw[14], raw[15]});
        } catch (UnknownHostException ex) {
            return address;
        }
    }

    /**
     * 判断 IPv4 是不是 RFC1918 私网。10/8、172.16/12、192.168/16。
     *
     * @param raw 四字节的 IPv4
     * @return 落在这三段里时为真
     */
    private static boolean rfc1918(byte[] raw) {
        int first = raw[0] & 0xff;
        int second = raw[1] & 0xff;
        if (first == 10) {
            return true;
        }
        if (first == 172 && second >= 16 && second <= 31) {
            return true;
        }
        return first == 192 && second == 168;
    }

    /**
     * 判断 IPv4 是不是运营商级 NAT {@code 100.64.0.0/10}。
     *
     * @param raw 四字节的 IPv4
     * @return 落在 100.64.0.0 到 100.127.255.255 时为真
     */
    private static boolean cgnat(byte[] raw) {
        int first = raw[0] & 0xff;
        int second = raw[1] & 0xff;
        return first == 100 && second >= 64 && second <= 127;
    }

    /**
     * 判断 IPv6 是不是唯一本地地址 {@code fc00::/7}。
     *
     * @param raw 十六字节的 IPv6
     * @return 首字节是 {@code fc} 或 {@code fd} 时为真
     */
    private static boolean ula(byte[] raw) {
        int first = raw[0] & 0xff;
        return first == 0xfc || first == 0xfd;
    }

    /**
     * 一次目的地检查的结果。通过时 {@link #addresses()} 是可以连接的全部地址；拒绝时列表为空。
     */
    static final class Checked {
        private final List<InetAddress> addresses;

        /**
         * 保存已经复制的地址列表。空列表表示拒绝。
         *
         * @param addresses 通过检查的地址；拒绝时为空列表
         */
        private Checked(List<InetAddress> addresses) {
            this.addresses = addresses;
        }

        /**
         * 构造拒绝结果。调用方不得拨号。
         *
         * @return 不允许连接的结果
         */
        static Checked forbidden() {
            return new Checked(List.of());
        }

        /**
         * 构造通过结果。列表会被复制，避免解析器事后改掉已经检查过的地址。
         *
         * @param addresses 全部通过检查的地址，不能为空
         * @return 可以按这些地址连接的结果
         */
        static Checked allowed(List<InetAddress> addresses) {
            return new Checked(List.copyOf(addresses));
        }

        /**
         * 这次目的地是否可以连接。
         *
         * @return 至少有一个已通过检查的地址时为真
         */
        boolean allowed() {
            return !addresses.isEmpty();
        }

        /**
         * 返回可以连接的地址。拒绝时为空列表。
         *
         * @return 不可变列表
         */
        List<InetAddress> addresses() {
            return addresses;
        }
    }
}
