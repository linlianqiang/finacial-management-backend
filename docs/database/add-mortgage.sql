-- Existing databases: run once before deploying the updated application.
ALTER TABLE ledger_account
 ADD COLUMN loan_periods INTEGER,
 ADD COLUMN remaining_periods INTEGER,
 ADD COLUMN installment_amount DECIMAL(11,2),
 ADD COLUMN remaining_loan DECIMAL(11,2);
