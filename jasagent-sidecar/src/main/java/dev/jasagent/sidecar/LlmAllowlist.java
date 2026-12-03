package dev.jasagent.sidecar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 不需要通行证就可以转发的主机。内置 {@code api.deepseek.com} 和 {@code api.x.ai}，
 * 再加上环境变量 {@code JASAGENT_LLM_ALLOWLIST} 里的额外主机。
 * 名单本身只比完整主机名。免证还要求 https 且是默认端口 {@link Destination#HTTPS_PORT}，
 * 由 {@link #permits(Destination)} 一起判断，不能只比主机、不管端口。
 * 子域、后缀和带用户信息的地址都不算命中。
 */
public final class LlmAllowlist {
    private static final Logger log = LoggerFactory.getLogger(LlmAllowlist.class);
    /**
     * DeepSeek 的 API 主机。{@code https://api.deepseek.com} 在默认端口 {@link Destination#HTTPS_PORT} 上免证放行。
     */
    public static final String DEEPSEEK_HOST = "api.deepseek.com";
    /**
     * xAI 的 API 主机。{@code https://api.x.ai} 在默认端口 {@link Destination#HTTPS_PORT} 上免证放行。
     * {@code x.ai} 本身不在名单里。
     */
    public static final String XAI_HOST = "api.x.ai";
    /**
     * 额外主机的环境变量名。值是逗号或空白分隔的主机，不放密钥。
     */
    public static final String ALLOWLIST_ENV = "JASAGENT_LLM_ALLOWLIST";

    private final Set<String> hosts;

    /**
     * 保存已经整理好的主机集合。调用方应使用 {@link #parse(String)}，不要直接塞未整理的名字。
     *
     * @param hosts 小写的完整主机名，至少包含两家内置大模型主机
     */
    private LlmAllowlist(Set<String> hosts) {
        this.hosts = hosts;
    }

    /**
     * 组装放行名单。内置两家主机始终在内；额外项里无法识别的丢掉，不因此拒绝启动。
     * 副作用：有丢掉的项时记一条不含原文的日志，避免把误写进变量的密钥打出来。
     *
     * @param extra {@code JASAGENT_LLM_ALLOWLIST} 的原文，可以是空
     * @return 免证主机名单
     */
    public static LlmAllowlist parse(String extra) {
        LinkedHashSet<String> hosts = new LinkedHashSet<>();
        hosts.add(DEEPSEEK_HOST);
        hosts.add(XAI_HOST);
        int ignored = 0;
        if (extra != null && !extra.isBlank()) {
            for (String token : extra.split("[,\\s]+")) {
                if (token.isBlank()) {
                    continue;
                }
                String host = HostNames.fromToken(token);
                if (host == null) {
                    ignored++;
                } else {
                    hosts.add(host);
                }
            }
        }
        if (ignored > 0) {
            log.info("llm allowlist ignored {} extra entries", ignored);
        }
        return new LlmAllowlist(Set.copyOf(hosts));
    }

    /**
     * 判断这个主机在不在名单里。大小写和末尾的点不影响结果。
     * 这一步只比主机，不决定能不能免证。免证用 {@link #permits(Destination)}，还要看方案和端口。
     *
     * @param host 目的地址的主机，可以带大小写
     * @return 在内置名单或额外名单里时为真
     */
    public boolean permits(String host) {
        String canonical = HostNames.canonical(host);
        return canonical != null && hosts.contains(canonical);
    }

    /**
     * 判断这次目的地能不能免证转发。主机要在名单里，并且是 https 的默认端口 {@link Destination#HTTPS_PORT}。
     * 显式写出 {@code :443} 和省略端口相同。明文 http、其它端口，以及只比主机，都不算免证。
     *
     * @param destination 已经解析的目的地，可以是空
     * @return 可以不带证拨号时为真
     */
    public boolean permits(Destination destination) {
        return destination != null && destination.httpsOnDefaultPort() && permits(destination.host());
    }
}
