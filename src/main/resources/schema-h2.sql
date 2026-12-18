CREATE TABLE IF NOT EXISTS app_user (
    id VARCHAR(36) PRIMARY KEY,
    app_id VARCHAR(64) NOT NULL,
    open_id VARCHAR(128) NOT NULL,
    nickname VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_wechat_user UNIQUE (app_id, open_id)
);
CREATE TABLE IF NOT EXISTS auth_session (
    token_hash VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_session_expiry ON auth_session(expires_at);

-- 串行化业务写入，确保成员权限检查、流水及账户余额更新属于同一事务。
CREATE TABLE IF NOT EXISTS finance_lock (id INTEGER PRIMARY KEY);
MERGE INTO finance_lock KEY(id) VALUES (1);
CREATE TABLE IF NOT EXISTS ledger_book (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(20) NOT NULL,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('PERSONAL','SHARED')),
    owner_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE IF NOT EXISTS book_member (
    book_id VARCHAR(36) NOT NULL REFERENCES ledger_book(id),
    user_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    role VARCHAR(16) NOT NULL CHECK (role IN ('OWNER','MEMBER')),
    joined_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY(book_id, user_id)
);
CREATE TABLE IF NOT EXISTS ledger_account (
    id VARCHAR(36) PRIMARY KEY,
    owner_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    name VARCHAR(30) NOT NULL,
    type VARCHAR(24) NOT NULL,
    opening_balance BIGINT NOT NULL CHECK (opening_balance >= 0),
    opening_debt BIGINT NOT NULL CHECK (opening_debt >= 0),
    balance BIGINT NOT NULL CHECK (balance >= 0),
    debt BIGINT NOT NULL CHECK (debt >= 0),
    opening_date DATE NOT NULL,
    credit_limit DECIMAL(11,2),
    available_credit DECIMAL(11,2),
    investment_kind VARCHAR(10),
    holding_value DECIMAL(11,2),
    investment_cash DECIMAL(11,2),
    mortgage_start_date DATE,
    mortgage_effective_date DATE,
    loan_periods INTEGER,
    remaining_periods INTEGER,
    installment_amount DECIMAL(11,2),
    remaining_loan DECIMAL(11,2),
    bill_day INTEGER,
    repayment_day INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE IF NOT EXISTS ledger_entry (
    id VARCHAR(36) PRIMARY KEY,
    book_id VARCHAR(36) REFERENCES ledger_book(id),
    account_id VARCHAR(36) REFERENCES ledger_account(id),
    target_account_id VARCHAR(36) REFERENCES ledger_account(id),
    recorder_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    type VARCHAR(16) NOT NULL CHECK (type IN ('INCOME','EXPENSE','TRANSFER')),
    amount BIGINT NOT NULL CHECK (amount > 0),
    category VARCHAR(24),
    entry_date DATE NOT NULL,
    note VARCHAR(100) NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_entry_book_date ON ledger_entry(book_id, entry_date);
CREATE INDEX IF NOT EXISTS idx_entry_recorder_date ON ledger_entry(recorder_id, entry_date);
CREATE INDEX IF NOT EXISTS idx_entry_account ON ledger_entry(account_id);
CREATE INDEX IF NOT EXISTS idx_entry_target ON ledger_entry(target_account_id);
CREATE TABLE IF NOT EXISTS entry_submission (
    user_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    request_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    entry_id VARCHAR(36) NOT NULL REFERENCES ledger_entry(id),
    PRIMARY KEY(user_id, request_key)
);
CREATE TABLE IF NOT EXISTS book_invitation (
    id VARCHAR(36) PRIMARY KEY,
    book_id VARCHAR(36) NOT NULL REFERENCES ledger_book(id),
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    accepted_by VARCHAR(36) REFERENCES app_user(id),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE IF NOT EXISTS user_preference (
    user_id VARCHAR(36) PRIMARY KEY REFERENCES app_user(id),
    default_book_id VARCHAR(36) REFERENCES ledger_book(id),
    theme VARCHAR(16) NOT NULL DEFAULT 'LIGHT'
);
CREATE TABLE IF NOT EXISTS user_feedback (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    content VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE IF NOT EXISTS finance_audit (
    id VARCHAR(36) PRIMARY KEY,
    book_id VARCHAR(36),
    entity_id VARCHAR(36) NOT NULL,
    actor_id VARCHAR(36) NOT NULL REFERENCES app_user(id),
    action VARCHAR(40) NOT NULL,
    before_json CLOB,
    after_json CLOB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS user_category (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    type VARCHAR(16) NOT NULL,
    name VARCHAR(24) NOT NULL,
    CONSTRAINT uk_user_category UNIQUE (user_id, type, name),
    FOREIGN KEY (user_id) REFERENCES app_user(id)
);

-- Explicit selection overrides; absent rows use the system-account default.
CREATE TABLE IF NOT EXISTS asset_account_selection (
    account_id VARCHAR(36) PRIMARY KEY,
    linked BOOLEAN NOT NULL,
    FOREIGN KEY (account_id) REFERENCES ledger_account(id) ON DELETE CASCADE
);
