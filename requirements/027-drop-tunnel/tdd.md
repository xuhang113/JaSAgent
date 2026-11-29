# 测试规范 027

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录或本轮要验收的清理对象，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

**来源**: 同目录 `spec.md` 的测试要求

第 1 到第 6 条在仓库内于 ATDD 阶段验收。第 7 到第 10 条留给部署，本文件不列入。ATDD 不能靠恢复 Funnel 或让 Hang 在集群外登录来把测试做绿。`deploy/k8s` 清单里仍把 Funnel 写成现行转发的注释留给部署 PR，本阶段只记录，不改清单，也不因此判失败。

本目录用例不调用 `scripts/test-027-drop-tunnel.sh`：该脚本把对比范围写死为开通清理、注释、现行文档和变更记录，ATDD 的 `tests/`、`results/`、`logs/` 会被判成超范围。本目录脚本独立复跑规格第 1 到第 6 条，不改产品代码，也不改官方合同脚本。

规格基线是 [`be273566`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72)。

## 用例

| 用例 | 来源 | 做什么 | 则 | 脚本 | 结果文件 | 日志文件 |
| --- | --- | --- | --- | --- | --- | --- |
| T-001 | 测试要求 1 | 全库检索可执行开通或恢复路径 | 实现提交前已全库检索 Funnel、Tailscale、`ts.net`、`configure-funnel`、`FUNNEL READY`、`tailscale funnel`、`tailscale up`、`tailscale serve`。本轮范围内不再有可执行开通或恢复路径，不能只改措辞却留下能跑的脚本。检索范围包括脚本、文档和产品注释，不以规格背景中的起点清单为限。 | `tests/T-001` | `results/T-001.txt` | `logs/T-001.log` |
| T-002 | 测试要求 2 | 查看开通脚本删除和其余脚本 | `scripts/k8s/configure-funnel.sh` 已从仓库删除。其余脚本不得再调用它，不得再执行 `tailscale funnel` / `tailscale up` / `tailscale serve` 来开通或恢复入口，也不得再打印 `FUNNEL READY`。官方探测里 Ingress-nginx、只转到网关、受信任转发头仅限 Ingress 这些检查必须保留，018–026 既有项不缩小。 | `tests/T-002` | `results/T-002.txt` | `logs/T-002.log` |
| T-003 | 测试要求 3 | 查看现行文档、说明和脚本注释 | 现行操作文档、一键说明和清单/脚本注释不得把 Funnel、历史 `*.ts.net`（含 `https://jasagent-cloud.tail01f87a.ts.net`）、宿主机 NodePort 或任何新主机名写成可用公网入口，也不得再留下可照着做的开通命令。`deploy/k8s` 清单注释留给部署阶段，本条只记录命中，不改清单。 | `tests/T-003` | `results/T-003.txt` | `logs/T-003.log` |
| T-004 | 测试要求 4 | 查看已完成需求文档和 changelog | 已完成需求目录和 changelog 里的历史事实可保留，但须在现行可读文档（`review.md`、`spec.md`、`deploy.md`、`tdd.md`、`status.md`、changelog 等）标明该方案已废除，不能再读成现行操作手册，也不能再给出可复制的开通步骤。已通过的 `results/T-00N.txt` 等当时证据可保持原样。测试夹具里仅作为字符串出现的词不是开通步骤，不得借此改测试行为。 | `tests/T-004` | `results/T-004.txt` | `logs/T-004.log` |
| T-005 | 测试要求 5 | 查看产品行为、网关注释和 019 约定 | 不改 `jasagent-sidecar`、运行时、`jasagent-agentpass`、`jasagent-web` 的产品行为。`jasagent-gateway` 最多去掉仍把受信任转发头写成 Funnel 的注释，019 的受信任转发头、Secure Cookie、相对跳转约定保持不变。 | `tests/T-005` | `results/T-005.txt` | `logs/T-005.log` |
| T-006 | 测试要求 6 | 检查改动范围、注释、自动测试、脚本和密文 | 本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、凭证和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不动 `deploy/k8s`，不直接推产品代码或清单到 master。已确认的 027 规格和评审未被改写。官方合同脚本可执行，但本目录用例不调用它。 | `tests/T-006` | `results/T-006.txt` | `logs/T-006.log` |

## 不能生成

没有不能生成。

## 结果

`results/<用例编号>.txt` 只在脚本真实执行后出现。一行，制表符分开：

用例编号	通过或失败	则	耗时毫秒	日志文件

## 执行日志

`logs/<用例编号>.log` 只在脚本真实执行后出现。一行一个检查点，制表符分开：

时间	用例编号	检查点	耗时毫秒	可观察结果
