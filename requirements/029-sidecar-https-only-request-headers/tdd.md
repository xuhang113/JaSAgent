# 测试规范 029

**来源**: 规格提交 [`3eab013`](https://github.com/xuhang113/JaSAgent/commit/3eab01330adaffe104670dbebdc7f8d9ff226894) 同目录 `spec.md` 的测试要求。实现基线是同一提交 [`3eab013`](https://github.com/xuhang113/JaSAgent/commit/3eab01330adaffe104670dbebdc7f8d9ff226894)，实现头是 [PR #26](https://github.com/xuhang113/JaSAgent/pull/26) 的 [`a66c0f6`](https://github.com/xuhang113/JaSAgent/commit/a66c0f6f0a417d5520ba093f619596d7df82d4f4)。

第 1 到第 10 条在 ATDD 阶段验收。第 11 到第 14 条（官方探测、更换镜像、不恢复 Funnel、`deploy.md`）留给部署，本文件不列入。

本目录用例不调用官方合同脚本：该脚本把对比范围写死为 sidecar、本轮脚本和变更记录，ATDD 的 `tests/`、`results/`、`logs/` 会被判成超范围。本目录脚本独立复跑规格第 1 到第 10 条，不改产品代码，也不改官方合同脚本。不得靠恢复 Funnel、把回环写入免证名单，或改产品行为来把测试做绿。

## 用例

| 用例 | 来源 | 做什么 | 则 | 脚本 | 结果文件 | 日志文件 |
| --- | --- | --- | --- | --- | --- | --- |
| T-001 | 测试要求 1 | 查看明文 http 与 bad-target 的原因码 | 明文 `http`（包括带证的 `http` 目标）的拒绝原因码是 `forbidden-target`，HTTP 状态是 403，不拨号，也不问 agentpass、不核销、不消耗证。`ftp://` 这类不支持的 scheme，以及格式不对或带了用户信息的 URL，仍是 `bad-target`，状态仍是 400。两条不得混用。`forbidden-target` 403 只给明文 `http` 和 028 拦的地址。 | `tests/T-001` | `results/T-001.txt` | `logs/T-001.log` |
| T-002 | 测试要求 2 | 查看拨号前检查顺序 | 明文 `http` 和端口是否算免证，都放进 028 同一个拨号前检查，在免证拨号、问 agentpass、核销之前完成。带证的明文 `http` 也不能进入核销或拨号。 | `tests/T-002` | `results/T-002.txt` | `logs/T-002.log` |
| T-003 | 测试要求 3 | 查看显式 443 免证 | 显式写 `https://api.deepseek.com:443` 算默认端口，照常免证，不去问 agentpass、不核销出示的证。`api.x.ai` 以及额外免证主机同样只在 `https` 默认 443 时免证。 | `tests/T-003` | `results/T-003.txt` | `logs/T-003.log` |
| T-004 | 测试要求 4 | 查看非默认 https 端口 | 不带证访问 `https://api.deepseek.com:8443`（以及其它免证名单主机上的非默认端口 `https`）走持证路径，照旧收 `missing-ticket` 401，不拨号。带证且和证一致才放行。这一条不得收成 `forbidden-target`。 | `tests/T-004` | `results/T-004.txt` | `logs/T-004.log` |
| T-005 | 测试要求 5 | 查看请求头过滤 | 请求侧去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Real-IP` 时不分大小写；`X-Forwarded-*` 按前缀整类去掉，至少包括 `For`、`Host`、`Proto`、`Port`。`Authorization` 和 018、021 的其他请求头约定不变。验收须用 `https` 测试替身看到上游实际收到的请求头：上述头不在，`Authorization` 仍在。不得把回环或内网地址加入免证名单来测头，也不真拨被拦的地址。 | `tests/T-005` | `results/T-005.txt` | `logs/T-005.log` |
| T-006 | 测试要求 6 | 查看 sidecar 访问 agentpass | 第 1 到第 4 条的拦截只作用于 `/v1/forward` 要拨的上游。sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能被拦住。 | `tests/T-006` | `results/T-006.txt` | `logs/T-006.log` |
| T-007 | 测试要求 7 | 回归 028 目的地与响应头 | 028 的 `forbidden-target`、IPv4 映射 IPv6 进入目的地检查并收 403、只连已检查地址、以及响应头复制，本轮回归仍然成立。sidecar 仍然不跟随重定向，不整包缓冲，等待和抄写时不占 Tomcat 平台工作线程。 | `tests/T-007` | `results/T-007.txt` | `logs/T-007.log` |
| T-008 | 测试要求 8 | 查看 018 免证和官方探测 | 018 第 5 条仍然成立：大模型白名单和票据核销规则有效。具体到本轮，`https://api.deepseek.com` 与 `https://api.x.ai` 在默认 443 上不带证也转发，并且不去问 agentpass、不核销出示的证。官方探测不改、不缩小，探测用的 `https://example.com/` 不受影响。 | `tests/T-008` | `results/T-008.txt` | `logs/T-008.log` |
| T-009 | 测试要求 9 | 查看 plugin/mcp 不改且不自动升级 | `HttpLinkFetcher` 抓明文 `http` 或跳转到 `http`，以及 MCP 连 `http` 服务，经 sidecar 都会收 `forbidden-target`（403）。这是认可的行为变化，不自动升级成 `https`。实现不改 `jasagent-plugin` / `jasagent-mcp` 的产品行为，也不得拿这两个模块现有的 http 测试来证明 029 没有破坏东西。 | `tests/T-009` | `results/T-009.txt` | `logs/T-009.log` |
| T-010 | 测试要求 10 | 查看范围、清单、注释、脚本和密文 | 实现改动只覆盖 `jasagent-sidecar` 以及对应测试和脚本，不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为，不改运行时执行模型。实现和测试提交不修改 `deploy/k8s` 下的清单文件。本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、票据和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不直接推产品代码到 master，也不和 028 的已合并提交混在同一个产品 PR 里。 | `tests/T-010` | `results/T-010.txt` | `logs/T-010.log` |

## 不能生成

没有不能生成。

## 结果

`results/<用例编号>.txt` 只在脚本真实执行后出现。一行，制表符分开：

用例编号	通过或失败	则	耗时毫秒	日志文件

## 执行日志

`logs/<用例编号>.log` 只在脚本真实执行后出现。一行一个检查点，制表符分开：

时间	用例编号	检查点	耗时毫秒	可观察结果
