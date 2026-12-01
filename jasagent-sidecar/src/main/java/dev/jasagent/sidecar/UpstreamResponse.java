package dev.jasagent.sidecar;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 上游返回给 sidecar 的结果。正文是流，调用方按块读走，本类不把整段收进内存。
 * 头先原样留下，抄回调用方之前再过滤。连接失败时 {@code reached} 为假。
 * 调用方用完要关闭，好放开到底层连接。
 */
public final class UpstreamResponse implements AutoCloseable {
    private final boolean reached;
    private final int status;
    private final String contentType;
    private final Map<String, List<String>> headers;
    private final InputStream body;

    /**
     * 收成一份可关闭的上游结果。空正文用空流，避免调用方再判断空引用。
     *
     * @param reached 是否已经从上游拿到 HTTP 响应；重定向也算拿到
     * @param status 上游状态码；没连上时为 0
     * @param contentType 上游的 Content-Type，没有时为空串
     * @param headers 上游原始头，可以是空
     * @param body 上游正文流，空引用会收成空流
     */
    private UpstreamResponse(boolean reached, int status, String contentType, Map<String, List<String>> headers, InputStream body) {
        this.reached = reached;
        this.status = status;
        this.contentType = contentType == null ? "" : contentType;
        this.headers = copy(headers);
        this.body = body == null ? InputStream.nullInputStream() : body;
    }

    /**
     * 构造一份已经到达上游的响应，没有额外头。调用方负责关闭返回值。
     *
     * @param status 上游状态码
     * @param contentType 上游内容类型，可以是空
     * @param body 上游正文流，空引用会收成空流
     * @return 已到达的响应
     */
    public static UpstreamResponse reached(int status, String contentType, InputStream body) {
        return reached(status, contentType, Map.of(), body);
    }

    /**
     * 构造一份已经到达上游的响应，并带上原始头。调用方负责关闭返回值。
     *
     * @param status 上游状态码
     * @param contentType 上游内容类型，可以是空
     * @param headers 上游原始头，过滤留到抄回调用方时再做
     * @param body 上游正文流，空引用会收成空流
     * @return 已到达的响应
     */
    public static UpstreamResponse reached(int status, String contentType, Map<String, List<String>> headers, InputStream body) {
        return new UpstreamResponse(true, status, contentType, headers, body);
    }

    /**
     * 构造一份没有到达上游的结果。
     *
     * @return 未到达，状态码为 0
     */
    public static UpstreamResponse failed() {
        return new UpstreamResponse(false, 0, "", Map.of(), InputStream.nullInputStream());
    }

    /**
     * 复制头，避免调用方事后改掉已经收下的值。空头收成空映射。
     *
     * @param headers 原始头，可以是空
     * @return 不可变的头映射
     */
    private static Map<String, List<String>> copy(Map<String, List<String>> headers) {
        if (headers == null || headers.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> copied = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            copied.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return copied.isEmpty() ? Map.of() : Map.copyOf(copied);
    }

    /**
     * 是否已经从上游拿到 HTTP 响应。
     *
     * @return 拿到状态行时为真
     */
    public boolean reached() {
        return reached;
    }

    /**
     * 上游状态码。
     *
     * @return 没连上时为 0
     */
    public int status() {
        return status;
    }

    /**
     * 上游内容类型。
     *
     * @return 没有时为空串
     */
    public String contentType() {
        return contentType;
    }

    /**
     * 上游原始头。逐跳头和 {@code Set-Cookie} 还在这里，抄回调用方时再丢掉。
     *
     * @return 不会是空引用的头映射
     */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /**
     * 上游正文流。按块读取，不要先收成完整数组。
     *
     * @return 不会是空引用的输入流
     */
    public InputStream body() {
        return body;
    }

    /**
     * 关闭正文流，放开到底层连接。重复关闭没有额外作用。
     */
    @Override
    public void close() {
        try {
            body.close();
        } catch (IOException ex) {
            // 关闭失败不再向外抛，避免把可能含地址的异常原文送回调用方。
        }
    }
}
