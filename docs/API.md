# 有数 API 对接文档

## 通用约定

- 根地址：`http://localhost:8081/api`；生产环境使用 HTTPS。
- 除微信登录外均需 `Authorization: Bearer <accessToken>`。
- JSON 成功响应：`{"code":"OK","message":"成功","data":...}`。删除、退出、撤销等无返回内容的操作 `data=null`。
- 金额单位为**元**，最多两位小数；后端转换成整数分计算及保存。金额可传 JSON 数字或十进制字符串，前端避免二进制浮点金额运算。
- 日期为 `yyyy-MM-dd`，月份为 `yyyy-MM`；业务时区为 `Asia/Shanghai`。时间戳采用带时区的 ISO 8601 格式。
- ID 为服务端返回的不透明字符串，不要使用设计稿的 `personal`、`family` 等演示 ID。
- 分页从 `page=1` 开始，默认 `size=20`、最多 100。分页响应为 `{items,total,page,size}`。`total` 为全量匹配数量，不是当前页长度。
- 请求未知字段会返回 400。可选 ID 用 `null` 或省略表示未设置，不使用空字符串。
- 删除账本、账户、流水必须传 `confirm=true`，由前端二次确认后调用。

## 页面与接口

| 设计稿页面 | 接口 |
| --- | --- |
| 微信登录/退出 | `POST /auth/wechat/login`、`POST /auth/logout`、`GET /auth/me` |
| 账单首页 | `GET /statistics/monthly`、`GET /entries` |
| 账本列表与详情 | `GET/POST /books`、`GET/PUT/DELETE /books/{id}`、归档/恢复 |
| 记一笔 | `GET /metadata`、`GET /accounts`、`POST /entries` |
| 账户登记 | `POST /accounts`、账户查询/改名/删除 |
| 共享管理 | 成员、邀请预览/接受/撤销、操作审计 |
| 默认账本、主题 | `GET/PUT /profile/settings` |
| 意见反馈 | `POST/GET /feedback` |
| 年度汇总（扩展） | `GET /statistics/yearly` |

本次仅实现后端 API；`assets/preview.html` 仍为静态演示，未绑定真实请求。

## 登录

`POST /auth/wechat/login`：`{"code":"wx.login 的临时 code"}`，返回 `accessToken,tokenType,expiresIn,expiresAt,user`。

`GET /auth/me`：返回 `{id,nickname}`。`POST /auth/logout` 立即注销当前 Token，其他会话不受影响。完整微信配置及调用示例见 [README](../README.md)。

## 字典

`GET /metadata` 返回 `expenseCategories,incomeCategories,accountTypes,bookKinds,entryTypes,currency,timezone`。

| 枚举 | 值 |
| --- | --- |
| 账本类型 kind | `PERSONAL` 个人、`SHARED` 共享 |
| 账户 type | `DEBIT_CARD` 储蓄卡、`CREDIT_CARD` 信用卡、`CASH` 现金、`DIGITAL` 微信/支付宝、`INVESTMENT` 投资、`LIABILITY` 贷款/借入、`RECEIVABLE` 借出 |
| 流水 type | `INCOME` 收入、`EXPENSE` 支出、`TRANSFER` 转账/还本金 |
| 支出 category | `餐饮`、`购物`、`日用`、`交通`、`蔬菜瓜果`、`零食`、`娱乐`、`服饰`、`汽车`、`书籍`、`礼物`、`礼金`、`借款`、`利息` |
| 收入 category | `工资`、`奖金`、`收益`、`其他` |
| theme | `LIGHT`、`DARK` |

## 账本

| 方法 | 路径 | 参数与行为 |
| --- | --- | --- |
| GET | `/books?includeArchived=false` | 当前用户有权限的账本列表；含本月收支、成员数、默认标记 |
| POST | `/books` | `{name,kind}`，名称必填，最多 20 字 |
| GET | `/books/{id}` | 账本详情 |
| PUT | `/books/{id}` | `{name,kind}`；创建者改名，kind 必须与原类型相同 |
| POST | `/books/{id}/archive` | 创建者归档；冻结写入、清除所有成员对应默认账本、撤销待接受邀请 |
| POST | `/books/{id}/restore` | 创建者恢复；不自动恢复默认设置和已撤销邀请 |
| DELETE | `/books/{id}?confirm=true` | 创建者删除无任何历史流水的空账本 |

详情包含 `id,name,kind,ownerId,role,archived,createdAt,memberCount,isDefault,currentMonth`。

`assets={totalAssets,totalDebt,netAssets}`，其中净资产为余额总和减去待还负债总和。`currentMonth={income,expense,net,entryCount,month}`，统计该账本所有成员的收支。

新用户自动创建默认“生活开支账本”。账户独立归用户所有，共享账本不会共享账户。

## 账户

“我的资产”仅汇总关联账户，默认关联系统微信、支付宝账户；新建账户不自动关联。

前端接入：我的资产列表和汇总统一读取 `GET /api/accounts/summary`，不要直接展示全部账户或自行对全部账户求和。新增账户成功后不调用关联接口；用户在“关联账户”中从 `GET /api/accounts` 返回的 `assetLinked=false` 账户里手动选择，确认后逐个调用 `PUT /api/accounts/summary/accounts/{id}`，成功后刷新资产汇总与账户列表。关联状态以 `assetLinked` 为准，不按账户名称判断系统默认账户。

- `GET /accounts/summary`：返回 `totalAssets`、`totalDebt`、`netAssets` 和关联账户明细数组 `accounts`。
- `GET /accounts`：所有账户包含 `assetLinked`，可用于选择待关联账户。
- `PUT /accounts/summary/accounts/{id}`：关联本人账户，无请求体，可重复调用。
- `DELETE /accounts/summary/accounts/{id}`：移除关联，无请求体，不删除账户或流水，可重复调用。

默认账户也可移除关联，后续登录不会重新关联；全部移除后明细为空、汇总为零。账户删除接口与移除关联接口相互独立。首次上线旧用户同样仅默认关联系统账户，自建账户需手动关联。

每个用户默认拥有“微信”和“支付宝”两个 DIGITAL 账户，初始余额及负债为 0，期初日期为创建当天。登录时初始化；已有用户读取账户列表时自动补齐，重复操作不会重复创建。已有自建账户保留不变。默认账户返回 `isDefault: true`、`deletable: false`，禁止删除（409），改名后仍受保护；普通账户返回 `isDefault: false`、`deletable: true`，但存在历史流水时仍不可删除。

| 方法 | 路径 | 参数与权限 |
| --- | --- | --- |
| GET | `/accounts` | 读取本人所有独立账户 |
| POST | `/accounts` | 为当前用户登记独立账户 |
| GET | `/accounts/{id}` | 仅账户所有者读取 |
| PUT | `/accounts/{id}` | 账户所有者编辑，字段见下方账户编辑扩展 |
| DELETE | `/accounts/{id}?confirm=true` | 账户所有者删除无历史流水账户；包括已软删除流水也算历史 |

登记示例：

```json
{
  "name": "招商信用卡 · 尾号8821",
  "type": "CREDIT_CARD",
  "openingBalance": 0,
  "openingDebt": 4000,
  "openingDate": "2026-11-01",
  "billDay": 10,
  "repaymentDay": 28
}
```

- 名称最多 30 字；期初资产及负债各在 0—999999999 元之间，允许分别登记，均为正数或零。
- 期初日期不得晚于今天。账户属于当前用户，与账本无关；类型不可修改，其余登记字段可编辑，金额修改后重算历史流水。
- `billDay/repaymentDay` 可为空；只允许信用卡设置 1—31。此处保存用户填写的日期设置，不自动获取银行账单。
- 返回 `id,bookId,name,type,openingBalance,openingDebt,balance,debt,openingDate,billDay,repaymentDay,netAssets,createdAt`。
- 期初登记不产生收入或支出。投资账户为手工记账余额，不自动获取股票行情。

## 流水与转账

| 方法 | 路径 | 参数 |
| --- | --- | --- |
| GET | `/entries` | 可选 `bookId,month,unassigned,page,size` |
| POST | `/entries` | 创建流水，建议携带 `Idempotency-Key` 请求头 |
| GET | `/entries/{id}` | 当前有权访问的有效流水 |
| PUT | `/entries/{id}` | 完整更新流水字段，必须传当前 `version` |
| DELETE | `/entries/{id}?version=1&confirm=true` | 软删除并重算账户余额；保留历史和审计 |

创建收支：

```json
{
  "bookId": "账本ID",
  "accountId": "当前用户账户ID",
  "type": "EXPENSE",
  "amount": "32.00",
  "category": "餐饮",
  "date": "2026-11-10",
  "note": "午餐"
}
```

创建转账/还本金：

```json
{
  "bookId": "可选的账单归属账本ID",
  "accountId": "转出账户ID",
  "targetAccountId": "转入账户或信用卡ID",
  "type": "TRANSFER",
  "amount": "500.00",
  "date": "2026-11-10",
  "note": "信用卡还款"
}
```

bookId 与 accountId 独立可选；不选账本的流水仅本人可见，仍可选择本人账户。也允许已选账本但不选账户，此时只统计收支、不影响资产。

- 金额 0.01—99999999 元；备注最多 100 字；日期不晚于今天，不早于涉及账户的期初日期。
- 收支分类必须匹配类型；转账不传 category，收支不传 targetAccountId。
- 转账必须选两个不同账户，并且两个账户都属于调用者；如指定账本，调用者须为其成员且账本未归档。
- 资产类账户收入增加余额、支出减少余额。不得造成当前或历史时点余额不足；资产账户的独立期初负债保持不变。
- 信用卡及贷款类账户：支出先使用自有余额，再增加欠款；收入或转入先抵扣欠款，多余部分增加余额。信用卡可用额度不计资产。
- 转账及还本金不计收支；退款若按 INCOME 登记则计收入。余额与负债在同一事务内更新。
- 历史修改或删除会按流水日期、创建时间、ID 顺序重新核算受影响账户；任何一侧失败，流水与所有余额均回滚。
- 普通成员只能改删自己记录的流水；账本创建者可以改删本账本流水，但涉及账户时还须拥有这些账户，所有操作留审计。修改不改变原记录人。
- 已归属流水不可迁移到其他账本；未归属流水可由记录人补充归属和账户。补充归属更新原记录，不重复计入统计。
- 返回 `id,bookId,accountId,targetAccountId,recorderId,type,amount,category,entryDate,note,version,deleted,createdAt,updatedAt`；列表另含 `bookName,accountName,recorderName`。注意：请求日期字段为 `date`，响应为 `entryDate`。
- 修改需读取当前版本再提交完整请求体并加 `version`。过期版本返回 409，避免覆盖他人更新。

`Idempotency-Key` 为客户端每次新记账生成的 8—128 位字母/数字/短横线/下划线（推荐 UUID）。同一用户、同一键、相同请求重试只返回原流水的当前状态，不再次记账；同键不同请求返回 409。该键只对新建流水生效；未传该头的重复 POST 将创建不同流水。原流水已删除或已失去访问权限时重试返回 404。

列表范围：未传 bookId 时仅返回本人记录且当前仍有访问权限的流水；`unassigned=true` 进一步筛选未归属，不可同时传 bookId。传 bookId 时显示该账本全部成员的流水及转入记录。成员离开账本后不再读取该账本历史，账本中保留原记录。

转账仅归属于显式指定的账本，不影响收支合计。共享成员可查看账单金额，但他人账户 ID、名称会隐藏；修改或删除涉及账户的流水必须拥有涉及的全部账户，即使是账本创建者也不能改动他人的账户余额。

## 月账单与年度统计

`GET /statistics/monthly?month=2026-11[&bookId=...]`

```json
{"income":12000.00,"expense":3280.00,"net":8720.00,"entryCount":7,"month":"2026-11"}
```

`GET /statistics/yearly?year=2026[&bookId=...]` 返回 `income,expense,net,entryCount,year,months,expenseCategories`，months 固定 12 个月，没有流水的月份为零。

不传 bookId 按当前用户记录人统计，含未归属流水；传 bookId 按有权限的整个账本统计。转账、还本金、期初登记、已删除流水不计入收支及 entryCount。`/entries` 列表包含转账，所以列表 total 可与收支 entryCount 不同。前端按 entryDate 分组即可实现设计稿的每日明细。

## 共享邀请、成员和审计

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET | `/books/{id}/members` | 当前成员查看 `{userId,nickname,role,joinedAt}` 列表 |
| DELETE | `/books/{id}/members/{userId}` | 创建者移除成员，或成员移除自己；创建者不能退出；归档账本先恢复 |
| POST | `/books/{id}/invitations` | 创建者为任意未归档账本生成单次、7 天有效邀请 |
| GET | `/books/{id}/invitations` | 创建者查看邀请状态，不返回邀请 Token |
| DELETE | `/books/{id}/invitations/{invitationId}` | 创建者撤销待接受邀请 |
| POST | `/invitations/preview` | `{token}` 查看邀请的账本名称、状态和有效期；仍不获得账本内容 |
| POST | `/invitations/accept` | `{token}` 当前登录用户接受邀请，加入为 MEMBER，返回账本详情 |
| GET | `/books/{id}/audits?page=1&size=20` | 创建者查看分页审计，含 actorId、action、entityId、before、after、createdAt |

生成邀请响应为 `{id,bookId,token,expiresAt,status}`，Token 仅生成时返回，数据库保存摘要。前端将 Token 放入小程序分享页面的参数，由接收者登录、预览并主动确认接受；后端不会读取微信好友或主动发送消息。

邀请状态为 `PENDING/ACCEPTED/REVOKED/EXPIRED`。一个邀请只能加入一个用户，已在账本中的用户不能消耗邀请。权限不会在生成邀请时提前授予。移除成员会立即撤销该账本权限和对应默认设置，但不删流水、不注销该成员在其他账本的登录会话。

审计记录同时保留转账两侧的变更，按读取者权限隐藏另一侧私有信息；已删除账本的审计仍留存数据库，但不提供公共读取接口。

## 个人设置与反馈

`GET /profile/settings` 返回 `{defaultBookId:null,theme:"LIGHT"}` 或用户保存的设置。

`PUT /profile/settings`：`{"defaultBookId":"账本ID或null","theme":"DARK"}`。defaultBookId 要求本人可访问且未归档。设为默认不会自动覆盖 API 新建流水的 bookId，前端应读取设置并预选；用户仍可手动改选。

`POST /feedback`：`{"content":"希望增加更详细的统计"}`，5—500 字，返回 `{id,content,status:"SUBMITTED",createdAt}`。反馈保存到数据库，不自动发送给任何第三方。

`GET /feedback?page=1&size=20`：仅查询本人反馈。

## 错误

| HTTP | code | 含义 |
| --- | --- | --- |
| 400 | INVALID_REQUEST / HTTP_400 | 字段、枚举、日期、分类、分页或业务组合不合法 |
| 401 | UNAUTHORIZED | Token 缺失、过期或已退出 |
| 403 | FORBIDDEN | 当前成员不是创建者或无修改权限 |
| 404 | NOT_FOUND | 不存在或没有该资源访问权限 |
| 409 | CONFLICT | 余额不足、账本已归档、流水版本冲突、邀请失效、有历史不可删、重复请求键冲突等 |
| 500 | INTERNAL_ERROR | 未预期内部错误 |

微信登录另有 `WECHAT_CODE_INVALID/WECHAT_RATE_LIMITED/WECHAT_UNAVAILABLE/WECHAT_NOT_CONFIGURED`，详见 README。

## 实现边界

当前默认使用 MySQL 数据库（测试使用 H2）和 JDBC 事务，全体业务写入先锁同一数据库行，保障小规模单服务场景的权限与记账原子性。账户重算按历史流水顺序执行，适合当前基础项目；数据量或并发增长后需在迁移到共享数据库时升级为账本/账户级锁、版本化迁移和增量记账。未接支付扣款、银行同步、实时证券行情、微信好友通讯录。

## 数据库存储

默认连接 MySQL `124.222.78.245:3306/financial`，用户 `financial`；密码从本地 `.env` 或环境变量 `DB_PASSWORD` 读取。启动时执行 `schema-mysql.sql`，只创建缺失表，不删除数据；既有表结构变更需单独迁移。连接可通过 `DB_URL`、`DB_USERNAME` 覆盖。

| 表 | 对应功能 |
| --- | --- |
| app_user / auth_session | 微信身份、登录会话（仅存令牌哈希） |
| ledger_book / book_member | 账本、共享成员与权限 |
| ledger_account | 账户、期初余额、当前资产负债 |
| ledger_entry / entry_submission | 收支转账、软删除、版本与幂等键 |
| book_invitation | 邀请、有效期、接受状态 |
| user_preference | 默认账本与主题 |
| user_feedback | 意见反馈 |
| finance_audit | 操作前后快照审计 |
| finance_lock | 事务内业务写入锁 |

字段、外键、唯一约束和索引见 [MySQL 建表脚本](../src/main/resources/schema-mysql.sql)。金额以 BIGINT 整数分保存，时间戳按 UTC 保存；统计由流水计算，不另存汇总表。字典由 metadata 接口提供。测试使用独立 H2 脚本，不连接远程库。

远程初始化已完成：MySQL 5.7.44，12 张 InnoDB 表、72 个字段、17 个外键，finance_lock 初始记录为 1。注意 MySQL 5.7 不执行 CHECK 约束，金额及枚举等校验由应用层承担；外键和唯一约束正常生效。


### 自定义收支分类
需要 Bearer 登录凭证。预设支出分类为上述 12 项，收入仍为工资、奖金、收益、其他。
GET /api/metadata 的 expenseCategories 和 incomeCategories 返回预设名称与当前用户自定义名称的合并列表。

POST /api/categories
请求示例：{"type":"EXPENSE","name":"宠物"}
type 必填，只允许 INCOME / EXPENSE；name 必填，去除首尾空格，最多 24 字。
成功示例：{"code":"OK","message":"成功","data":{"id":"分类UUID","type":"EXPENSE","name":"宠物"}}
同一用户同一类型下重名返回 409 CONFLICT，非法参数返回 400。
分类保存在数据库，仅当前用户可选；创建流水时 category 传名称，必须匹配收支类型。
兼容历史支出分类“日用品”和“其他”，仍可保存，但不列入新版预设列表。
部署已有数据库时需执行 schema-mysql.sql 中新增的 user_category 建表语句。


### 账户编辑扩展
PUT /api/accounts/{id} 支持 name、openingBalance、openingDebt、openingDate、billDay、repaymentDay。
示例：{"name":"日常银行卡","openingBalance":2000,"openingDebt":0,"openingDate":"2026-01-01","billDay":null,"repaymentDay":null}
name 必填；期初金额和日期未传或 null 时保留原值。billDay、repaymentDay 未传或 null 时清空，仅信用卡可设置。
type 可省略，传入时必须与原类型相同，否则返回 400。
期初日期不得晚于今天或任何未删除的关联流水（含转入流水）。
修改后按历史流水重新计算当前余额和负债；若造成历史余额不足则返回 409，整个编辑回滚。
当前余额、当前负债和净资产为计算字段，不直接写入。仅账户所有者可编辑，账户不受账本归档影响。

共享不受账本 kind 限制：PERSONAL 和 SHARED 均支持生成邀请，包括新用户默认账本。共享后 kind 保持不变，访问权限由 book_member 决定。仅创建者可生成邀请，已归档账本需先恢复。




### 独立账户接口
GET /api/accounts 返回当前用户账户数组，包含 ownerId，不再包含 bookId。
POST /api/accounts 使用原 AccountRequest 字段，禁止传 bookId，所有者由登录身份确定。
GET /api/accounts/summary 返回 {totalAssets,totalDebt,netAssets}，仅汇总本人账户。
原 /api/books/{id}/accounts 路由已移除，账本详情不再包含 accounts、assets。
GET、PUT、DELETE /api/accounts/{id} 仅本人可操作。
共享账本的成员只能选择自己的账户记账；账本共享与账户权限无关。
账本归档/删除不会影响独立账户；存在历史流水的账本仍只能归档。

数据库重建：先停止旧服务，对当前测试库依次执行 docs/database/reset-test-data.sql 和 src/main/resources/schema-mysql.sql，再启动新版服务。此操作清空用户、登录会话和业务数据，用户需重新登录。正常启动不会执行清库脚本。

### 房贷账户
账户类型 `MORTGAGE`。创建时须提供 `loanPeriods`（贷款期数，正整数）、`remainingPeriods`（剩余期数，0 至贷款期数）、`installmentAmount`（每期还款额，元）、`remainingLoan`（剩余总贷款，元）。金额非负，最多两位小数。更新时省略上述字段保留原值，账户列表和详情返回这些字段。其他账户类型不能填写贷款信息。

贷款信息为手动维护的数据，不随流水自动扣减；资产统计仍使用账户的 `debt`，创建时需按实际负债填写 `openingDebt`。

已有数据库上线前执行 `docs/database/add-mortgage.sql` 一次。

### 点击账户：期初余额与收支明细接入规则

1. 从账户列表获取账户的 `id`，进入详情页时请求 `GET /api/accounts/{id}`。
   展示 `openingBalance`（建账期初余额）、`openingDebt`（期初负债）、
   `openingDate`（期初日期）、`balance`（当前余额）、`debt`（当前负债）。
   期初金额不是所选月份的月初金额，也不作为一条收入流水。
2. 请求 `GET /api/accounts/{id}/entries?month=2026-01&page=1&size=20`。
   `month` 可省略表示全部月份；格式为 yyyy-MM。page 默认 1，范围 1—1000000；
   size 默认 20，范围 1—100。切换账户或月份时重置 page=1。
3. 两个接口均携带 `Authorization: Bearer <token>`，使用现有 API 响应包装。
   流水响应 data 为 `{items,total,page,size}`；无流水时 items=[]、total=0。
   按流水日期、创建时间、ID 倒序排列，已删除流水不返回。
4. items 沿用流水字段：id、type、amount、date 对应数据库映射字段 entryDate、
   category、note、accountId、targetAccountId 等；前端日期使用 `entryDate`。
   金额单位为元，amount 为正数：INCOME 展示收入，EXPENSE 展示支出；
   TRANSFER 且 targetAccountId 等于当前账户 ID 时展示转入，否则展示转出。
   转账不要计入收入/支出统计。负债账户的余额及负债展示以详情接口为准。
5. 仅账户所有者可查询，账户不存在或不属于当前用户返回 404。
   流水沿用现有可见性：本人记录，且无账本或仍拥有对应账本访问权限。
   因此失去账本权限后的可见流水可能无法与账户当前余额直接核对。
6. 新增、修改、删除流水后同时刷新详情和流水列表；编辑期初信息后刷新详情。
   分页加载到累计条数达到 total 时停止；参数错误按现有 400 错误处理。


### 账单统一记账接入规则

账户页移除单独的“记一笔”按钮和弹窗，删除 POST /api/accounts/{id}/entries 接入；GET /api/accounts/{id}/entries 继续用于账户明细。统一从账单模块新增收支。

1. 打开新增表单加载 GET /api/metadata（分类）、GET /api/accounts（本人账户）；账本可选，账户也可选，两者独立。共享账本也只能选择本人账户。
2. 携带 Authorization: Bearer <token>，调用 POST /api/entries；建议携带 Idempotency-Key（UUID），同一次提交重试复用，下一笔生成新值。

```json
{
  "accountId": "所选账户ID",
  "type": "EXPENSE",
  "amount": 25.50,
  "category": "餐饮",
  "date": "2026-12-05",
  "note": "午餐"
}
```

- type 为 INCOME 或 EXPENSE；amount 为正数，单位元，最多两位小数；category 使用 metadata 对应类型中的值。
- 不选账户时省略 accountId 或传 null，不传空字符串；bookId 同理。收支不传 targetAccountId。
- date 必填，不能晚于今天；选择账户后不能早于账户期初日期。note 最多 100 字。
- 普通账户收入增加余额、支出减少余额；负债类账户收入优先抵扣负债，支出优先使用余额，不足部分增加负债。以服务端返回的余额/负债为准。
- 不选账户只记收支，不影响账户余额。选择账户后同一笔同时出现在账单和账户明细中，前端不要再创建第二笔账户流水。
- GET /api/entries 及月/年统计包含关联账户的收支；转账不计入收支统计。历史账户收支同样按此规则展示，不迁移或重复生成数据。
- 新增成功刷新账单列表、收支统计、账户列表/详情/明细及资产汇总。账户是否纳入资产汇总仍由已有的关联设置决定。
- 修改使用 PUT /api/entries/{id}，提交完整表单及当前 version，保留或明确更换 accountId；删除使用 DELETE /api/entries/{id}?version=当前版本&confirm=true。服务端自动重算受影响账户。
- 响应日期字段为 entryDate；详情回填时映射到请求的 date。非本人账户返回 404，参数错误返回 400，余额不足或版本冲突返回 409。
- 本仓库不包含实际小程序源码，前端需同步移除账户入口并调整账单表单。

### 新增账户银行菜单

`GET /metadata` 返回 `banks` 数组，每项包含稳定且唯一的 `code` 和展示名称 `name`，数组顺序即展示顺序。银行名单由后端维护；Logo 由前端本地资源维护，缺少对应资源时显示通用银行图标。微信和支付宝由前端默认选中，房贷入口单独展示。

```json
[
  {
    "code": "icbc",
    "name": "工商银行"
  },
  {
    "code": "abc",
    "name": "农业银行"
  },
  {
    "code": "boc",
    "name": "中国银行"
  },
  {
    "code": "ccb",
    "name": "建设银行"
  },
  {
    "code": "cmb",
    "name": "招商银行"
  },
  {
    "code": "comm",
    "name": "交通银行"
  },
  {
    "code": "psbc",
    "name": "邮储银行"
  },
  {
    "code": "spdb",
    "name": "浦发银行"
  },
  {
    "code": "cmbc",
    "name": "民生银行"
  },
  {
    "code": "cib",
    "name": "兴业银行"
  },
  {
    "code": "citic",
    "name": "中信银行"
  },
  {
    "code": "ceb",
    "name": "光大银行"
  },
  {
    "code": "pingan",
    "name": "平安银行"
  },
  {
    "code": "hxb",
    "name": "华夏银行"
  },
  {
    "code": "cgb",
    "name": "广发银行"
  },
  {
    "code": "bob",
    "name": "北京银行"
  },
  {
    "code": "bosc",
    "name": "上海银行"
  },
  {
    "code": "nbcb",
    "name": "宁波银行"
  }
]
```

### 账户弹窗登记与扩展字段

POST /api/accounts 每次保存创建一个账户，同名、同银行允许重复新增；取消弹窗不调用接口。GET /api/accounts/{id} 返回全部登记信息。PUT /api/accounts/{id} 未传字段保留原值，可空字段显式 null 清空；type 不可变更。

信用卡新增 availableCredit（非负，最多两位小数），不参与资产负债计算；billDay、repaymentDay 可为 null 或 1～31，不比较先后。投资账户新增 investmentKind（FUND/STOCK）、holdingValue、investmentCash，期初资产必须精确等于后两项之和。历史投资账户无这些字段时继续保留期初资产。上述投资金额是手动登记信息，不是实时行情。

房贷辅助字段不重复计入负债；实际资产负债使用期初金额及流水。金额接受 JSON 数字或十进制字符串，内部使用整数分及 BigDecimal 精确计算。响应暂沿用 JSON 数字。账户归属校验失败返回 404，参数错误返回 400。此次未增加 Idempotency-Key 支持，客户端应防止重复提交。

已有数据库上线前执行 docs/database/add-account-extensions.sql；新库初始化脚本已包含四个可空扩展列。

### 房贷自动还款（固定月供）

创建账户可提交 `mortgageStartDate`（首期应还日期）、`loanPeriods`（1～1200）、`installmentAmount` 和可选 `remainingLoan`；仍提交 `openingDate`、`openingBalance: 0`、`openingDebt` 以兼容账户接口。后端将登记日作为期初基准，剩余贷款作为期初负债；未填剩余贷款时按计算剩余期数乘月供估算。首期日期与会计期初日期分别保存。

列表、详情返回 `mortgageStartDate`、`repaymentEndDate`、自动计算的 `remainingPeriods` 和与实际 `debt` 一致的 `remainingLoan`。北京时间还款日次日减少一期；月末不足原日期时取月末，下月恢复原日。每日 00:01 重算，账户查询也即时补算，重复执行不会重复扣减。自动扣减仅从启用日开始，历史账户补录起始日不会追扣启用前的月份。

默认已还款：每期按月供减少负债，最低为零，不自动扣其他资产账户、不生成收支流水。它是用户授权的固定月供记账规则，不是银行本金摊销模型。该期（上一还款日之后至本期还款日，含本期日）的转入或收入抵扣本期自动扣减额度，手动流水删除后重新计算。超过月供的手动还款仍按原流水规则处理；跨期补记须使用实际对应还款日期。自动还款不计入收支统计，实际负债及净资产使用重算结果。

启用后不允许修改首期日期、总期数、月供和期初基准，避免重写历史负债。旧账户未补录首期日期则继续原手动模式。上线前执行 `docs/database/add-mortgage-schedule.sql`，再发布后端。

### 信用卡总额度与手动净资产

新增 `creditLimit`（元，非负、最多两位小数，仅信用卡）并在账户列表、详情返回。部分更新省略保留，旧数据为空。若同时有 `availableCredit`，要求剩余额度不大于总额度。额度差不会覆盖手动提交的期初金额。前端净资产默认 `availableCredit - creditLimit`，保存为 `openingBalance=max(net,0)`、`openingDebt=max(-net,0)`。新增数据库迁移 `docs/database/add-credit-limit.sql`。完整示例和房贷调用规则见 [账户接口调用说明](ACCOUNT-API-GUIDE.md)。

### 我的：年度图表

调用 `GET /api/statistics/yearly?year=2026`（不传 bookId 为当前用户统计）。

- 收支折线图：使用 `months`，按 1—12 月展示 `income`、`expense` 两条线，无流水月份为零。
- 支出分类饼图：使用 `expenseCategories`，每项为 `{ "category": "餐饮", "amount": 123.45 }`，金额单位为元，按金额降序排列。空分类合并为“其他”，无支出时返回空数组，页面展示“暂无支出”。
- 分类金额合计等于年度 `expense`；不包含收入、转账或已删除流水。切换年份时同时刷新两个图表。
