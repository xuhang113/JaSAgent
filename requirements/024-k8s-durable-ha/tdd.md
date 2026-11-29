# 测试规范 024

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

**来源**: 同目录 `spec.md` 的测试要求

第 1 到第 6 条在存在网关代码时于 ATDD 阶段验收。第 7 到第 12 条仍在部署阶段由部署验收，本文件不列入。其中 Funnel / Tailscale、历史 `*.ts.net` 和公网登录已废除，不再作为可用入口或开通步骤验收。仍留持久卷迁移、官方探测改为至少 2 个就绪副本、Ingress 仍只到网关、无 systemd 的集群准备脚本、部署 PR 和 `deploy.md`。

本目录用例不调用 `scripts/test-024-gateway-ha-liveness.sh`：该脚本把对比范围写死为 `jasagent-gateway/`、本轮脚本和变更记录，ATDD 文件会被判成超范围。网关模块测试由 `tests/gateway-tests.sh` 独立复跑，不改产品代码，也不改官方合同脚本。

## 用例

| 用例 | 来源 | 做什么 | 则 | 脚本 | 结果文件 | 日志文件 |
| --- | --- | --- | --- | --- | --- | --- |
| T-001 | 测试要求 1 | 查看跨副本登录会话和租户隔离 | 跨副本下，020 的会话 Cookie 与租户隔离仍然成立：同一用户的登录会话在任一就绪网关副本上可用；租户 A 不能读到或操作租户 B 的会话。 | `tests/T-001` | `results/T-001.txt` | `logs/T-001.log` |
| T-002 | 测试要求 2 | 查看非 admin 的集群接口和他人会话 | 非 admin 不能打到集群接口或他人会话。 | `tests/T-002` | `results/T-002.txt` | `logs/T-002.log` |
| T-003 | 测试要求 3 | 查看跨副本存活探测和 EventSource | 存活探测和 EventSource 不依赖单进程状态，网关至少 2 个就绪副本时仍然可用。 | `tests/T-003` | `results/T-003.txt` | `logs/T-003.log` |
| T-004 | 测试要求 4 | 查看转发头信任范围 | `JASAGENT_GATEWAY_FORWARDED_TRUSTED` 仍只信任 Ingress，取值禁止 `0.0.0.0/0` 或 `::/0`。任意客户端自己带来的 `X-Forwarded-*` 不被信任。 | `tests/T-004` | `results/T-004.txt` | `logs/T-004.log` |
| T-005 | 测试要求 5 | 查看 sidecar、agentpass 约定和 018 到 023 | 不改 sidecar 和 agentpass 的产品约定。`/v1/tickets` 的领证、校验、核销约定不变。018 / 021 / 022 / 023 仍须成立。 | `tests/T-005` | `results/T-005.txt` | `logs/T-005.log` |
| T-006 | 测试要求 6 | 检查改动范围、注释、自动测试、脚本和密文 | 实现若改 `jasagent-gateway`，只改该模块及必要接线，不修改 `deploy/k8s`。本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。口令、令牌、凭证和密钥不出现在仓库、说明或日志里。 | `tests/T-006` | `results/T-006.txt` | `logs/T-006.log` |

## 不能生成

没有不能生成。

## 结果

`results/<用例编号>.txt` 只在脚本真实执行后出现。一行，制表符分开：

用例编号	通过或失败	则	耗时毫秒	日志文件

## 执行日志

`logs/<用例编号>.log` 只在脚本真实执行后出现。一行一个检查点，制表符分开：

时间	用例编号	检查点	耗时毫秒	可观察结果
