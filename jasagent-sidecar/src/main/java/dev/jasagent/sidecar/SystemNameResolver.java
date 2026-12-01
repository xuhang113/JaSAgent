package dev.jasagent.sidecar;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

/**
 * 用 JDK 的系统解析器把主机收成地址。只服务于 {@code /v1/forward} 的目的地检查。
 * 不读 agent 进程的数据库、缓存或注册中心配置，也不读取其它模块在运行时的配置。
 * 每次都重新解析，不把上一回的地址留到下一次请求。
 */
public final class SystemNameResolver implements NameResolver {
    /**
     * 进程内共用的系统解析器。没有可变状态，可以同时给多次转发使用。
     */
    static final SystemNameResolver INSTANCE = new SystemNameResolver();

    /**
     * 禁止外部构造。调用方使用 {@link #INSTANCE}。
     */
    private SystemNameResolver() {
    }

    /**
     * 按系统规则解析主机。纯数字、缩短写法和 IPv4 映射字面量会按 JDK 的地址规则收成地址，
     * 这样 {@code 127.1}、{@code 2130706433} 这类写法也会进入后面的网段检查。
     * 失败时抛出的消息不往外记，消息里可能带有主机名。
     *
     * @param host 小写主机，不含端口
     * @return 解析到的全部地址
     * @throws IOException 没有解析到地址时抛出
     */
    @Override
    public List<InetAddress> resolve(String host) throws IOException {
        if (host == null || host.isBlank()) {
            throw new UnknownHostException("empty host");
        }
        InetAddress[] found = InetAddress.getAllByName(host);
        if (found == null || found.length == 0) {
            throw new UnknownHostException("no address");
        }
        return List.copyOf(Arrays.asList(found));
    }
}
