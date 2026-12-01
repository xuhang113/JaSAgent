package dev.jasagent.sidecar;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

/**
 * 测试用的公网文档地址。它不是回环、链路本地、RFC1918 或 CGNAT，可以放进免证名单。
 * 本机没有这个地址时，在回环别名上加上，测试结束不摘掉，避免并行用例互相拆地址。
 */
final class StandInAddresses {
    /**
     * TEST-NET-1 里的一个地址。只给测试绑定，不写进生产名单。
     */
    static final String HOST = "192.0.2.10";
    /**
     * 串行配置本机别名，避免多个用例同时执行 ifconfig。
     */
    private static final Object LOCK = new Object();

    /**
     * 禁止实例化。地址只通过 {@link #ensure()} 准备。
     */
    private StandInAddresses() {
    }

    /**
     * 确认本进程能绑定 {@link #HOST}。已经能绑定就直接返回。
     *
     * @throws IOException 配置之后仍然绑不上时抛出
     * @throws InterruptedException 等待配置命令时被中断
     */
    static void ensure() throws IOException, InterruptedException {
        synchronized (LOCK) {
            if (canBind()) {
                return;
            }
            Process process = new ProcessBuilder(
                    "sudo", "-n", "ifconfig", "lo:0", HOST, "netmask", "255.255.255.255", "up")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            int code = process.waitFor();
            if (code != 0 || !canBind()) {
                throw new IOException("stand-in address unavailable");
            }
        }
    }

    /**
     * 确认本进程能在 {@link #HOST} 上绑定 https 的默认端口。免证只认这个端口，
     * 不带证的真实转发要在这里接 https。端口仍留给特权进程时，把非特权起始端口降到这个值。
     *
     * @throws IOException 放开之后仍然绑不上时抛出
     * @throws InterruptedException 等待配置命令时被中断
     */
    static void ensureHttpsPort() throws IOException, InterruptedException {
        synchronized (LOCK) {
            ensure();
            if (canBind(Destination.HTTPS_PORT)) {
                return;
            }
            Process process = new ProcessBuilder(
                    "sudo", "-n", "sysctl", "-w",
                    "net.ipv4.ip_unprivileged_port_start=" + Destination.HTTPS_PORT)
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            int code = process.waitFor();
            if (code != 0 || !canBind(Destination.HTTPS_PORT)) {
                throw new IOException("https default port unavailable");
            }
        }
    }

    /**
     * 试着绑定一个临时端口，用来判断地址是否已经在本机。
     *
     * @return 能绑定为真
     */
    private static boolean canBind() {
        return canBind(0);
    }

    /**
     * 试着绑定指定端口，用来判断这个地址和端口是否已经能用。绑定成功后立刻放开。
     *
     * @param port 要试的端口，0 表示任意空闲端口
     * @return 能绑定为真
     */
    private static boolean canBind(int port) {
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(HOST, port));
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
