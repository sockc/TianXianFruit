# 天鲜账本

用于水果经营的 Android / iOS 账本：采购、库存盘点、营业收款、合伙人资金结算、统计、天气和云同步。

当前 Android 源码版本：**V1.4.7.143**，versionCode **181**（以 `app/build.gradle` 为准）。实际已发布安装包以 GitHub Releases 页面为准；正式 APK 必须经自动测试、签名验证和 GitHub Release 发布；跨设备并发冲突仍需持续监测。

当前 iOS 源码版本：**V1.0.7 Build 134**（以 `ios/project.yml` 为准），最低 iOS 15.0，TrollStore 安装。线上服务端 V1.0.63 已部署；V63 待采购仅现有唯一 OWNER/账本配对已授权并通过六项双端实机验收，其他三个新权限保持关闭。V143/Build134 为未验收的 V64 采购关联候选；已发布版仍为 V142/Build133。实际发布状态以 GitHub Releases 为准。

## 经营口径

- 实际利润和资金结算使用正式营业/采购账目。
- 预估经营利润使用结转库存、采购、剩余库存及损耗成本；缺失成本必须明确标记。
- 库存单位保留箱/筐/件，允许小数；每件重量用于辅助分析。
- 单品零价格不表示零成本，读取最近有效采购价；整单总价不能分摊为单品价格。
- 批量利润结算的正负利润抵扣口径必须以已确认的正式业务规则及回归测试为准；不能仅凭文档修改结算算法。

## 构建

JDK 17、Gradle 8.13、Android SDK 36。签名密钥不保存在仓库。

```bash
python3 -m unittest discover -s tests -v
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

正式发布工作流使用 GitHub Secrets `SIGNING_KEY_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`，构建并验证签名。联合构建根据 Android/iOS 项目版本读取产物名称。常规联合发布仅在 main 手动确认且目标标签/Release 不存在时执行。本次 V1.4.7.142 按用户发布指令提升已验收的 Build 133 联合产物（run 47102981961），校验原构建 SHA 与安装包哈希，不覆盖现有 Release。iOS 独立升级使用已验收的原 IPA，保留 Android 正式 Release 及 Latest 指向。

## 检查

凌晨收款审计采用只读检查，不自动改写正式营业额、利润分配或已结算资金。正常凌晨来源自动核验，只有来源、金额、归属冲突才保留异常提示；不能把提示机制等同于服务器端强制互斥。


PR 执行业务边界单元测试、SQLite 同步回归测试、Android Lint 和 Debug 构建。正式 Release 发布前再次执行业务检查。

- Kotlin 测试：`app/src/test/java/com/tianxian/fruit/data/StabilityPoliciesTest.kt`
- SQLite 测试：`tests/test_sync_sql.py`
- 发布说明：[RELEASE_NOTES.md](RELEASE_NOTES.md)
- 服务器兼容：[SERVER_UPGRADE_REQUIRED.txt](SERVER_UPGRADE_REQUIRED.txt)
- 服务器备份管理器：[server-tools/backup-manager](server-tools/backup-manager)

## 代码范围

此仓库包含 Android、iOS 客户端和 TXB 服务器管理脚本，不包含完整同步服务器及 Web 客户端。服务器脚本复用现有 TXB 工具链，不改变备份格式。

Build 117 iOS 正式使用清理候选：账号/账本会话内能力缓存，普通采购、营业打开不发起权限或来源刷新。保存与删除仍经过实时校验；已关联记录首次修改仍需专项预检。测试工作台及实验室仅 Debug，正式授权范围仍受 V61 限制；Android V1.4.7.138 与线上服务端不变。

Build 118：新增 V62 正式权限响应适配，已在服务端白名单的 OWNER/EDITOR 按实际成员权限使用营业更正；独立临时采购修改和删除分别授权。未移除历史关联保护，不改变结算算法。线上仍为 V61，V62 默认关闭候选待验收。

Build 119：V62 RC2 增加已完成计划采购的实购修正及删除恢复待采购；正式权限独立声明，关联记录预检仅在明确操作时执行。候选未上线；Android、当日结算不变。

Build 120：V62 RC3 将既有商品/位置编辑纳入统一正式成员权限。合伙人改名、无关联删除和既有默认规则整组编辑仅允许无业务或客户历史的 OWNER 账本；正式新增 ID 仍关闭。候选未部署，Android 与结算算法不变。

Build 121 / Android V1.4.7.139 候选：新商品、位置、合伙人和默认规则的安卓用户新增编号独立于 SQLite 自增；现有编号不迁移，远端身份冲突拒绝并保留原数据。V62 RC4 正式新增须单独按账本准入、所有已注册安卓成员设备更新及云端资料审计通过。先完成双端核对再开启；线上 V61 不变，旧正式历史可能暴露编号冲突，禁止自动修复。结算算法不变。

## V143 / Build 134 联合候选（V64 历史采购更正）

安卓新增按精确账本持久记录 V64 失效日期及财务身份；在普通推送和冲突处理前识别受保护日期，有本机未同步旧方案、财务冲突或实际转账记录时停止覆盖。仅已认证的无本机待处理财务证据的失效身份按精确版本回读。受保护日期不自动保存本地利润分配、重建本地轧差方案或执行本地过期方案清理；当日结算的现有生成按钮进入独立云端重建／原操作查询。须确认所有设备无未登记转账；本机无待同步修改后按历史分配比例、完整游标和独立 OWNER 授权执行，原结算计算主体复用，保存原请求并仅 GET 恢复，回读精确财务行后解锁。其他日期仍使用原流程。

服务端候选 V64 Android rebuild 单独开关默认关闭；不开放已付款金额更正、周期财务联动或离线真实转账的自动化解。需完成 PostgreSQL 并发、Android/iOS 构建和实机验收，不能生产启用。旧 V63 没有新接口，保持原路径；本机已经发现的失效保护不可因 404/403 清除。此分支禁止单独自动发布 APK。
