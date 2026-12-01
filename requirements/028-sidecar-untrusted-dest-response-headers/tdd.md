# 测试规范 028

**来源**: 规格提交 [`2394e80`](https://github.com/xuhang113/JaSAgent/commit/2394e8011b445c5664e25c246866c80a3768c2f4) 同目录 `spec.md` 的测试要求。实现基线是 [`1a17f37`](https://github.com/xuhang113/JaSAgent/commit/1a17f374350ad4a5ee9684203de40bf03be322b0)，实现头是 [PR #23](https://github.com/xuhang113/JaSAgent/pull/23) 的 [`d97fabb`](https://github.com/xuhang113/JaSAgent/commit/d97fabb)。

第 1 到第 12 条在 ATDD 阶段验收。第 13 到第 16 条（官方探测、更换镜像、不恢复 Funnel、`deploy.md`）留给部署，本文件不列入。

本目录用例不调用官方合同脚本：该脚本把对比范围写死为 sidecar、本轮脚本和变更记录，ATDD 的 `tests/`、`results/`、`logs/` 会被判成超范围。本目录脚本独立复跑规格第 1 到第 12 条，不改产品代码，也不改官方合同脚本。不得靠恢复 Funnel、把回环写入免证名单，或改产品行为来把测试做绿。

## 用例

| 用例 | 来源 | 做什么 | 则 | 脚本 | 结果文件 | 日志文件 |
| --- | --- | --- | --- | --- | --- | --- |
| T-001 | 测试要求 1 | 查看拒绝原因码和状态 | 不受信任目的地的拒绝原因码是 `forbidden-target`，HTTP 状态是 403。地址写错或带了用户信息时仍是 `bad-target`，状态仍是 400，两条不得混用。 | `tests/T-001` | `results/T-001.txt` | `logs/T-001.log` |
| T-002 | 测试要求 2 | 查看拨号前检查和禁止网段 | 主机字面量和解析出的每个地址，都要在免证拨号、问 agentpass、核销之前检查。目标落入回环、未指定地址、链路本地、RFC1918、`100.64.0.0/10`、ULA 或组播时，即使带有效证或写在 `JASAGENT_LLM_ALLOWLIST` 里，也以 `forbidden-target` 拒绝，不拨号，也不问 agentpass、不核销。不另列云元数据主机名；`169.254.169.254` 按链路本地拒绝。 | `tests/T-002` | `results/T-002.txt` | `logs/T-002.log` |
| T-003 | 测试要求 3 | 查看 localhost 和解析失败 | `localhost` 这类名字按解析后的地址拒绝，不能只挡字面 `127.0.0.1`。解析失败也以 `forbidden-target` 拒绝，不拨号。 | `tests/T-003` | `results/T-003.txt` | `logs/T-003.log` |
| T-004 | 测试要求 4 | 查看 IPv4 映射的 IPv6 | IPv4 映射的 IPv6 按其中的 IPv4 归类。`::ffff:127.0.0.1` 当回环，`::ffff:10.0.0.1` 当 RFC1918，其它映射地址同样按嵌入的 IPv4 判断，不因是 IPv6 字面量就放过。这类字面量必须进入目的地检查，响应为 `forbidden-target` 和 403，不能在主机解析阶段直接收成 `bad-target`。 | `tests/T-004` | `results/T-004.txt` | `logs/T-004.log` |
| T-005 | 测试要求 5 | 查看写死的集群名和配置隔离 | 主机为 `jasagent-mysql`、`jasagent-redis`、`jasagent-gateway`、`jasagent-nacos`、`nacos`、`jasagent-agentpass`、`jasagent-web`、`jasagent-rag`、`jasagent-sidecar`、`jasagent-otel-collector`、`jasagent-prometheus`、`jasagent-grafana`，或带 `.svc` / `.cluster.local` 后缀时，以 `forbidden-target` 拒绝，不拨号，也不问 agentpass。sidecar 不读 agent 的 `JASAGENT_JDBC_URL` 等配置，也不在运行时去读 `jasagent-llm`。 | `tests/T-005` | `results/T-005.txt` | `logs/T-005.log` |
| T-006 | 测试要求 6 | 查看混合解析和只连已检查地址 | 连接只打已经查过并且通过检查的地址，不能再让 `HttpClient` 按 URI 解析一次。验收须能构造一次解析同时返回允许地址和禁止地址，证明禁止地址没有被连接。只测字面量 IP 不够。 | `tests/T-006` | `results/T-006.txt` | `logs/T-006.log` |
| T-007 | 测试要求 7 | 查看 sidecar 访问 agentpass | 第 2 到第 5 条的拦截只作用于 `/v1/forward` 要拨的上游。sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能被拦住。 | `tests/T-007` | `results/T-007.txt` | `logs/T-007.log` |
| T-008 | 测试要求 8 | 查看响应头过滤和抄回 | 转发成功时，上游响应头按请求侧 `UpstreamHeaders` 已有名单去掉 `Connection`、`Keep-Alive`、`Proxy-Authenticate`、`Proxy-Authorization`、`Proxy-Connection`、`TE`、`Trailer`、`Transfer-Encoding`、`Upgrade`、`Host`、`Content-Length`、`Expect`，再去掉 `Set-Cookie` 和 `x-jasagent-*`，其余原样抄回调用方。至少 `Location`、`Mcp-Session-Id`、`MCP-Protocol-Version`、`ETag`、`Link` 要在。值里有 CR/LF 的头丢掉。sidecar 仍然不跟随重定向，不整包缓冲，等待和抄写时不占 Tomcat 平台工作线程。 | `tests/T-008` | `results/T-008.txt` | `logs/T-008.log` |
| T-009 | 测试要求 9 | 查看抄头验收主机 | 第 8 条的抄头验收用 `https://example.com/` 这类不会被拦的公网主机（可用测试替身，不真实拨号）。不得把回环或内网地址加入免证名单来测头。 | `tests/T-009` | `results/T-009.txt` | `logs/T-009.log` |
| T-010 | 测试要求 10 | 查看 018 免证转发和请求侧约定 | 018 对 `api.deepseek.com` 和 `api.x.ai` 的免证转发仍然成立：不带证也转发，并且不去问 agentpass、不核销出示的证。请求侧 018、021 的其它约定保持不变。 | `tests/T-010` | `results/T-010.txt` | `logs/T-010.log` |
| T-011 | 测试要求 11 | 查看实现改动覆盖的模块 | 实现改动只覆盖 `jasagent-sidecar` 以及对应测试和脚本，不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为，不改运行时执行模型。 | `tests/T-011` | `results/T-011.txt` | `logs/T-011.log` |
| T-012 | 测试要求 12 | 查看清单、注释、自动测试、脚本和密文 | 实现和测试提交不修改 `deploy/k8s` 下的清单文件。本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、票据和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不直接推产品代码到 master。 | `tests/T-012` | `results/T-012.txt` | `logs/T-012.log` |

## 不能生成

没有不能生成。

## 结果

`results/<用例编号>.txt` 只在脚本真实执行后出现。一行，制表符分开：

用例编号	通过或失败	则	耗时毫秒	日志文件

## 执行日志

`logs/<用例编号>.log` 只在脚本真实执行后出现。一行一个检查点，制表符分开：

时间	用例编号	检查点	耗时毫秒	可观察结果
