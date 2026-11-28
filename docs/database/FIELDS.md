# API 数据库字段字典

所有业务原始字段均已在 financial 库创建。金额为整数分，时间为 UTC。以下类型、空值和默认值与建表 SQL 一致。

## app_user（微信用户）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| app_id | appId | `VARCHAR(64) NOT NULL` | 微信应用标识 |
| open_id | openId | `VARCHAR(128) NOT NULL` | 微信用户标识 |
| nickname | nickname | `VARCHAR(64) NOT NULL` | 用户昵称 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |

## auth_session（登录会话）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| token_hash | tokenHash | `VARCHAR(64) PRIMARY KEY` | 令牌 SHA256 哈希 |
| user_id | userId | `VARCHAR(36) NOT NULL` | 用户标识 |
| expires_at | expiresAt | `TIMESTAMP(6) NOT NULL` | 过期时间 UTC |

## finance_lock（业务事务锁）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `INTEGER PRIMARY KEY` | 主键标识 |

## ledger_book（账本）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| name | name | `VARCHAR(20) NOT NULL` | 名称 |
| kind | kind | `VARCHAR(16) NOT NULL CHECK (kind IN ('PERSONAL','SHARED'))` | 账本类型 PERSONAL/SHARED |
| owner_id | ownerId | `VARCHAR(36) NOT NULL` | 创建者用户标识 |
| archived | archived | `BOOLEAN NOT NULL DEFAULT FALSE` | 是否归档 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |

## book_member（账本成员）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| book_id | bookId | `VARCHAR(36) NOT NULL` | 账本标识 |
| user_id | userId | `VARCHAR(36) NOT NULL` | 用户标识 |
| role | role | `VARCHAR(16) NOT NULL CHECK (role IN ('OWNER','MEMBER'))` | 成员角色 OWNER/MEMBER |
| joined_at | joinedAt | `TIMESTAMP(6) NOT NULL` | 加入时间 UTC |

## ledger_account（资产负债账户）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| owner_id | ownerId | `VARCHAR(36) NOT NULL` | 账户所有者用户标识 |
| name | name | `VARCHAR(30) NOT NULL` | 名称 |
| type | type | `VARCHAR(24) NOT NULL` | 业务类型，枚举见 API 文档 |
| opening_balance | openingBalance | `BIGINT NOT NULL CHECK (opening_balance >= 0)` | 期初资产，整数分 |
| opening_debt | openingDebt | `BIGINT NOT NULL CHECK (opening_debt >= 0)` | 期初负债，整数分 |
| balance | balance | `BIGINT NOT NULL CHECK (balance >= 0)` | 当前资产，整数分 |
| debt | debt | `BIGINT NOT NULL CHECK (debt >= 0)` | 当前负债，整数分 |
| opening_date | openingDate | `DATE NOT NULL` | 期初日期 |
| bill_day | billDay | `INTEGER` | 信用卡账单日 1至31 |
| repayment_day | repaymentDay | `INTEGER` | 信用卡还款日 1至31 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |

## ledger_entry（收支转账流水）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| book_id | bookId | `VARCHAR(36)` | 账本标识 |
| account_id | accountId | `VARCHAR(36)` | 来源账户标识 |
| target_account_id | targetAccountId | `VARCHAR(36)` | 目标账户标识 |
| recorder_id | recorderId | `VARCHAR(36) NOT NULL` | 记账用户标识 |
| type | type | `VARCHAR(16) NOT NULL CHECK (type IN ('INCOME','EXPENSE','TRANSFER'))` | 业务类型，枚举见 API 文档 |
| amount | amount | `BIGINT NOT NULL CHECK (amount > 0)` | 流水金额，正整数分 |
| category | category | `VARCHAR(24)` | 收支分类 |
| entry_date | date | `DATE NOT NULL` | 业务日期，对应 API date |
| note | note | `VARCHAR(100) NOT NULL` | 流水备注 |
| deleted | deleted | `BOOLEAN NOT NULL DEFAULT FALSE` | 流水软删除标记 |
| version | version | `INTEGER NOT NULL DEFAULT 1` | 乐观锁版本号 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |
| updated_at | updatedAt | `TIMESTAMP(6) NOT NULL` | 最后修改时间 UTC |

## entry_submission（流水请求幂等记录）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| user_id | userId | `VARCHAR(36) NOT NULL` | 用户标识 |
| request_key | requestKey | `VARCHAR(128) NOT NULL` | 请求幂等键，对应 Idempotency-Key |
| request_hash | requestHash | `VARCHAR(64) NOT NULL` | 请求正文 SHA256 哈希 |
| entry_id | entryId | `VARCHAR(36) NOT NULL` | 流水标识 |

## book_invitation（共享账本邀请）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| book_id | bookId | `VARCHAR(36) NOT NULL` | 账本标识 |
| token_hash | tokenHash | `VARCHAR(64) NOT NULL UNIQUE` | 令牌 SHA256 哈希 |
| status | status | `VARCHAR(16) NOT NULL DEFAULT 'PENDING'` | 业务状态，取值见 API 文档 |
| accepted_by | acceptedBy | `VARCHAR(36)` | 接受邀请的用户标识 |
| expires_at | expiresAt | `TIMESTAMP(6) NOT NULL` | 过期时间 UTC |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |

## user_preference（用户偏好）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| user_id | userId | `VARCHAR(36) PRIMARY KEY` | 用户标识 |
| default_book_id | defaultBookId | `VARCHAR(36)` | 默认账本标识 |
| theme | theme | `VARCHAR(16) NOT NULL DEFAULT 'LIGHT'` | 主题 LIGHT/DARK |

## user_feedback（用户反馈）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| user_id | userId | `VARCHAR(36) NOT NULL` | 用户标识 |
| content | content | `VARCHAR(500) NOT NULL` | 反馈内容 |
| status | status | `VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED'` | 业务状态，取值见 API 文档 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |

## finance_audit（操作审计）

| 数据库字段 | API 字段 | 类型及约束 | 含义 |
| --- | --- | --- | --- |
| id | id | `VARCHAR(36) PRIMARY KEY` | 主键标识 |
| book_id | bookId | `VARCHAR(36)` | 账本标识 |
| entity_id | entityId | `VARCHAR(36) NOT NULL` | 被操作实体标识 |
| actor_id | actorId | `VARCHAR(36) NOT NULL` | 操作人用户标识 |
| action | action | `VARCHAR(40) NOT NULL` | 审计动作 |
| before_json | beforeJson | `LONGTEXT` | 操作前 JSON 快照 |
| after_json | afterJson | `LONGTEXT` | 操作后 JSON 快照 |
| created_at | createdAt | `TIMESTAMP(6) NOT NULL` | 创建时间 UTC |
