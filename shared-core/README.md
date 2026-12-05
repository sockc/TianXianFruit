# 天鲜账本共享核心 · Phase 1

基线：main ade7d1f43f4d15d4faada1cfc57bcb689b7375ed，Android 1.4.7.147 / iOS 1.0.7 Build 146 / Server 1.0.69。
本目录是隔离 KMP 工程，未接入根 Gradle 或 Xcode。禁止用于正式账本写入。不是新的安装包。

## 已落地
- 原 Android StabilityPolicies.kt 五个纯逻辑声明逐字复制，保留内部可见性。
- InventoryCostSession 提供只在内存中计算的 Swift 可导出接口；没有数据库、网络、权限或日结写入。
- commonTest 验证库存成本缺失、结转、草稿保留、同步表分类和错误提示。
- Python 校验原安卓源码与共享声明无差异；SQLite 验证队列 SQL。

## 第一轮源码审计
证据：app/src/main/java/com/tianxian/fruit/data/AppDatabase.kt、StabilityPolicies.kt、tests/test_sync_sql.py、ios/Sources/BusinessV2DraftEditor.swift、ios/Sources/LedgerViewModel.swift、RELEASE_NOTES.md。
以下 DDL 是源码中的 CREATE TABLE 定义，并非运行中已完成迁移的最终 schema；所有 ALTER、默认值及真实旧库还须审计。

| 领域 | 安卓源码证据 | 迁移要求 |
|---|---|---|
| 采购 | purchase_order / purchase_item，order_id、buyer_id、fruit_id、total_cost、sync_id | 保存订单和子项原身份；不把总价反算为单品成本；整单修改/删除不能绕过财务保护 |
| 计划 | purchase_plan / purchase_plan_item，plan_date UNIQUE、plan_id | 计划与实际订单关联须另查完成/恢复事务；不能仅凭相同日期合并 |
| 营业 | store_daily_record，UNIQUE(date,store_id)、store_sync_id、receipt_splits_json、三渠道收款人、revenue/profit | 保留多收款人及历史位置身份；凌晨独立自然日及客户流；不能覆盖未同步修改 |
| 库存 | inventory_snapshot，UNIQUE(date,fruit_id,unit)、remaining_quantity、loss_quantity、row_version | 保留单位和损耗，缺失成本不可当零成本；共享成本跟踪先做影子比对 |
| 利润 | profit_distribution / profit_rule，partner_id、ratio、weight、allocated_profit | 读取历史真实分配，不套用当前规则；旧字段与规则版本须核对 |
| 日结 | daily_cash_settlement，status、confirmed_at | 状态由正式记录及完整关联决定，不自动补分配 |
| 转账 | settlement_transfer，settlement_id、settled_amount、settlement_kind、batch_key、range_* | 实际转账、周期结清保持原保护；不自动重算或删除 |
| 同步 | sync_change_log、sync_context、sync_remote_id_map、sync_cloud_state、sync_conflict；SQLite 触发器；LATEST_PENDING / ORIGINAL_ORDER | 本机业务与队列同事务；版本对应；父子顺序；仅确认已发版本，未知原子请求走原操作查询 |
| iOS | BusinessV2DraftEditor.saveLocalAndClose、sourcesReady；LedgerViewModel.syncQueuedBusiness / submitBusinessV2Checked | 当前入队前来源/权限约束与后台双流预检；将普通保存与联网校验解耦前，必须先定义权威/待同步显示和拒绝恢复 |

409 及历史日结误判：目前没有实际正式记录、服务端完整源码或响应日志，不能断言具体拒绝原因。不得关闭保护或修改线上数据试错。

## 验证
在仓库根目录运行：
```sh
python3 shared-core/scripts/verify_android_parity.py
python3 -m unittest discover -s shared-core/tests -v
gradle -p shared-core jvmTest
# macOS / Xcode:
gradle -p shared-core linkDebugFrameworkIosArm64
```

## 下一阶段进入条件
1. 共享模块 JVM / iOS framework 构建成功；两端相同样本计算一致。
2. 从 Android 实际同步序列化、迁移及 iOS 读取适配提取完整字段契约，尤其 Long ID、缺失/null/0、墓碑和行版本；禁止 JavaScript Double 中转大整数。
3. 离线操作设计：本机数据库事务持久化业务记录和队列，立即反馈；待同步与权威数据区分；冲突保留用户值，明确重试/原操作恢复，不自动覆盖。先普通采购，再普通营业。
4. 已结算/有实际转账/周期关联/客户或凌晨来源关联的历史记录继续走当前受保护路径；未能证明无关联则不可放行。服务端按最新授权和版本最终判断。
5. 仅专用测试账本做影子比对、断网、进程退出、并发、重复请求、历史与实际转账保护集中验收。正式 Android APK、现有结算算法、服务器配置不变；不得合并或发布直到用户验收批准。

KMP 不是原样移植 Android SQLiteOpenHelper、org.json、WorkManager、Compose。平台存储、网络、生命周期另做适配。iOS 进程被挂起/终止时无法保证持续同步，恢复时继续持久化任务。
