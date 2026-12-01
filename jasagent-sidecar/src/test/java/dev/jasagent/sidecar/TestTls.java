package dev.jasagent.sidecar;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;

/**
 * 测试用的临时 TLS 材料。证书只在本进程里信任，不写入仓库，口令用完就清掉。
 * 服务端和客户端共用这一张证书，主机名校验仍然由调用方打开。
 */
final class TestTls implements AutoCloseable {
    private final SSLContext serverSsl;
    private final SSLContext clientSsl;
    private final char[] password;
    private final Path directory;

    /**
     * 记住两套上下文和待删除的临时目录。
     *
     * @param serverSsl 服务端上下文
     * @param clientSsl 只信任这张证书的客户端上下文
     * @param password 库口令，关闭时清掉
     * @param directory 临时目录
     */
    private TestTls(SSLContext serverSsl, SSLContext clientSsl, char[] password, Path directory) {
        this.serverSsl = serverSsl;
        this.clientSsl = clientSsl;
        this.password = password;
        this.directory = directory;
    }

    /**
     * 为文档地址生成只含 IP 的证书，并确认 {@link Destination#HTTPS_PORT} 能绑定。
     * 不把这个地址写进免证名单。
     *
     * @return 还没监听的材料
     * @throws Exception 生成证书或放开端口失败时抛出
     */
    static TestTls standInIp() throws Exception {
        StandInAddresses.ensureHttpsPort();
        return create("ip:" + StandInAddresses.HOST, "CN=" + StandInAddresses.HOST);
    }

    /**
     * 为给定域名生成证书。调用方自己决定这个名字在不在免证名单里。
     *
     * @param name 证书里的 DNS 名
     * @return 还没监听的材料
     * @throws Exception 生成证书失败时抛出
     */
    static TestTls dns(String name) throws Exception {
        StandInAddresses.ensure();
        return create("dns:" + name, "CN=" + name);
    }

    /**
     * 返回服务端上下文，给已经绑好的套接字或 {@link #listen(String, int)} 使用。
     *
     * @return 含私钥的上下文
     */
    SSLContext serverSsl() {
        return serverSsl;
    }

    /**
     * 返回客户端上下文。只信任本次生成的证书。
     *
     * @return 不含私钥的上下文
     */
    SSLContext clientSsl() {
        return clientSsl;
    }

    /**
     * 在给定地址上准备一个 HTTPS 服务器。尚未启动，也还没有路径。
     *
     * @param host 绑定地址
     * @param port 端口
     * @return 尚未启动的服务器
     * @throws IOException 绑不上时抛出
     */
    HttpsServer listen(String host, int port) throws IOException {
        HttpsServer server = HttpsServer.create(new InetSocketAddress(host, port), 0);
        SSLContext ssl = serverSsl;
        server.setHttpsConfigurator(new HttpsConfigurator(ssl) {
            /**
             * 把服务端参数装上。不要求客户端证书。
             *
             * @param params 这一次握手的参数
             */
            @Override
            public void configure(HttpsParameters params) {
                SSLParameters parameters = ssl.getDefaultSSLParameters();
                parameters.setNeedClientAuth(false);
                params.setNeedClientAuth(false);
                params.setSSLParameters(parameters);
            }
        });
        return server;
    }

    /**
     * 清掉口令并删除临时证书。重复调用没有额外作用。
     */
    @Override
    public void close() {
        Arrays.fill(password, '\0');
        deleteTree(directory);
    }

    /**
     * 用 keytool 生成一张只活在临时目录里的证书，并分成服务端和客户端上下文。
     *
     * @param san {@code dns:} 或 {@code ip:} 开头的主体备用名
     * @param dname 证书主题
     * @return 可用的材料
     * @throws Exception 命令或装载失败时抛出
     */
    private static TestTls create(String san, String dname) throws Exception {
        Path directory = Files.createTempDirectory("jasagent-sidecar-tls");
        char[] password = UUID.randomUUID().toString().toCharArray();
        try {
            Path store = directory.resolve("server.p12");
            String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
            Process process = new ProcessBuilder(
                    keytool, "-genkeypair", "-alias", "standin", "-keyalg", "RSA", "-keysize", "2048",
                    "-storetype", "PKCS12", "-keystore", store.toString(),
                    "-storepass", new String(password), "-keypass", new String(password),
                    "-dname", dname, "-ext", "SAN=" + san, "-validity", "1")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            if (process.waitFor() != 0) {
                throw new IllegalStateException("keytool failed");
            }
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(store)) {
                keys.load(in, password);
            }
            KeyManagerFactory keysFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keysFactory.init(keys, password);
            TrustManagerFactory trustFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustFactory.init(keys);
            SSLContext serverSsl = SSLContext.getInstance("TLS");
            serverSsl.init(keysFactory.getKeyManagers(), null, null);
            SSLContext clientSsl = SSLContext.getInstance("TLS");
            clientSsl.init(null, trustFactory.getTrustManagers(), null);
            return new TestTls(serverSsl, clientSsl, password, directory);
        } catch (Exception ex) {
            Arrays.fill(password, '\0');
            deleteTree(directory);
            throw ex;
        }
    }

    /**
     * 删掉临时目录。失败时静默，避免把路径写进断言。
     *
     * @param directory 临时目录，可以是空
     */
    private static void deleteTree(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try (var walk = Files.walk(directory)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ex) {
                    // 临时文件删不掉不影响断言。
                }
            });
        } catch (IOException ex) {
            // 目录打不开时同样忽略。
        }
    }
}
