# 跨账本协同采购 V1 · 服务端接口契约（草案）

状态：**未上线、默认关闭**。这是一份供正式服务端实现及验收的契约，当前 Android 仅具有本账本内协同采购 UI 与客户端预检策略；没有任何跨账本写入接口。禁止用“加入完整账本”代替采购邀请。

## 业务目标

甲账本发起当天采购，邀请其他账本的登录账户临时参与。对方可以用自己的账号接收邀请，查看**限定的采购清单**，认领未分配商品，填写实购数量和金额。正式采购、库存与成本仅归属发起账本，参与账户的其他账本绝不受影响。

保持采购人（实际执行人）与付款人（资金承担方）独立；V1 暂不自动增加外部付款结算、更不改动当日资金轧差及利润规则。

## 账本级与会话级隔离

1. 请求的身份来自服务端 JWT/session，不信任请求体 user_id、book_id、role。
2. 发起人必须是账本 OWNER 或具有**明确的采购邀请管理授权**；不能把 `purchase_plan.edit` 等同于邀请权限。
3. 外部账号只能访问被接受的 `session_id` 和获授 `item_id`；其权限不会写入账本成员表，也不复用 `BookPermissions`。
4. 所有邀请和任务查询只返回白名单字段，尤其不能包含营业额、个人利润、付款账号、利润分配、资金余额和历史结算。
5. 发起人的正式账本必须逐请求验证未撤销、未过期；撤销后旧 token、离线缓存、重放请求都不能继续写入。
6. 只允许服务器从采购项目生成**一次**正式采购记录，不允许客户端同时走本账本旧接口和跨账本接口双重入账。

## 建议数据模型（PostgreSQL）

`purchase_collaboration_session`
- `id UUID PRIMARY KEY`, `host_book_id UUID NOT NULL`, `purchase_date DATE NOT NULL`
- `state` (OPEN / CLOSED / CANCELLED), `created_by_user_id`, `created_at`, `updated_at`
- 唯一约束：开放的 `(host_book_id, purchase_date)` 最多一条会话。不要把整个账号授权为成员。

`purchase_collaboration_invitation`
- `id UUID PRIMARY KEY`, `session_id FK`, `inviter_user_id`, `recipient_user_id`（服务端账户 ID）
- `status` (PENDING / ACCEPTED / REJECTED / REVOKED / EXPIRED), `scopes JSONB`
- `expires_at`, `accepted_at`, `revoked_at`, `created_at`, `revision BIGINT`
- 邀请目标必须是确定账户；二维码只传一次性 token 的哈希映射，不传完整账本身份凭据。接受与撤销均有原子版本约束。

`purchase_collaboration_task`
- `id UUID PRIMARY KEY`, `session_id FK`, `host_book_id`, `plan_item_sync_id`
- `status` (PENDING / COMPLETED / CANCELLED), `assignee_user_id NULL`, `revision BIGINT`
- 保留与本账本 `purchase_plan_item` 的**唯一关联**，跨设备只以服务端 item 主键为身份
- `complete` 与原计划完成事务在同一数据库事务里提交，不单独再加一笔正式采购

`purchase_collaboration_operation`
- `host_book_id`, `operation_id`, `actor_user_id`, `session_id`, `task_id`, `request_hash`, `result_json`
- `UNIQUE(host_book_id, operation_id)`；同一 operation_id+同一请求重试返回已保存结果，哈希不一致返回 409
- 所有写请求在同一 PostgreSQL 事务中锁定任务行并验证授权、状态和 revision

**隔离约束**：外键/SQL 权限与 `host_book_id` 校验必须在服务端完成；前端检查只是体验辅助。

## 建议接口（必须绑定在现有认证框架下）

- `GET /api/v1/purchase-collab/capabilities` → `{enabled:false, version:1}` 默认关闭，服务端明确支持才显示跨账本操作
- `POST /api/v1/purchase-collab/sessions` → 发起人创建或读取当天会话
- `POST /api/v1/purchase-collab/sessions/{session_id}/invitations` → 发起邀请
- `GET /api/v1/purchase-collab/invitations` → 仅返回当前登录账号收到的邀请
- `POST /api/v1/purchase-collab/invitations/{id}/accept`；`/reject`；`/revoke`
- `GET /api/v1/purchase-collab/sessions/{session_id}/tasks` → 受限的商品投影
- `POST /api/v1/purchase-collab/tasks/{id}/claim` → 以 expected_revision 原子认领
- `POST /api/v1/purchase-collab/tasks/{id}/complete` → 以 expected_revision + operation_id 原子完成
- `GET /api/v1/purchase-collab/operations/{operation_id}` → 无感重试时查询提交结果，仅当前参与人可读

HTTP 语义：
- `401`：无认证/登录过期；`403`：身份无权或邀请已撤销；`404`：不可见资源（不泄露其他账本存在性）
- `409`：revision 冲突、任务已被他人认领或重复 operation_id 的请求内容不同；返回当前可见版本
- `410`：邀请过期/会话关闭；`422`：数量或金额校验错误
- `503`：服务端临时失败，客户端保留本地草稿，不生成正式采购记录

## 写入顺序与离线体验

1. 本机可靠保存用户录入的**待发送操作**，立即反馈“已存本机 · 待同步”；不能反馈“正式采购已完成”。
2. 后台静默同步，仅当服务端明确确认后，显示“采购完成”，并由正式采购数据回读刷新本账本采购/库存。
3. 断网、超时与 app 重启都复用同一 `operation_id`；不得重新生成操作号导致重复正式采购。
4. 409 时冻结对应任务，读取服务端修订版供用户重新确认；不能覆盖他人采购，不能静默删除本机草稿。
5. 邀请撤销时本机草稿仍保留供用户查看，但停止重试写入，避免从离线队列重新获得权限。
6. 两部手机同一秒认领同一项目时，后端必须保证最多一个成功；完成正式采购也必须至多一次。

## 上线门槛

- 先将服务端能力开关默认 FALSE；测试账本允许显式单会话授权，正式账本禁止
- PostgreSQL 独立事务回归：双设备认领竞争、断网重放、过期与撤销、跨账本越权、完成后重复提交
- 测试账户仅能看到受邀任务，且无法访问营业、利润、资金中心及成员清单
- 现有 Android 普通采购、iOS 采购及历史结算功能不改变
- 权限及同步回归均 PASS 后再讨论正式白名单开放；原账本成员权限与结算转账规则不改

## 与 Android 现有代码关系

- 本账本协同采购 UI：`CollaborativePurchaseUi.kt`、`CollaborativePurchaseQuickEntry.kt`
- 本地字段与正式写入：`AppDatabase.getPurchasePlan`、`completeCollaborationPlanItem`
- 未来客户端预检（非授权源）：`ScopedPurchaseAccessPolicy.kt`
- 跨账本 UI 必须等待 `capabilities.enabled == true` 且完整服务端授权实现后才可显示；此规范文件本身**不启用任何接口或权限**。
