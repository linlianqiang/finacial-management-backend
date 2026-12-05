ALTER TABLE ledger_account
 ADD COLUMN available_credit DECIMAL(11,2) NULL,
 ADD COLUMN investment_kind VARCHAR(10) NULL,
 ADD COLUMN holding_value DECIMAL(11,2) NULL,
 ADD COLUMN investment_cash DECIMAL(11,2) NULL;
