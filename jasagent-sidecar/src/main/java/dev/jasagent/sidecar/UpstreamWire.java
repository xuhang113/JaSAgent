package dev.jasagent.sidecar;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按已经查过的一个地址发送 HTTP/1.1。连接用这个地址的 {@link InetSocketAddress}，
 * 不再按 URI 里的主机解析。请求和响应都按块读写，不把整段正文收进内存，也不跟随重定向。
 * 读响应体时不进入 {@code synchronized}，虚拟线程等待下一块时可以卸下载体。
 */
final class UpstreamWire {
    /**
     * 响应头块的上限。超过就放弃这次上游，避免把很大的头收进内存。
     */
    private static final int HEADER_LIMIT = 65536;
    /**
     * 单行的上限。状态行、头和分块长度都用这一限制。
     */
    private static final int LINE_LIMIT = 8192;
    /**
     * 写出请求正文时每次从调用方读取的块大小。只保留这一块。
     */
    private static final int CHUNK = 8192;
    /**
     * HTTP 行尾。头和分块长度都用这两个字节，不把单个换行当成安全的值。
     */
    private static final byte[] CRLF = new byte[] {'\r', '\n'};

    /**
     * 禁止实例化。一次交换通过 {@link #open} 完成。
     */
    private UpstreamWire() {
    }

    /**
     * 连到给定地址并读到响应头。正文流留给调用方按块读，关闭流时放开套接字。
     * 失败时套接字已经关掉，异常消息不含地址和正文。
     *
     * @param method 大写或调用方给出的方法
     * @param uri 规范绝对地址，主机用于 Host 和 TLS 校验，不用于选路
     * @param address 已经通过检查的连接地址
     * @param headers 已过滤的请求头
     * @param body 请求正文，没有正文时为空
     * @param contentLength 正数是已知长度，0 表示没有正文，负数表示按块发送
     * @param timeoutMillis 连接和响应头的超时；读到头之后正文不再受这个超时限制
     * @param ssl HTTPS 使用的上下文；明文请求可以是空
     * @return 已到达的上游响应，头仍是原始头，由调用方再过滤
     * @throws IOException 连接、写出或读头失败时抛出
     */
    static UpstreamResponse open(String method, URI uri, InetAddress address, Map<String, List<String>> headers,
                                 InputStream body, long contentLength, int timeoutMillis, SSLContext ssl) throws IOException {
        boolean https = https(uri);
        int port = port(uri, https);
        Socket socket = new Socket();
        boolean handed = false;
        try {
            socket.connect(new InetSocketAddress(address, port), timeoutMillis);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(timeoutMillis);
            if (https) {
                socket = tls(socket, bareHost(uri), port, ssl);
            }
            OutputStream out = socket.getOutputStream();
            writeRequest(out, method, uri, headers, body, contentLength, port);
            WireBuffer wire = new WireBuffer(socket.getInputStream());
            Parsed parsed = readHead(wire);
            socket.setSoTimeout(0);
            InputStream responseBody = responseBody(wire, socket, method, parsed.status, parsed.headers);
            handed = true;
            return UpstreamResponse.reached(parsed.status, contentType(parsed.headers), parsed.headers, responseBody);
        } finally {
            if (!handed) {
                closeQuietly(socket);
            }
        }
    }

    /**
     * 判断这是不是 HTTPS。其它方案由调用方在拨号前拒绝，这里只区分明文和 TLS。
     *
     * @param uri 绝对地址
     * @return 方案为 https 时为真
     * @throws IOException 没有方案时抛出
     */
    private static boolean https(URI uri) throws IOException {
        String scheme = uri.getScheme();
        if (scheme == null) {
            throw new IOException("upstream target invalid");
        }
        if ("https".equalsIgnoreCase(scheme)) {
            return true;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            return false;
        }
        throw new IOException("upstream target invalid");
    }

    /**
     * 取出连接端口。URI 没写端口时，https 用 443，http 用 80。
     *
     * @param uri 绝对地址
     * @param https 是否 TLS
     * @return 实际连接的端口
     */
    private static int port(URI uri, boolean https) {
        int port = uri.getPort();
        if (port < 0) {
            return https ? 443 : 80;
        }
        return port;
    }

    /**
     * 在已经连上的套接字上做 TLS。校验证书用的是 URI 里的主机名，不是连接地址，
     * 这样钉住地址之后仍然能校验原来的名字。地址字面量不发送 SNI。
     *
     * @param plain 已经连到检查过的地址的套接字
     * @param host 不含方括号的主机名
     * @param port 连接端口
     * @param ssl 信任材料；为空时无法发起 TLS
     * @return 握手之后的 TLS 套接字
     * @throws IOException 没有上下文或握手失败时抛出
     */
    private static Socket tls(Socket plain, String host, int port, SSLContext ssl) throws IOException {
        if (ssl == null) {
            throw new IOException("upstream tls unavailable");
        }
        SSLSocket secured = (SSLSocket) ssl.getSocketFactory().createSocket(plain, host, port, true);
        try {
            SSLParameters params = secured.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            if (!UntrustedDestinations.literalForm(host)) {
                params.setServerNames(List.of(new SNIHostName(host)));
            }
            secured.setSSLParameters(params);
            secured.startHandshake();
            return secured;
        } catch (IOException ex) {
            closeQuietly(secured);
            throw new IOException("upstream tls failed");
        } catch (RuntimeException ex) {
            closeQuietly(secured);
            throw new IOException("upstream tls failed");
        }
    }

    /**
     * 取出 Host 头和 TLS 使用的主机，去掉 URI 可能带上的方括号。
     *
     * @param uri 绝对地址
     * @return 不含方括号的主机
     * @throws IOException 没有主机时抛出
     */
    private static String bareHost(URI uri) throws IOException {
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IOException("upstream target invalid");
        }
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    /**
     * 写出请求行、头和正文。HEAD 和空正文不写体。已知长度写 Content-Length，未知长度按块写。
     *
     * @param out 套接字输出
     * @param method 方法
     * @param uri 绝对地址
     * @param headers 请求头
     * @param body 正文流
     * @param contentLength 长度约定
     * @param port 实际端口，非默认端口会写进 Host
     * @throws IOException 写出失败或正文提前结束时抛出
     */
    private static void writeRequest(OutputStream out, String method, URI uri, Map<String, List<String>> headers,
                                     InputStream body, long contentLength, int port) throws IOException {
        if (method.indexOf('\r') >= 0 || method.indexOf('\n') >= 0 || method.indexOf(' ') >= 0) {
            throw new IOException("upstream method invalid");
        }
        StringBuilder head = new StringBuilder();
        head.append(method).append(' ').append(target(uri)).append(" HTTP/1.1\r\n");
        head.append("Host: ").append(hostHeader(uri, port)).append("\r\n");
        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                for (String value : entry.getValue()) {
                    if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                        continue;
                    }
                    head.append(entry.getKey()).append(": ").append(value).append("\r\n");
                }
            }
        }
        boolean writeBody = body != null && contentLength != 0 && !"HEAD".equalsIgnoreCase(method);
        if (writeBody && contentLength > 0) {
            head.append("Content-Length: ").append(contentLength).append("\r\n");
        } else if (writeBody) {
            head.append("Transfer-Encoding: chunked\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (!writeBody) {
            out.flush();
            return;
        }
        if (contentLength > 0) {
            writeLength(out, body, contentLength);
        } else {
            writeChunked(out, body);
        }
        out.flush();
    }

    /**
     * 请求目标和查询。路径为空时用根路径。
     *
     * @param uri 绝对地址
     * @return 请求行里的路径和查询
     */
    private static String target(URI uri) {
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }
        String query = uri.getRawQuery();
        if (query == null || query.isEmpty()) {
            return path;
        }
        return path + "?" + query;
    }

    /**
     * 组装 Host 头。IPv6 加方括号，非默认端口才附带端口。
     *
     * @param uri 绝对地址
     * @param port 实际端口
     * @return Host 头的值
     * @throws IOException 没有主机时抛出
     */
    private static String hostHeader(URI uri, int port) throws IOException {
        String bare = bareHost(uri);
        String host = bare.indexOf(':') >= 0 ? "[" + bare + "]" : bare;
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        boolean explicit = uri.getPort() >= 0;
        boolean defaultPort = !explicit || (https && port == 443) || (!https && port == 80);
        if (defaultPort) {
            return host;
        }
        return host + ":" + port;
    }

    /**
     * 按已知长度写出正文，不多读也不整段缓存。流提前结束则失败。
     *
     * @param out 套接字输出
     * @param body 调用方的正文
     * @param contentLength 要写的字节数
     * @throws IOException 写出失败或字节不够时抛出
     */
    private static void writeLength(OutputStream out, InputStream body, long contentLength) throws IOException {
        byte[] buf = new byte[CHUNK];
        long left = contentLength;
        while (left > 0) {
            int count = body.read(buf, 0, (int) Math.min(buf.length, left));
            if (count < 0) {
                throw new IOException("upstream request body ended");
            }
            if (count == 0) {
                continue;
            }
            out.write(buf, 0, count);
            left -= count;
        }
    }

    /**
     * 按块写出长度未知的正文。每块写出后就刷出，不先收完整段。
     *
     * @param out 套接字输出
     * @param body 调用方的正文
     * @throws IOException 写出失败时抛出
     */
    private static void writeChunked(OutputStream out, InputStream body) throws IOException {
        byte[] buf = new byte[CHUNK];
        int count;
        while ((count = body.read(buf)) >= 0) {
            if (count == 0) {
                continue;
            }
            out.write(Integer.toHexString(count).getBytes(StandardCharsets.ISO_8859_1));
            out.write(CRLF);
            out.write(buf, 0, count);
            out.write(CRLF);
            out.flush();
        }
        out.write(new byte[] {'0', '\r', '\n', '\r', '\n'});
    }

    /**
     * 读状态行和响应头。正文的第一批字节如果已经进了缓冲区，留给正文流。
     *
     * @param wire 套接字读缓冲
     * @return 状态码和原始头
     * @throws IOException 头不完整或超过上限时抛出
     */
    private static Parsed readHead(WireBuffer wire) throws IOException {
        int used = 0;
        String statusLine = wire.readLine(LINE_LIMIT);
        if (statusLine == null) {
            throw new IOException("upstream status invalid");
        }
        used += statusLine.length() + 2;
        int status = statusCode(statusLine);
        Map<String, List<String>> headers = new LinkedHashMap<>();
        String lastName = null;
        while (true) {
            String line = wire.readLine(LINE_LIMIT);
            if (line == null) {
                throw new IOException("upstream headers invalid");
            }
            used += line.length() + 2;
            if (used > HEADER_LIMIT) {
                throw new IOException("upstream headers too large");
            }
            if (line.isEmpty()) {
                break;
            }
            if (line.charAt(0) == ' ' || line.charAt(0) == '\t') {
                if (lastName != null) {
                    headers.remove(lastName);
                    lastName = null;
                }
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("upstream headers invalid");
            }
            String name = line.substring(0, colon);
            String value = trimOws(line.substring(colon + 1));
            headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
            lastName = name;
        }
        Map<String, List<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return new Parsed(status, Map.copyOf(frozen));
    }

    /**
     * 从状态行取出三位状态码。
     *
     * @param line 状态行，不含行尾
     * @return HTTP 状态码
     * @throws IOException 不是 HTTP 状态行时抛出
     */
    private static int statusCode(String line) throws IOException {
        if (!line.startsWith("HTTP/")) {
            throw new IOException("upstream status invalid");
        }
        int first = line.indexOf(' ');
        if (first < 0 || first + 1 >= line.length()) {
            throw new IOException("upstream status invalid");
        }
        int second = line.indexOf(' ', first + 1);
        String code = second < 0 ? line.substring(first + 1).trim() : line.substring(first + 1, second).trim();
        if (code.length() != 3) {
            throw new IOException("upstream status invalid");
        }
        int status = 0;
        for (int i = 0; i < 3; i++) {
            char ch = code.charAt(i);
            if (ch < '0' || ch > '9') {
                throw new IOException("upstream status invalid");
            }
            status = status * 10 + (ch - '0');
        }
        return status;
    }

    /**
     * 去掉头值两端的空格和制表符。中间的空格保留。
     *
     * @param value 冒号后面的原文
     * @return 去掉两端空白后的值
     */
    private static String trimOws(String value) {
        int start = 0;
        int end = value.length();
        while (start < end) {
            char ch = value.charAt(start);
            if (ch != ' ' && ch != '\t') {
                break;
            }
            start++;
        }
        while (end > start) {
            char ch = value.charAt(end - 1);
            if (ch != ' ' && ch != '\t') {
                break;
            }
            end--;
        }
        return value.substring(start, end);
    }

    /**
     * 取出内容类型。没有时为空串。比较名字时忽略大小写。
     *
     * @param headers 原始响应头
     * @return 第一个内容类型，没有时为空串
     */
    private static String contentType(Map<String, List<String>> headers) {
        String value = first(headers, "content-type");
        return value == null ? "" : value;
    }

    /**
     * 按状态和头选择正文流。HEAD、1xx、204、304 没有正文。分块优先于 Content-Length。
     *
     * @param wire 读缓冲
     * @param socket 要在正文关闭时一起关掉的套接字
     * @param method 请求方法
     * @param status 状态码
     * @param headers 原始响应头
     * @return 不会整段缓存的正文流
     */
    private static InputStream responseBody(WireBuffer wire, Socket socket, String method, int status,
                                            Map<String, List<String>> headers) {
        InputStream data;
        if (noBody(method, status)) {
            data = InputStream.nullInputStream();
        } else if (chunked(headers)) {
            data = new ChunkedBody(wire);
        } else {
            long length = contentLength(headers);
            data = length >= 0 ? new LimitedBody(wire, length) : new UntilEnd(wire);
        }
        return new SocketStream(data, socket);
    }

    /**
     * 判断响应是否不带正文。
     *
     * @param method 请求方法
     * @param status 状态码
     * @return 调用方不应再读正文时为真
     */
    private static boolean noBody(String method, int status) {
        if ("HEAD".equalsIgnoreCase(method)) {
            return true;
        }
        return (status >= 100 && status < 200) || status == 204 || status == 304;
    }

    /**
     * 判断响应是不是分块编码。名字和取值都忽略大小写。
     *
     * @param headers 原始响应头
     * @return 含有 chunked 时为真
     */
    private static boolean chunked(Map<String, List<String>> headers) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase("transfer-encoding") || entry.getValue() == null) {
                continue;
            }
            for (String value : entry.getValue()) {
                if (value == null) {
                    continue;
                }
                for (String part : value.split(",")) {
                    if ("chunked".equalsIgnoreCase(part.trim())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 读取 Content-Length。没有或不是非负整数时返回 -1，调用方改为读到连接结束。
     *
     * @param headers 原始响应头
     * @return 正文长度；未知时为 -1
     */
    private static long contentLength(Map<String, List<String>> headers) {
        String value = first(headers, "content-length");
        if (value == null || value.isBlank()) {
            return -1;
        }
        try {
            long length = Long.parseLong(value.trim());
            return length < 0 ? -1 : length;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /**
     * 按名字找第一个头值，忽略大小写。
     *
     * @param headers 原始响应头
     * @param name 要找的头
     * @return 第一个值；没有时为空
     */
    private static String first(Map<String, List<String>> headers, String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name) && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * 关掉套接字并吞掉关闭错误，避免把可能含地址的异常原文送出去。
     *
     * @param socket 本次连接，可以是空
     */
    private static void closeQuietly(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ex) {
            // 关闭失败不再向外抛。
        }
    }

    /**
     * 读到的状态码和原始头。头的过滤留在抄回调用方的时候做。
     *
     * @param status HTTP 状态码
     * @param headers 原始响应头
     */
    private record Parsed(int status, Map<String, List<String>> headers) {
    }

    /**
     * 套接字上的读缓冲。头和正文共用，避免为了读头而吞掉已经到达的正文。
     * 读取方法不是 {@code synchronized}，虚拟线程阻塞在套接字上时可以卸下载体。
     */
    private static final class WireBuffer {
        private final InputStream raw;
        private final byte[] buf = new byte[CHUNK];
        private int pos;
        private int limit;

        /**
         * 绑定套接字输入。此时还不读取。
         *
         * @param raw 套接字输入流
         */
        private WireBuffer(InputStream raw) {
            this.raw = raw;
        }

        /**
         * 读一个字节。缓冲区没有数据时才向套接字要。
         *
         * @return 0 到 255；结束时为 -1
         * @throws IOException 套接字读取失败时抛出
         */
        int readByte() throws IOException {
            if (pos >= limit) {
                int count = raw.read(buf);
                if (count < 0) {
                    pos = 0;
                    limit = 0;
                    return -1;
                }
                pos = 0;
                limit = count;
            }
            return buf[pos++] & 0xff;
        }

        /**
         * 尽量读进调用方的数组，但有多少返回多少，不等待后续字节。
         *
         * @param dst 调用方缓冲区
         * @param off 写入起点
         * @param len 最多写入的字节数
         * @return 实际读到的字节数；结束时为 -1
         * @throws IOException 套接字读取失败时抛出
         */
        int read(byte[] dst, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (pos >= limit) {
                return raw.read(dst, off, len);
            }
            int count = Math.min(len, limit - pos);
            System.arraycopy(buf, pos, dst, off, count);
            pos += count;
            return count;
        }

        /**
         * 读一行并去掉 CRLF 里的回车。行中间的回车保留，好让上层丢掉这种值。
         *
         * @param max 这一行允许的最大字符数，不含行尾
         * @return 行内容；流在空行之前结束时为空
         * @throws IOException 行过长或读取失败时抛出
         */
        String readLine(int max) throws IOException {
            StringBuilder line = new StringBuilder();
            while (line.length() <= max) {
                int value = readByte();
                if (value < 0) {
                    return line.length() == 0 ? null : line.toString();
                }
                if (value == '\n') {
                    if (line.length() > 0 && line.charAt(line.length() - 1) == '\r') {
                        line.setLength(line.length() - 1);
                    }
                    return line.toString();
                }
                line.append((char) value);
            }
            throw new IOException("upstream line too long");
        }
    }

    /**
     * 关闭正文时同时关闭套接字。委托流本身不拥有连接。
     */
    private static final class SocketStream extends InputStream {
        private final InputStream data;
        private final Socket socket;

        /**
         * 绑定正文和套接字。
         *
         * @param data 已按长度或分块解码的流
         * @param socket 本次上游连接
         */
        private SocketStream(InputStream data, Socket socket) {
            this.data = data;
            this.socket = socket;
        }

        /**
         * 读一个字节。
         *
         * @return 0 到 255；结束时为 -1
         * @throws IOException 读取失败时抛出
         */
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xff;
        }

        /**
         * 读一块。委托给长度或分块实现，不在这里缓存整段。
         *
         * @param buf 调用方缓冲区
         * @param off 写入起点
         * @param len 最多写入的字节数
         * @return 实际读到的字节数；结束时为 -1
         * @throws IOException 读取失败时抛出
         */
        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            return data.read(buf, off, len);
        }

        /**
         * 关闭正文和套接字。重复关闭没有额外作用。
         */
        @Override
        public void close() {
            try {
                data.close();
            } catch (IOException ex) {
                // 正文关闭失败时仍然要放开套接字。
            }
            closeQuietly(socket);
        }
    }

    /**
     * 只读 Content-Length 指定的字节数，然后返回结束，不再等待连接关闭。
     */
    private static final class LimitedBody extends InputStream {
        private final WireBuffer wire;
        private long left;

        /**
         * 记住剩余字节数。
         *
         * @param wire 读缓冲
         * @param length 响应声明的长度
         */
        private LimitedBody(WireBuffer wire, long length) {
            this.wire = wire;
            this.left = length;
        }

        /**
         * 读一个字节。
         *
         * @return 0 到 255；读完声明的长度时为 -1
         * @throws IOException 读取失败时抛出
         */
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xff;
        }

        /**
         * 读一块，但不超过还没读的声明长度。
         *
         * @param buf 调用方缓冲区
         * @param off 写入起点
         * @param len 最多写入的字节数
         * @return 实际读到的字节数；读完时为 -1
         * @throws IOException 读取失败或提前结束时抛出
         */
        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (left <= 0) {
                return -1;
            }
            int count = wire.read(buf, off, (int) Math.min(len, left));
            if (count < 0) {
                throw new IOException("upstream body ended");
            }
            left -= count;
            return count;
        }
    }

    /**
     * 没有长度也没有分块时，读到连接关闭。
     */
    private static final class UntilEnd extends InputStream {
        private final WireBuffer wire;

        /**
         * 绑定读缓冲。
         *
         * @param wire 读缓冲
         */
        private UntilEnd(WireBuffer wire) {
            this.wire = wire;
        }

        /**
         * 读一个字节。
         *
         * @return 0 到 255；连接关闭时为 -1
         * @throws IOException 读取失败时抛出
         */
        @Override
        public int read() throws IOException {
            return wire.readByte();
        }

        /**
         * 读一块。
         *
         * @param buf 调用方缓冲区
         * @param off 写入起点
         * @param len 最多写入的字节数
         * @return 实际读到的字节数；结束时为 -1
         * @throws IOException 读取失败时抛出
         */
        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            return wire.read(buf, off, len);
        }
    }

    /**
     * 解码分块正文。只保留当前块还没交给调用方的部分，不把后续块提前收进来。
     */
    private static final class ChunkedBody extends InputStream {
        /**
         * 还没读到这一块的长度。
         */
        private static final int SIZE = 0;
        /**
         * 正在把这一块的数据交给调用方。
         */
        private static final int DATA = 1;
        /**
         * 这一块的数据已经读完，还要吃掉后面的回车换行。
         */
        private static final int AFTER = 2;
        /**
         * 长度为 0 的块和尾部头都已经读完。
         */
        private static final int DONE = 3;
        private final WireBuffer wire;
        private int state = SIZE;
        private long left;

        /**
         * 绑定读缓冲。此时还不读分块长度。
         *
         * @param wire 读缓冲
         */
        private ChunkedBody(WireBuffer wire) {
            this.wire = wire;
        }

        /**
         * 读一个字节。
         *
         * @return 0 到 255；分块结束时为 -1
         * @throws IOException 分块格式错误或读取失败时抛出
         */
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xff;
        }

        /**
         * 读一块。当前块读完后才去看下一块的长度，因此上游停在下一块时，这一次读取可以先返回。
         *
         * @param buf 调用方缓冲区
         * @param off 写入起点
         * @param len 最多写入的字节数
         * @return 实际读到的字节数；全部分块结束时为 -1
         * @throws IOException 分块格式错误或读取失败时抛出
         */
        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            while (state != DATA && state != DONE) {
                if (state == SIZE) {
                    readSize();
                } else if (state == AFTER) {
                    consumeCrlf();
                    state = SIZE;
                }
            }
            if (state == DONE) {
                return -1;
            }
            int count = wire.read(buf, off, (int) Math.min(len, left));
            if (count < 0) {
                throw new IOException("upstream chunk invalid");
            }
            left -= count;
            if (left == 0) {
                state = AFTER;
            }
            return count;
        }

        /**
         * 读下一块的长度。长度为 0 时把尾部头读完并结束。
         *
         * @throws IOException 长度不是十六进制时抛出
         */
        private void readSize() throws IOException {
            String line = wire.readLine(LINE_LIMIT);
            if (line == null) {
                throw new IOException("upstream chunk invalid");
            }
            long size = chunkSize(line);
            if (size == 0) {
                discardTrailers();
                state = DONE;
                return;
            }
            left = size;
            state = DATA;
        }

        /**
         * 解析分块长度，忽略分号后面的扩展。
         *
         * @param line 长度那一行
         * @return 非负长度
         * @throws IOException 不是十六进制时抛出
         */
        private static long chunkSize(String line) throws IOException {
            String hex = line.trim();
            int semi = hex.indexOf(';');
            if (semi >= 0) {
                hex = hex.substring(0, semi).trim();
            }
            if (hex.isEmpty()) {
                throw new IOException("upstream chunk invalid");
            }
            try {
                return Long.parseLong(hex, 16);
            } catch (NumberFormatException ex) {
                throw new IOException("upstream chunk invalid");
            }
        }

        /**
         * 吃掉一块数据后面的 CRLF。
         *
         * @throws IOException 不是 CRLF 时抛出
         */
        private void consumeCrlf() throws IOException {
            int first = wire.readByte();
            int second = wire.readByte();
            if (first != '\r' || second != '\n') {
                throw new IOException("upstream chunk invalid");
            }
        }

        /**
         * 读完长度为 0 的块后面的尾部头，直到空行。这些头不抄回调用方。
         *
         * @throws IOException 尾部没有正常结束时抛出
         */
        private void discardTrailers() throws IOException {
            while (true) {
                String line = wire.readLine(LINE_LIMIT);
                if (line == null) {
                    throw new IOException("upstream chunk invalid");
                }
                if (line.isEmpty()) {
                    return;
                }
            }
        }
    }
}
