-- 手动一次性执行：清空全部测试用户与业务数据，然后执行 schema-mysql.sql 重建。正常启动不执行此脚本。
DROP TABLE IF EXISTS user_category;
DROP TABLE IF EXISTS entry_submission;
DROP TABLE IF EXISTS finance_audit;
DROP TABLE IF EXISTS user_feedback;
DROP TABLE IF EXISTS user_preference;
DROP TABLE IF EXISTS book_invitation;
DROP TABLE IF EXISTS ledger_entry;
DROP TABLE IF EXISTS ledger_account;
DROP TABLE IF EXISTS book_member;
DROP TABLE IF EXISTS ledger_book;
DROP TABLE IF EXISTS auth_session;
DROP TABLE IF EXISTS app_user;
DROP TABLE IF EXISTS finance_lock;
