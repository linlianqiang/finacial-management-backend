package com.youshu.finance;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public final class FinanceModels {
    private FinanceModels() {}
    public enum BookKind { PERSONAL, SHARED }
    public enum AccountType { DEBIT_CARD, CREDIT_CARD, CASH, DIGITAL, INVESTMENT, LIABILITY, RECEIVABLE, MORTGAGE }
    public enum EntryType { INCOME, EXPENSE, TRANSFER }
    public enum Theme { LIGHT, DARK }

    public record CategoryRequest(@NotNull EntryType type, @NotBlank @Size(max=24) String name) {}
    public record BookRequest(@NotBlank @Size(max=20) String name, @NotNull BookKind kind) {}
    public record RenameRequest(@NotBlank @Size(max=30) String name, @Min(1) @Max(31) Integer billDay,
                                @Min(1) @Max(31) Integer repaymentDay) {}
    public record AccountUpdateRequest(@NotBlank @Size(max=30) String name, AccountType type,
            @DecimalMin("0") @DecimalMax("999999999") @Digits(integer=9, fraction=2) BigDecimal openingBalance,
            @DecimalMin("0") @DecimalMax("999999999") @Digits(integer=9, fraction=2) BigDecimal openingDebt,
            LocalDate openingDate, @Min(1) @Max(31) Integer billDay, @Min(1) @Max(31) Integer repaymentDay,
            @Min(1) Integer loanPeriods, @Min(0) Integer remainingPeriods,
            @DecimalMin("0") @Digits(integer=9, fraction=2) BigDecimal installmentAmount,
            @DecimalMin("0") @Digits(integer=9, fraction=2) BigDecimal remainingLoan) {
        public AccountUpdateRequest(String name, AccountType type, BigDecimal openingBalance, BigDecimal openingDebt,
                LocalDate openingDate, Integer billDay, Integer repaymentDay) {
            this(name,type,openingBalance,openingDebt,openingDate,billDay,repaymentDay,null,null,null,null);
        }
    }
    public record AccountRequest(@NotBlank @Size(max=30) String name, @NotNull AccountType type,
            @NotNull @DecimalMin("0") @DecimalMax("999999999") @Digits(integer=9, fraction=2) BigDecimal openingBalance,
            @NotNull @DecimalMin("0") @DecimalMax("999999999") @Digits(integer=9, fraction=2) BigDecimal openingDebt,
            @NotNull LocalDate openingDate, @Min(1) @Max(31) Integer billDay, @Min(1) @Max(31) Integer repaymentDay,
            @Min(1) Integer loanPeriods, @Min(0) Integer remainingPeriods,
            @DecimalMin("0") @Digits(integer=9, fraction=2) BigDecimal installmentAmount,
            @DecimalMin("0") @Digits(integer=9, fraction=2) BigDecimal remainingLoan) {
        public AccountRequest(String name, AccountType type, BigDecimal openingBalance, BigDecimal openingDebt,
                LocalDate openingDate, Integer billDay, Integer repaymentDay) {
            this(name,type,openingBalance,openingDebt,openingDate,billDay,repaymentDay,null,null,null,null);
        }
    }
    public record AccountEntryRequest(@NotNull EntryType type,
            @NotNull @DecimalMin("0.01") @DecimalMax("99999999") @Digits(integer=8, fraction=2) BigDecimal amount,
            @Size(max=100) String note) {}
    public record EntryRequest(String bookId, String accountId, String targetAccountId, @NotNull EntryType type,
            @NotNull @DecimalMin("0.01") @DecimalMax("99999999") @Digits(integer=8, fraction=2) BigDecimal amount,
            @Size(max=24) String category, @NotNull LocalDate date, @Size(max=100) String note,
            @Min(1) Integer version) {}
    public record SettingsRequest(String defaultBookId, @NotNull Theme theme) {}
    public record FeedbackRequest(@NotBlank @Size(min=5,max=500) String content) {}
    public record AcceptRequest(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String token) {}
}
