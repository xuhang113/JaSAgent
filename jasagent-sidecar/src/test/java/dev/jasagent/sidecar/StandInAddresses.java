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
     * 试着绑定一个临时端口，用来判断地址是否已经在本机。
     *
     * @return 能绑定为真
     */
    private static boolean canBind() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(HOST, 0));
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
