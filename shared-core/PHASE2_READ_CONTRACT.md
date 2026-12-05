# Phase 2 — 数据读取兼容契约（影子模块）

基线 main ade7d1f43f4d15d4faada1cfc57bcb689b7375ed。仅增加共享模块代码，不接入正式客户端，不改日结计算/数据库。

## 源码已核对

- Android AppDatabase.kt 4342–4365：getSyncPayload 读取整行 SQLite 字段；4853 起：applyRemoteRecord 按表与 sync_id 查询已有行，主资料身份先校验，再忽略旧或相同行版本。5342 起：主资料 id 与 sync_id 双向核对、禁止占用其他行。
- Android MasterRecordIdentity.kt：正 Int64、浮点安全上限、兼容纯数字及 .0 后缀文本；UUID 编号空间不迁移。本阶段共享解析仅支持明确的 Long/String/Double/Float 输入，不替代 JVM BigDecimal 任意 Number 解析。
- iOS CloudModels.swift：JSONValue 区分 exactInteger(Int64) 与 number(Double)，但通用 decimal 属性可把大整数转 Double、非法文本/缺失默认 0；此属性不可作为身份或权威财务字段读取器。
- iOS ReadOnlySnapshot.swift：按 table_name|sync_id 保存版本，旧版本忽略；相同版本当前仍可覆盖；新模块同版本异内容标为冲突（适配器须比较完整操作、删除状态与 payload，不能只比金额）。
- iOS LocalLedgerCache.swift：按 account/book_id/table_name/sync_id 保存云端快照与游标；并非安卓业务 SQLite 本机写入模型。尚未实现共享业务表/队列适配。
- Android AppDatabase.kt 12709–12845：getCashSettlement 读取日结及子行；effectiveDailyCashSettlementStatus 对实际转账及已验证周期覆盖计算状态，0 未结、1 已结、2 部分结算。周期覆盖必须按原查询验证 settlement_id=0、CUTOFF/CUTOFF_CENTER、实际金额、确认时间、focus_partner_id 及覆盖日期。
- iOS TXDailySettlement092.swift 275–278：当前日结重新计算分支在无 profit_distribution 且利润非零时显示请先保存利润分配/亏损分担。该提示只说明预览条件不足，不能证明历史日结不存在。现有实际转账阻止重算逻辑保持不变。

## Phase 2 代码

| 模块 | 约束 |
|---|---|
| ExactLedgerIdentity | 不通过 Double 解析 Int64 文本；保留原编号，拒绝歧义 |
| ReadCompatibility | 缺失、显式 null、有效零、非法值分开；仅经审核的历史默认字段允许缺失转零，例如 inventory_snapshot.loss_quantity |
| ReadReplayPolicy | 新版本可应用、旧版本忽略、同版本同内容幂等、同版本异内容冲突；只读影子规则 |
| HistoricalSettlementRead | 完整权威证据、唯一父行、子行及周期关联已验证后，区分历史无记录/已保存未结/部分结/已结；不完整一律 UNKNOWN；不重新计算利润分配 |

历史结算分类器不是写权限判定器。completeAuthoritativeEvidence 必须由未来适配器真实证明缓存范围、完整性、身份、日期、删除标记、子表及周期覆盖，绝不能在 UI 传固定 true。无转账时已保存父行的完成状态沿用安卓口径，仅限完整证据。当前只对合成测试数据调用。

## 未完成及下一步

1. 对 Android 所有相关 ALTER migration 和 payload 序列化/外键映射与 iOS 专用事务进行逐字段审计；目前不宣称全部兼容。
2. 编写两端只读适配器，保留账号/账本隔离及游标；对现有原始结果做影子比较，不覆盖历史。
3. 历史结算页面优先呈现已保存结果，重新计算预览另行显示。只有证明无保存记录才允许走原有生成入口；未知状态不得自动补分配、重建或转账。
4. 普通采购本地事务和持久化任务先行；遇到已结算、真实转账或其他关联财务证明，保留在线保护；服务器最终授权不变。
5. 未取得正式账本实际 409 响应及完整服务端源码，不能确定实际拒绝原因。禁止将共享模块直接接入正式写接口。

测试：独立 GitHub Actions 同时运行 JVM、iOS 原生框架和测试；未确认通过前不得合并或发布。