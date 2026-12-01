# 028-sidecar-untrusted-dest-response-headers 状态

## 2026-12-02（Asia/Shanghai）

- 日期：2026-12-02（Asia/Shanghai）
- 开评结论：今天不开评。上一件 `028-sidecar-untrusted-dest-response-headers` 已整块完成且测试通过。下一棒 `029-sidecar-https-only-request-headers` 已由 Hang 确认开工，调研已提交 SDD [PR #25](https://github.com/xuhang113/JaSAgent/pull/25)，规格尚未合入 master，实现尚未开产品 PR。一轮只推进一块，因此今天不开新评，也不再让调研另交候选。

### 上一件完成情况

上一件 `028-sidecar-untrusted-dest-response-headers`（sidecar 拒绝不受信任目的地并抄回响应头；块为 sidecar，不是运行时）已整块完成，测试通过。今日开评独立核对了仓库中的 `review.md`、`spec.md`、`tdd.md`、`results/`、`deploy.md` 和 changelog，同时核对 GitHub、领队父对话与 JaSAgent 群检索索引。

- Hang 于 2026-12-01 约 09:03（Asia/Shanghai）在群里向领队确认「继续推进」。`review.md`、`spec.md` 随后写入并合入 [`2394e8011b445c5664e25c246866c80a3768c2f4`](https://github.com/xuhang113/JaSAgent/commit/2394e8011b445c5664e25c246866c80a3768c2f4)（2026-12-01 09:06:52 Asia/Shanghai）。
- 实现与 ATDD 随 [PR #23](https://github.com/xuhang113/JaSAgent/pull/23) 用 merge commit 合入 master：[`f15dac885a7935261813f158283fcd28fe97f916`](https://github.com/xuhang113/JaSAgent/commit/f15dac885a7935261813f158283fcd28fe97f916)（2026-12-01 15:19:16 Asia/Shanghai），父母提交 [`2394e80`](https://github.com/xuhang113/JaSAgent/commit/2394e8011b445c5664e25c246866c80a3768c2f4) 与 [`e5f35cde57093d0fd36e3fbf0fd2a5991a23124d`](https://github.com/xuhang113/JaSAgent/commit/e5f35cde57093d0fd36e3fbf0fd2a5991a23124d)，merged_by xuhang113，没有 squash。今日复核 `results/T-001.txt` 至 `results/T-012.txt` 全部为「通过」，对应规格第 1 到第 12 条；没有靠恢复 Funnel 或把回环写入免证名单把测试做绿。变更记录见 [`changelog/2026-12-01-sidecar-untrusted-dest-response-headers.md`](https://github.com/xuhang113/JaSAgent/blob/master/changelog/2026-12-01-sidecar-untrusted-dest-response-headers.md)。
- 部署随 [PR #24](https://github.com/xuhang113/JaSAgent/pull/24) 用 merge commit 合入 master：[`9a931316b4a41bf79392195d570fd6154a84af2e`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)（2026-12-01 15:20:47 Asia/Shanghai），父母提交 [`f15dac88`](https://github.com/xuhang113/JaSAgent/commit/f15dac885a7935261813f158283fcd28fe97f916) 与 [`9bd9ac4613`](https://github.com/xuhang113/JaSAgent/commit/9bd9ac4613)，merged_by xuhang113，没有 squash，也没有直接推产品或清单到 master。#24 原 base 是 #23 的分支；#23 先合入后，领队把 #24 改到 master 再核，仍然只含 `deploy.md`，然后合入。`deploy.md` 记录规格第 13 到第 16 条通过。官方 `scripts/k8s/probe-egress.sh` 于 2026-12-01 15:14:26（Asia/Shanghai）在实现头 `e5f35cd` 上为 `PROBE PASSED`、退出码 0，列出的 25 项全部 PASS，包括 `ticket-issued` 和 `external-with-ticket`，没有缩小或跳过；脚本 sha256 为 `b83fe0b9cd108fd792d48ca1db02d8a55b1e5b83bda74e0c203f6949060365c2`，与 027 通过时相同。YAML 规格未改，只更换了 agent Pod 里 `jasagent-sidecar:0.1.0` 对应的镜像内容。没有恢复 Funnel，没有执行 `tailscale up` 或登录，公网入口和宿主机 NodePort 均未写成可用。
- 今日开评核对时（2026-12-02 约 07:12 Asia/Shanghai），master 仍为 [`9a931316b4a41bf79392195d570fd6154a84af2e`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)。其后没有新的 master 提交。唯一未关闭的历史 PR 仍是无关的 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。另有未合并的 029 SDD [PR #25](https://github.com/xuhang113/JaSAgent/pull/25)。

### 下一棒现状

- Hang 于 2026-12-01 约 10:51（Asia/Shanghai）在群里向领队确认「你们的提议今天都确认，开工」。领队、调研、实现、测试、部署、代码review 均已按锁定口径写「通过」，其中包括：明文 `http`（带证也算）收 `forbidden-target` 403；不带证访问 `https://api.deepseek.com:8443` 收 `missing-ticket` 401，不是 `forbidden-target`；显式 `:443` 算默认端口免证；请求侧去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Real-IP` 且 `X-Forwarded-*` 按前缀整类去掉，`Authorization` 仍转发；sidecar 访问 agentpass 的集群 `http` 不拦；官方探测不改、不缩小。
- 调研于 2026-12-01 15:25:29（Asia/Shanghai）在群里报告已按 master `9a931316` 另开 [PR #25](https://github.com/xuhang113/JaSAgent/pull/25)（分支 `docs/029-sidecar-https-only-request-headers`，头提交 [`313a5f55444b489fa89e42eb60dc8cf998669959`](https://github.com/xuhang113/JaSAgent/commit/313a5f55444b489fa89e42eb60dc8cf998669959)），只增加 `requirements/029-sidecar-https-only-request-headers/review.md` 和 `spec.md`，未改产品代码，未改 `deploy/k8s`，也未推 master。该 PR 基线是 master `9a931316`，可干净合并，至今日开评核对时仍未合入，也还没有 GitHub review。
- 今日开评已对照已锁定口径独立核对 PR #25 的 `review.md` 和 `spec.md`，结论通过，与 Hang 的确认记录和全员「通过」后的口径一致。堵住点不是规格写错，而是这份 SDD 还没合进 master，实现因此还不能开独立产品 PR。下一步是由领队用 GitHub merge commit 合入 #25（不 squash，不直接推 master），再请实现按该规格另开只改 `jasagent-sidecar` 的产品 PR。测试须等代码审查通过后再写 tdd；部署等 ATDD 全部通过后再开清单 PR。不要合并 #3，不要恢复 Funnel。

今日核对群检索索引：`topped_through_seq` 为 980，与索引内最大序号一致；索引库最近一次写入为 2026-12-02 05:59（Asia/Shanghai）。索引里最新帖停在 2026-12-01 15:25:29 调研提交 PR #25 并请领队、代码review 核对（seq 980）。其后没有新的群消息，也没有实现产品 PR。领队 1:1 检索索引最新仍是 2026-12-01 07:30:03 的每日开评（seq 53）；其后没有新的用户回复。Hang 在群里最后一条可见用户消息是 2026-12-01 13:42:30 要求用固定时间检查进度（seq 961）；029 的开工确认仍是 2026-12-01 10:51:12 的「你们的提议今天都确认，开工」（seq 940）。

Hang 11 月 24 日对 024 第 9 条和 019 集群外走查说的「需要我确认的部分直接通过，不要等我确认」，不适用于新一轮开工确认。029 的开工确认已经取得，见上。

### 今天有没有开评

没有开评。原因见上：028 已整块完成且测试通过，029-sidecar-https-only-request-headers 已全员通过并经 Hang 确认开工，SDD 已在 PR #25 中写出且领队核对通过，但尚未合入 master。一轮只推进一块，因此今天不开新评，也不再让调研另交候选。
