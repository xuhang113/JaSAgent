package dev.jasagent.sidecar;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;

/**
 * 把主机名收成地址列表。{@code /v1/forward} 在拨号前用它看每一个地址，
 * 之后只连接这里返回并且通过检查的地址，不再按 URI 重新解析。
 * 实现不得把查询结果写进日志，名字本身可能是调用方给的主机。
 */
public interface NameResolver {
    /**
     * 解析一个主机。字面量地址应原样返回，不要改写成另一段网段。
     * 解析不到时抛出，调用方会拒绝这次转发并且不拨号。
     *
     * @param host 已经收成小写、去掉方括号和末尾点的主机
     * @return 这次解析得到的全部地址，不为空
     * @throws IOException 解析失败，包括名字不存在
     */
    List<InetAddress> resolve(String host) throws IOException;
}
