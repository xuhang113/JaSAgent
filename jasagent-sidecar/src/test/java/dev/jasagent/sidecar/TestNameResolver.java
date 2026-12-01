package dev.jasagent.sidecar;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 测试用的主机解析器。字面量交给 JDK，普通域名默认收成文档地址，不访问系统 DNS。
 * 预先写好的结果优先，用来构造一次解析里同时有允许地址和禁止地址的情况。
 */
final class TestNameResolver implements NameResolver {
    /**
     * 预先写好的结果。键是规范化后的主机。
     */
    private final Map<String, List<InetAddress>> scripted;

    /**
     * 记住预先写好的结果。
     *
     * @param scripted 主机到地址的映射，可以是空
     */
    private TestNameResolver(Map<String, List<InetAddress>> scripted) {
        this.scripted = scripted;
    }

    /**
     * 构造不查 DNS 的默认解析器。普通域名都落到 {@code 203.0.113.10}。
     *
     * @return 没有预先结果的解析器
     */
    static TestNameResolver defaults() {
        return new TestNameResolver(Map.of());
    }

    /**
     * 按给定主机返回地址。没有命中预先结果时，字面量用 JDK 解析，其余用文档地址。
     *
     * @param host 小写主机
     * @return 这次要交给目的地检查的地址
     * @throws IOException 预先结果要求失败，或字面量无法解析时抛出
     */
    @Override
    public List<InetAddress> resolve(String host) throws IOException {
        if (host == null || host.isBlank()) {
            throw new UnknownHostException("empty host");
        }
        if (scripted.containsKey(host)) {
            List<InetAddress> found = scripted.get(host);
            if (found == null || found.isEmpty()) {
                throw new UnknownHostException("no address");
            }
            return List.copyOf(found);
        }
        if ("localhost".equals(host)) {
            return List.of(InetAddress.getByName("127.0.0.1"), InetAddress.getByName("::1"));
        }
        if (UntrustedDestinations.literalForm(host)) {
            return List.copyOf(Arrays.asList(InetAddress.getAllByName(host)));
        }
        return List.of(InetAddress.getByName("203.0.113.10"));
    }
}
