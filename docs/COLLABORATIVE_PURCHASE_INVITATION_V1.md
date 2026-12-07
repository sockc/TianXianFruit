# 共享采购 · V79 简化方案（替代旧 V71–V78 客户端任务方案）

状态：开发候选，尚未发布或部署生产。

## 唯一业务流程

在现有待采购表配置商品和采购人，邀请现有账号并关联本账本采购人。接受后双方查看同一份原采购清单。默认本人待采购在前、其他待采购其次、已完成最后。直接录入实际数量、金额和每件重量，原采购完成事务负责入账和库存联动。

不再创建独立采购任务，不要求认领、释放、逐项授权、额外测试账号或重复采购记录。旧客户端独立邀请任务面板和对应预检策略已移除。V78 不作为发布依赖。

## Android 当前接口

- GET /api/v1/purchase-collab/simple/capabilities：明确支持现有计划且不要求认领。
- GET /api/v1/purchase-collab/owner-invite-capabilities：验证发起账本权限。
- POST /api/v1/purchase-collab/simple/invite：账本、日期、受邀账号、采购人。
- GET /api/v1/purchase-collab/simple/sent：已发邀请。
- GET /api/v1/purchase-collab/invitations：当前账号收到的邀请。
- POST /api/v1/purchase-collab/invitations/{id}/accept、reject、revoke：原邀请状态及版本保护。
- GET /api/v1/purchase-collab/simple/board/{session_id}：原计划的受限投影。
- POST /api/v1/purchase-collab/simple/complete/{session_id}：原采购完成事务。
- GET /api/v1/purchase-collab/simple/complete-operations/{session_id}/{operation_id}：确认正式采购回执。

## 保留必要保护

服务端核对登录身份、邀请、账本 UUID、采购日期及数据版本；受邀人不能读取非采购财务或成员数据。完成操作必须幂等，原资金结算锁不变。本机先保存待提交操作、后台重试原操作号，正式完成以服务器确认回执为准。不得将受邀账本的正式采购重复写入受邀人本地账本。

发布前仅检查 Android 构建、原采购回归和两账号邀请、排序、完成同步、重复提交与撤销后的隔离。服务端旧接口与历史表结构是否能安全移除需依据实际部署版本及客户端兼容性单独核实，不在 Android 清理时删除生产数据。
