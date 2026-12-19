package com.youshu.finance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youshu.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import static com.youshu.finance.FinanceModels.*;

/** All business mutations lock finance_lock inside the same database transaction. */
@Service
@Transactional(readOnly = true)
public class FinanceService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final List<String> EXPENSE = List.of("餐饮", "购物", "日用", "交通", "蔬菜瓜果", "零食", "娱乐", "服饰", "汽车", "书籍", "礼物", "礼金", "借款", "利息");
    private static final List<String> INCOME = List.of("工资", "奖金", "收益", "其他");

    public FinanceService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    private void lock() { db.queryForObject("SELECT id FROM finance_lock WHERE id=1 FOR UPDATE", Integer.class); }
    private String id() { return UUID.randomUUID().toString(); }
    private OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }
    private LocalDate today() { return LocalDate.now(ZONE); }
    private ApiException bad(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message); }
    private ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, "CONFLICT", message); }
    private ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "资源不存在或无权访问"); }
    private void require(boolean condition, String message) { if (!condition) throw bad(message); }

    private List<Map<String,Object>> rows(String sql, Object... args) {
        return db.query(sql, (rs, row) -> {
            Map<String,Object> result = new LinkedHashMap<>();
            for (int i=1; i<=rs.getMetaData().getColumnCount(); i++) {
                String[] words = rs.getMetaData().getColumnLabel(i).toLowerCase(Locale.ROOT).split("_");
                StringBuilder key = new StringBuilder(words[0]);
                for (int j=1; j<words.length; j++) key.append(Character.toUpperCase(words[j].charAt(0))).append(words[j].substring(1));
                Object value = rs.getObject(i);
                if (value instanceof java.sql.Timestamp timestamp) value = timestamp.toInstant().atOffset(ZoneOffset.UTC);
                if (value instanceof Number number && Set.of("archived", "deleted").contains(key.toString())) value = number.intValue() != 0;
                if (value instanceof java.sql.Date date) value = date.toLocalDate();
                if (value instanceof java.sql.Clob clob) value = clob.getSubString(1, (int)clob.length());
                result.put(key.toString(), value);
            }
            return result;
        }, args);
    }

    private Map<String,Object> one(String sql, Object... args) {
        var result = rows(sql, args);
        if (result.isEmpty()) throw missing();
        return result.get(0);
    }
    private long count(String sql, Object... args) { return db.queryForObject(sql, Long.class, args); }
    private long number(Map<String,Object> row, String key) { return ((Number)row.get(key)).longValue(); }
    private String string(Map<String,Object> row, String key) { return (String)row.get(key); }
    private BigDecimal money(long cents) { return BigDecimal.valueOf(cents, 2); }
    private long cents(BigDecimal amount) { return amount.movePointRight(2).longValueExact(); }
    private Map<String,Object> moneyFields(Map<String,Object> row, String... fields) {
        var result = new LinkedHashMap<>(row);
        for (String field : fields) result.put(field, money(number(row, field)));
        return result;
    }

    private Map<String,Object> book(String user, String bookId, boolean write, boolean owner) {
        var book = one("SELECT b.*, m.role FROM ledger_book b JOIN book_member m ON b.id=m.book_id WHERE b.id=? AND m.user_id=?", bookId, user);
        if (owner && !"OWNER".equals(book.get("role"))) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "仅创建者可执行此操作");
        if (write && Boolean.TRUE.equals(book.get("archived"))) throw conflict("账本已归档，请先恢复账本");
        return book;
    }

    private void audit(String user, String bookId, String entity, String action, Object before, Object after) {
        try {
            db.update("INSERT INTO finance_audit(id,book_id,entity_id,actor_id,action,before_json,after_json,created_at) VALUES (?,?,?,?,?,?,?,?)",
                    id(), bookId, entity, user, action, before==null?null:json.writeValueAsString(before), after==null?null:json.writeValueAsString(after), now());
        } catch (JsonProcessingException e) { throw new IllegalStateException("审计记录序列化失败", e); }
    }

    public Map<String,Object> metadata(String user) {
        return Map.of("expenseCategories", categories(user, EntryType.EXPENSE),
                "incomeCategories", categories(user, EntryType.INCOME), "accountTypes", AccountType.values(),
                "bookKinds", BookKind.values(), "entryTypes", EntryType.values(), "currency", "CNY", "timezone", "Asia/Shanghai",
                "banks", List.of(
                    Map.of("code", "icbc", "name", "工商银行"),
                    Map.of("code", "abc", "name", "农业银行"),
                    Map.of("code", "boc", "name", "中国银行"),
                    Map.of("code", "ccb", "name", "建设银行"),
                    Map.of("code", "cmb", "name", "招商银行"),
                    Map.of("code", "comm", "name", "交通银行"),
                    Map.of("code", "psbc", "name", "邮储银行"),
                    Map.of("code", "spdb", "name", "浦发银行"),
                    Map.of("code", "cmbc", "name", "民生银行"),
                    Map.of("code", "cib", "name", "兴业银行"),
                    Map.of("code", "citic", "name", "中信银行"),
                    Map.of("code", "ceb", "name", "光大银行"),
                    Map.of("code", "pingan", "name", "平安银行"),
                    Map.of("code", "hxb", "name", "华夏银行"),
                    Map.of("code", "cgb", "name", "广发银行"),
                    Map.of("code", "bob", "name", "北京银行"),
                    Map.of("code", "bosc", "name", "上海银行"),
                    Map.of("code", "nbcb", "name", "宁波银行")));
    }

    private List<String> categories(String user, EntryType type) {
        List<String> result = new ArrayList<>(type == EntryType.INCOME ? INCOME : EXPENSE);
        result.addAll(db.queryForList("SELECT name FROM user_category WHERE user_id=? AND type=? ORDER BY name",
                String.class, user, type.name()));
        return result;
    }

    @Transactional
    public Map<String,Object> createCategory(String user, CategoryRequest request) {
        lock();
        require(request.type()!=EntryType.TRANSFER, "转账不支持分类");
        String name=request.name().trim();
        require(!name.isBlank(), "分类名称不能为空");
        if(categories(user,request.type()).contains(name)) throw conflict("分类已存在");
        String categoryId=id();
        db.update("INSERT INTO user_category(id,user_id,type,name) VALUES (?,?,?,?)",
                categoryId,user,request.type().name(),name);
        return Map.of("id",categoryId,"type",request.type(),"name",name);
    }

    public List<Map<String,Object>> books(String user, boolean includeArchived) {
        var books = rows("SELECT b.*, m.role FROM ledger_book b JOIN book_member m ON b.id=m.book_id WHERE m.user_id=? "
                + (includeArchived?"":"AND b.archived=FALSE ") + "ORDER BY b.created_at,b.id", user);
        String defaultId = (String)settings(user).get("defaultBookId");
        for (var b : books) {
            String bookId = string(b,"id");
            b.put("isDefault", bookId.equals(defaultId));
            b.put("memberCount", count("SELECT COUNT(*) FROM book_member WHERE book_id=?", bookId));
            b.put("currentMonth", monthlySummary(user, bookId, YearMonth.from(today()).toString()));
        }
        return books;
    }

    public Map<String,Object> bookDetail(String user, String bookId) {
        var result = book(user, bookId, false, false);
        result.put("memberCount", count("SELECT COUNT(*) FROM book_member WHERE book_id=?", bookId));
        result.put("isDefault", bookId.equals(settings(user).get("defaultBookId")));
        result.put("currentMonth", monthlySummary(user, bookId, YearMonth.from(today()).toString()));
        return result;
    }

    @Transactional
    public Map<String,Object> assets(String user) {
        var accounts = allAccounts(user).stream().filter(a -> Boolean.TRUE.equals(a.get("assetLinked"))).toList();
        BigDecimal balance = accounts.stream().map(a -> (BigDecimal)a.get("balance")).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal debt = accounts.stream().map(a -> (BigDecimal)a.get("debt")).reduce(BigDecimal.ZERO, BigDecimal::add);
        return Map.of("totalAssets", balance, "totalDebt", debt, "netAssets", balance.subtract(debt), "accounts", accounts);
    }

    @Transactional
    public void setAssetAccountLinked(String user, String accountId, boolean linked) {
        lock();
        var before = account(user, accountId, true);
        boolean wasLinked = assetLinked(before);
        if (db.update("UPDATE asset_account_selection SET linked=? WHERE account_id=?", linked, accountId) == 0) {
            db.update("INSERT INTO asset_account_selection(account_id,linked) VALUES (?,?)", accountId, linked);
        }
        audit(user, null, accountId, "ASSET_ACCOUNT_LINK", wasLinked, linked);
    }

    private boolean assetLinked(Map<String,Object> account) {
        var selection = db.queryForList("SELECT linked FROM asset_account_selection WHERE account_id=?", Boolean.class, account.get("id"));
        return selection.isEmpty() ? isDefaultAccount(account) : selection.get(0);
    }

    @Transactional
    public Map<String,Object> createBook(String user, BookRequest request) {
        lock();
        String bookId=id();
        db.update("INSERT INTO ledger_book(id,name,kind,owner_id,created_at) VALUES (?,?,?,?,?)", bookId, request.name().trim(), request.kind().name(), user, now());
        db.update("INSERT INTO book_member(book_id,user_id,role,joined_at) VALUES (?,?,'OWNER',?)", bookId, user, now());
        audit(user,bookId,bookId,"BOOK_CREATE",null,request);
        return bookDetail(user,bookId);
    }

    @Transactional
    public Map<String,Object> updateBook(String user, String bookId, BookRequest request) {
        lock();
        var before=book(user,bookId,true,true);
        if (!before.get("kind").equals(request.kind().name())) throw bad("账本类型创建后不可更改");
        db.update("UPDATE ledger_book SET name=? WHERE id=?",request.name().trim(),bookId);
        audit(user,bookId,bookId,"BOOK_UPDATE",before,request);
        return bookDetail(user,bookId);
    }

    @Transactional
    public Map<String,Object> archiveBook(String user, String bookId, boolean archived) {
        lock();
        var before=book(user,bookId,false,true);
        db.update("UPDATE ledger_book SET archived=? WHERE id=?",archived,bookId);
        if (archived) {
            db.update("UPDATE user_preference SET default_book_id=NULL WHERE default_book_id=?",bookId);
            db.update("UPDATE book_invitation SET status='REVOKED' WHERE book_id=? AND status='PENDING'",bookId);
        }
        audit(user,bookId,bookId,archived?"BOOK_ARCHIVE":"BOOK_RESTORE",before,Map.of("archived",archived));
        return bookDetail(user,bookId);
    }

    @Transactional
    public void deleteBook(String user, String bookId, boolean confirm) {
        lock(); require(confirm,"请确认删除账本");
        var before=book(user,bookId,false,true);
        if (count("SELECT COUNT(*) FROM ledger_entry WHERE book_id=?",bookId)>0)
            throw conflict("账本存在历史流水，只能归档");
        db.update("UPDATE user_preference SET default_book_id=NULL WHERE default_book_id=?",bookId);
        db.update("DELETE FROM book_invitation WHERE book_id=?",bookId);
        db.update("DELETE FROM book_member WHERE book_id=?",bookId);
        db.update("DELETE FROM ledger_book WHERE id=?",bookId);
        audit(user,bookId,bookId,"BOOK_DELETE",before,null);
    }

    private String defaultAccountId(String user, String name) {
        return UUID.nameUUIDFromBytes(("default-account:" + user + ":" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private boolean isDefaultAccount(Map<String,Object> row) {
        String user = string(row, "ownerId");
        return List.of("微信", "支付宝").stream()
                .anyMatch(name -> defaultAccountId(user, name).equals(row.get("id")));
    }

    @Transactional
    public void ensureDefaultAccounts(String user) {
        lock();
        for (String name : List.of("微信", "支付宝")) {
            String accountId = defaultAccountId(user, name);
            if (count("SELECT COUNT(*) FROM ledger_account WHERE id=?", accountId) == 0) {
                db.update("INSERT INTO ledger_account(id,owner_id,name,type,opening_balance,opening_debt,balance,debt,opening_date,created_at) VALUES (?,?,?,'DIGITAL',0,0,0,0,?,?)",
                        accountId, user, name, today(), now());
            }
        }
    }

    @Transactional
    public List<Map<String,Object>> allAccounts(String user) {
        ensureDefaultAccounts(user);
        lock();
        refreshMortgages(user);
        return rows("SELECT * FROM ledger_account WHERE owner_id=? ORDER BY created_at,id",user)
                .stream().map(this::accountView).toList();
    }
    private Map<String,Object> accountView(Map<String,Object> row) {
        var result=moneyFields(row,"openingBalance","openingDebt","balance","debt");
        if(row.get("mortgageStartDate")!=null) {
            LocalDate start=(LocalDate)row.get("mortgageStartDate");
            int total=((Number)row.get("loanPeriods")).intValue();
            result.put("repaymentEndDate",start.plusMonths(total-1));
            result.put("remainingPeriods",MortgageSchedule.remaining(start,total,today()));
            result.put("remainingLoan",money(number(row,"debt")));
        }
        result.put("netAssets",money(number(row,"balance")-number(row,"debt")));
        result.put("assetLinked", assetLinked(row));
        result.put("isDefault", isDefaultAccount(row));
        result.put("deletable", !isDefaultAccount(row));
        return result;
    }
    private Map<String,Object> account(String user,String accountId, boolean write) {
        var result=one("SELECT * FROM ledger_account WHERE id=? AND owner_id=?",accountId,user);
        return result;
    }
    @Transactional
    public Map<String,Object> accountDetail(String user,String accountId) {
        lock();
        var row=account(user,accountId,false);
        if(row.get("mortgageStartDate")!=null) recalculate(Set.of(accountId));
        return accountView(account(user,accountId,false));
    }

    private void refreshMortgages(String user) {
        var ids=new HashSet<String>();
        for(var a:rows("SELECT id FROM ledger_account WHERE owner_id=? AND mortgage_start_date IS NOT NULL",user)) ids.add(string(a,"id"));
        recalculate(ids);
    }

    @org.springframework.scheduling.annotation.Scheduled(cron="0 1 0 * * *", zone="Asia/Shanghai")
    @Transactional
    public void settleMortgages() {
        lock();
        var ids=new HashSet<String>();
        for(var a:rows("SELECT id FROM ledger_account WHERE mortgage_start_date IS NOT NULL")) ids.add(string(a,"id"));
        recalculate(ids);
    }


    @Transactional
    public Map<String,Object> saveAccountPayload(String user, String accountId, Map<String,Object> input) {
        lock();
        Map<String,Object> values=new java.util.HashMap<>();
        if(accountId!=null) values.putAll(accountDetail(user,accountId));
        values.putAll(input);
        if(accountId!=null && values.get("mortgageStartDate")!=null) {
            var baseline=account(user,accountId,false);
            for(String field:List.of("openingDebt","openingBalance","openingDate"))
                if(input.containsKey(field)) require(field.equals("openingDate") ? String.valueOf(values.get(field)).equals(String.valueOf(baseline.get(field))) : new BigDecimal(values.get(field).toString()).compareTo((BigDecimal)accountView(baseline).get(field))==0,"自动还款账户不可修改期初基准");
        }
        if(accountId!=null) {
            for(String field:List.of("type","openingDate"))
                if(!input.containsKey(field)) values.put(field,accountDetail(user,accountId).get(field));
        }
        Object name=values.get("name");
        require(name instanceof String && !((String)name).trim().isEmpty() && ((String)name).trim().length()<=30,"账户名称须为 1～30 字");
        values.put("name",((String)name).trim());
        String type=String.valueOf(values.get("type"));
        for(String field:List.of("billDay","repaymentDay","loanPeriods","remainingPeriods")) {
            Object value=values.get(field);
            if(value!=null) require(value.toString().matches("[0-9]+"),field+" 须为整数");
        }
        if(values.get("openingDate")!=null) {
            String date=values.get("openingDate").toString();
            require(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"),"日期须为 YYYY-MM-DD");
            try { LocalDate.parse(date); } catch(java.time.DateTimeException ex) { require(false,"期初日期不合法"); }
        }

        for(String field:List.of("openingBalance","openingDebt","openingDate","type")) require(values.get(field)!=null,field+" 必填");
        for(String field:List.of("creditLimit","availableCredit","holdingValue","investmentCash","openingBalance","openingDebt","installmentAmount","remainingLoan")) {
            if(values.get(field)==null) continue;
            try {
                BigDecimal amount=new BigDecimal(values.get(field).toString());
                require(amount.signum()>=0 && amount.scale()<=2 && amount.compareTo(new BigDecimal("999999999"))<=0,field+" 必须为非负且最多两位小数的金额");
                values.put(field,amount);
            } catch(NumberFormatException ex) { require(false,field+" 金额格式错误"); }
        }
        require(type.equals("CREDIT_CARD") || values.get("availableCredit")==null,"可用额度仅适用于信用卡");
        require(type.equals("CREDIT_CARD") || values.get("creditLimit")==null,"信用卡额度仅适用于信用卡");
        if(values.get("creditLimit")!=null && values.get("availableCredit")!=null)
            require(((BigDecimal)values.get("availableCredit")).compareTo((BigDecimal)values.get("creditLimit"))<=0,"剩余额度不能超过信用卡总额度");
        boolean investment=type.equals("INVESTMENT");
        require(investment || (values.get("investmentKind")==null && values.get("holdingValue")==null && values.get("investmentCash")==null),"投资信息仅适用于投资账户");
        if(investment && (accountId==null || values.get("investmentKind")!=null || values.get("holdingValue")!=null || values.get("investmentCash")!=null)) {
            require(List.of("FUND","STOCK").contains(String.valueOf(values.get("investmentKind"))),"investmentKind 须为 FUND 或 STOCK");
            require(values.get("holdingValue")!=null && values.get("investmentCash")!=null,"持仓市值和账户现金必填");
            require(((BigDecimal)values.get("holdingValue")).add((BigDecimal)values.get("investmentCash")).compareTo((BigDecimal)values.get("openingBalance"))==0,"期初资产必须等于持仓市值加账户现金");
        }
        if(List.of("DEBIT_CARD","CASH","DIGITAL","RECEIVABLE","INVESTMENT").contains(type)) require(((BigDecimal)values.get("openingDebt")).signum()==0,"该账户类型期初负债须为零");
        if(List.of("MORTGAGE","LIABILITY").contains(type)) require(((BigDecimal)values.get("openingBalance")).signum()==0,"该账户类型期初资产须为零");
        LocalDate mortgageStart=null;
        if(values.get("mortgageStartDate")!=null) {
            require(type.equals("MORTGAGE"),"房贷起始还款日仅适用于房贷");
            try { mortgageStart=LocalDate.parse(values.get("mortgageStartDate").toString()); }
            catch(java.time.DateTimeException ex) { throw bad("房贷起始还款日不合法"); }
            int total;
            try { total=Integer.parseInt(String.valueOf(values.get("loanPeriods"))); }
            catch(NumberFormatException ex) { throw bad("贷款期数须为整数"); }
            require(total>0 && total<=1200,"贷款期数须为 1～1200");
            values.put("remainingPeriods",MortgageSchedule.remaining(mortgageStart,total,today()));
            if(accountId==null) {
                values.put("openingDate",today().toString());
                if(values.get("remainingLoan")==null && values.get("installmentAmount")!=null)
                    values.put("remainingLoan",((BigDecimal)values.get("installmentAmount")).multiply(BigDecimal.valueOf((Integer)values.get("remainingPeriods"))));
                require(values.get("remainingLoan")!=null,"剩余贷款必填");
                values.put("openingDebt",values.get("remainingLoan"));
            } else if(input.containsKey("mortgageStartDate") || input.containsKey("loanPeriods") || input.containsKey("installmentAmount")) {
                var old=account(user,accountId,false);
                if(old.get("mortgageStartDate")!=null)
                    require(mortgageStart.equals(old.get("mortgageStartDate")) && values.get("loanPeriods").toString().equals(old.get("loanPeriods").toString()) && ((BigDecimal)values.get("installmentAmount")).compareTo((BigDecimal)old.get("installmentAmount"))==0,"自动还款启用后不可修改还款计划");
            }
        }
        if(type.equals("MORTGAGE")) {
            for(String field:List.of("loanPeriods","remainingPeriods","installmentAmount","remainingLoan"))
                if(accountId==null || input.containsKey(field)) require(values.get(field)!=null,field+" 必填");
        }
        Map<String,Object> core=new java.util.HashMap<>();
        for(String field:List.of("name","type","openingBalance","openingDebt","openingDate","billDay","repaymentDay","loanPeriods","remainingPeriods","installmentAmount","remainingLoan")) core.put(field,values.get(field));
        try {
            if(accountId==null) {
                AccountRequest request=json.convertValue(core,AccountRequest.class);
                validateAccountPayload(request);
                accountId=String.valueOf(createAccount(user,request).get("id"));
            } else {
                AccountUpdateRequest request=json.convertValue(core,AccountUpdateRequest.class);
                validateAccountPayload(request);
                updateAccount(user,accountId,request);
            }
        } catch(IllegalArgumentException ex) { require(false,"账户字段格式或类型不正确"); }
        db.update("UPDATE ledger_account SET credit_limit=?,available_credit=?,investment_kind=?,holding_value=?,investment_cash=? WHERE id=?",
            values.get("creditLimit"),values.get("availableCredit"),values.get("investmentKind"),values.get("holdingValue"),values.get("investmentCash"),accountId);
        if(mortgageStart!=null) db.update("UPDATE ledger_account SET mortgage_start_date=?,mortgage_effective_date=COALESCE(mortgage_effective_date,?) WHERE id=?",mortgageStart,today(),accountId);
        return accountDetail(user,accountId);
    }

    private void validateAccountPayload(Object request) {
        try(var factory=jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var errors=factory.getValidator().validate(request);
            require(errors.isEmpty(),errors.stream().map(e->e.getPropertyPath()+": "+e.getMessage()).sorted().findFirst().orElse("参数错误"));
        }
    }

    @Transactional
    public Map<String,Object> createAccount(String user,AccountRequest request) {
        lock();
        require(!request.openingDate().isAfter(today()),"期初日期不能晚于今天");
        require(request.type()==AccountType.CREDIT_CARD || (request.billDay()==null && request.repaymentDay()==null),"账单日与还款日仅适用于信用卡");
        String accountId=id();
        db.update("INSERT INTO ledger_account(id,owner_id,name,type,opening_balance,opening_debt,balance,debt,opening_date,bill_day,repayment_day,created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                accountId,user,request.name().trim(),request.type().name(),cents(request.openingBalance()),cents(request.openingDebt()),
                cents(request.openingBalance()),cents(request.openingDebt()),request.openingDate(),request.billDay(),request.repaymentDay(),now());
        saveMortgage(accountId,request.type().name(),request.loanPeriods(),request.remainingPeriods(),request.installmentAmount(),request.remainingLoan());
        audit(user,null,accountId,"ACCOUNT_CREATE",null,request);
        return accountDetail(user,accountId);
    }

    @Transactional
    public Map<String,Object> updateAccount(String user,String accountId,AccountUpdateRequest request) {
        lock(); var before=account(user,accountId,true);
        require("CREDIT_CARD".equals(before.get("type")) || (request.billDay()==null && request.repaymentDay()==null),"账单日与还款日仅适用于信用卡");
        require(request.type()==null || request.type().name().equals(before.get("type")), "账户类型不可修改");
        LocalDate openingDate=request.openingDate()==null ? (LocalDate)before.get("openingDate") : request.openingDate();
        require(!openingDate.isAfter(today()), "期初日期不能晚于今天");
        require(count("SELECT COUNT(*) FROM ledger_entry WHERE deleted=FALSE AND (account_id=? OR target_account_id=?) AND entry_date<?",
                accountId,accountId,openingDate)==0, "期初日期不能晚于已有流水日期");
        long balance=request.openingBalance()==null ? number(before,"openingBalance") : cents(request.openingBalance());
        long debt=request.openingDebt()==null ? number(before,"openingDebt") : cents(request.openingDebt());
        db.update("UPDATE ledger_account SET name=?,opening_balance=?,opening_debt=?,opening_date=?,bill_day=?,repayment_day=? WHERE id=?",
                request.name().trim(),balance,debt,openingDate,request.billDay(),request.repaymentDay(),accountId);
        saveMortgage(accountId,string(before,"type"),request.loanPeriods(),request.remainingPeriods(),request.installmentAmount(),request.remainingLoan());
        recalculate(Set.of(accountId));
        audit(user,null,accountId,"ACCOUNT_UPDATE",accountView(before),request);
        return accountDetail(user,accountId);
    }

    private void saveMortgage(String accountId, String type, Integer periods, Integer remaining,
                              BigDecimal installment, BigDecimal loan) {
        if (!"MORTGAGE".equals(type)) {
            require(periods==null && remaining==null && installment==null && loan==null,"贷款信息仅适用于房贷账户");
            return;
        }
        var current=one("SELECT * FROM ledger_account WHERE id=?",accountId);
        if(periods==null) periods=(Integer)current.get("loanPeriods");
        if(remaining==null) remaining=(Integer)current.get("remainingPeriods");
        if(installment==null) installment=(BigDecimal)current.get("installmentAmount");
        if(loan==null) loan=(BigDecimal)current.get("remainingLoan");
        if(periods==null && remaining==null && installment==null && loan==null) return;
        require(periods!=null && remaining!=null && installment!=null && loan!=null,"房贷账户必须填写贷款期数、剩余期数、每期还款额和剩余总贷款");
        require(periods>0 && remaining>=0 && remaining<=periods,"剩余期数须在零和贷款期数之间");
        require(installment.signum()>=0 && loan.signum()>=0,"贷款金额不能为负数");
        db.update("UPDATE ledger_account SET loan_periods=?,remaining_periods=?,installment_amount=?,remaining_loan=? WHERE id=?",
                periods,remaining,installment,loan,accountId);
    }

    @Transactional
    public void deleteAccount(String user,String accountId,boolean confirm) {
        lock(); require(confirm,"请确认删除账户");
        var before=account(user,accountId,true);
        if (isDefaultAccount(before)) throw conflict("默认账户不可删除");
        if(count("SELECT COUNT(*) FROM ledger_entry WHERE account_id=? OR target_account_id=?",accountId,accountId)>0) throw conflict("账户存在历史流水，不可删除");
        db.update("DELETE FROM ledger_account WHERE id=?",accountId);
        audit(user,null,accountId,"ACCOUNT_DELETE",accountView(before),null);
    }

    private void validateEntry(String user,EntryRequest r) {
        require(!r.date().isAfter(today()),"流水日期不能晚于今天");
        if(r.bookId()!=null) book(user,r.bookId(),true,false);
        if(r.accountId()!=null) {
            var source=account(user,r.accountId(),true);
            require(!r.date().isBefore((LocalDate)source.get("openingDate")),"流水日期不能早于账户期初日期");
        }
        if(r.type()==EntryType.TRANSFER) {
            require(r.accountId()!=null && r.targetAccountId()!=null,"转账必须指定转出及转入账户");
            require(!r.accountId().equals(r.targetAccountId()),"转入和转出账户不能相同");
            require(r.category()==null,"转账不使用收支分类");
            var target=account(user,r.targetAccountId(),true);
            require(!r.date().isBefore((LocalDate)target.get("openingDate")),"流水日期不能早于转入账户期初日期");
        } else {
            require(r.targetAccountId()==null,"收支流水不能设置转入账户");
            require(r.category()!=null && (categories(user,r.type()).contains(r.category()) || (r.type()==EntryType.EXPENSE && Set.of("日用品","其他").contains(r.category()))),"请选择对应收支类型的有效分类");
        }
    }

    private Map<String,Object> entryRaw(String entryId) { return one("SELECT * FROM ledger_entry WHERE id=? AND deleted=FALSE",entryId); }
    private void entryPermission(String user,Map<String,Object> entry,boolean write) {
        String bookId=string(entry,"bookId");
        boolean recorder=user.equals(entry.get("recorderId"));
        if(bookId==null) { if(!recorder) throw missing(); return; }
        var sourceBook=book(user,bookId,write,false);
        if(write && !recorder && !"OWNER".equals(sourceBook.get("role"))) throw new ApiException(HttpStatus.FORBIDDEN,"FORBIDDEN","成员只能修改自己的流水");
        if(write && entry.get("accountId")!=null) account(user,string(entry,"accountId"),true);
        if(write && entry.get("targetAccountId")!=null) account(user,string(entry,"targetAccountId"),true);
    }

    private Map<String,Object> entryView(Map<String,Object> entry) { return moneyFields(entry,"amount"); }
    public Map<String,Object> entryDetail(String user,String entryId) {
        var entry=entryRaw(entryId);
        entryPermission(user,entry,false);
        redactEntry(user,entry);
        return entryView(entry);
    }

    private void redactEntry(String user,Map<String,Object> e) {
        if(e.get("accountId")!=null && count("SELECT COUNT(*) FROM ledger_account WHERE id=? AND owner_id=?",e.get("accountId"),user)==0) {
            e.put("accountId",null); e.put("accountName",null);
        }
        if(e.get("targetAccountId")!=null && count("SELECT COUNT(*) FROM ledger_account WHERE id=? AND owner_id=?",e.get("targetAccountId"),user)==0)
            e.put("targetAccountId",null);
    }

    // Recalculate affected accounts from their opening amounts and active entries.
    // This avoids reversing credit-card allocations incorrectly after later repayments.
    private void recalculate(Collection<String> accountIds) {
        for(String accountId: new TreeSet<>(accountIds)) {
            var a=one("SELECT * FROM ledger_account WHERE id=?",accountId);
            long balance=number(a,"openingBalance"), debt=number(a,"openingDebt");
            boolean debtType=Set.of("CREDIT_CARD","LIABILITY","MORTGAGE").contains(a.get("type"));
            var entries=rows("SELECT * FROM ledger_entry WHERE deleted=FALSE AND (account_id=? OR target_account_id=?) ORDER BY entry_date,created_at,id",accountId,accountId);
            if(a.get("mortgageStartDate")!=null) {
                LocalDate start=(LocalDate)a.get("mortgageStartDate");
                LocalDate opening=(LocalDate)a.get("mortgageEffectiveDate");
                if(opening==null) opening=(LocalDate)a.get("openingDate");
                int total=((Number)a.get("loanPeriods")).intValue();
                long installment=cents((BigDecimal)a.get("installmentAmount"));
                var automatic=new ArrayList<Map<String,Object>>();
                for(int i=0;i<total;i++) {
                    LocalDate due=start.plusMonths(i);
                    if(due.isBefore(opening) || !due.isBefore(today())) continue;
                    LocalDate previous=i==0?start.minusMonths(1):start.plusMonths(i-1);
                    long manual=0;
                    for(var e:entries) {
                        LocalDate date=(LocalDate)e.get("entryDate");
                        if(date.isAfter(previous) && !date.isAfter(due) && (accountId.equals(e.get("targetAccountId")) || "INCOME".equals(e.get("type"))))
                            manual=Math.addExact(manual,number(e,"amount"));
                    }
                    automatic.add(new HashMap<>(Map.of("entryDate",due,"amount",Math.max(0,installment-manual),"type","AUTO_MORTGAGE")));
                }
                entries.addAll(automatic);
                entries.sort(Comparator.comparing(e->(LocalDate)e.get("entryDate")));
            }
            for(var e:entries) {
                if("AUTO_MORTGAGE".equals(e.get("type"))) { debt=Math.max(0,debt-number(e,"amount")); continue; }
                long amount=number(e,"amount");
                boolean incoming=accountId.equals(e.get("targetAccountId")) || "INCOME".equals(e.get("type"));
                if(incoming) {
                    long repayment=debtType?Math.min(debt,amount):0;
                    debt-=repayment; balance=Math.addExact(balance,amount-repayment);
                } else {
                    if(!debtType && balance<amount) throw conflict("账户余额不足或历史时点余额不足，请先补充对应日期之前的收入");
                    long paid=Math.min(balance,amount); balance-=paid; debt=Math.addExact(debt,amount-paid);
                }
            }
            db.update("UPDATE ledger_account SET balance=?,debt=? WHERE id=?",balance,debt,accountId);
        }
    }

    private Set<String> affected(Map<String,Object> entry) {
        Set<String> result=new HashSet<>();
        if(entry.get("accountId")!=null) result.add(string(entry,"accountId"));
        if(entry.get("targetAccountId")!=null) result.add(string(entry,"targetAccountId"));
        return result;
    }

    private void entryAudit(String user,String entryId,String action,Map<String,Object> before,Map<String,Object> after) {
        Set<String> books=new HashSet<>();
        for(var snapshot:Arrays.asList(before,after)) if(snapshot!=null) {
            if(snapshot.get("bookId")!=null) books.add(string(snapshot,"bookId"));
        }
        if(books.isEmpty()) books.add(null);
        for(String bookId:books) audit(user,bookId,entryId,action,before==null?null:entryView(before),after==null?null:entryView(after));
    }

    @Transactional
    public Map<String,Object> createEntry(String user,EntryRequest r,String requestKey) {
        lock();
        String requestHash=null;
        if(requestKey!=null) {
            require(requestKey.matches("[A-Za-z0-9_-]{8,128}"),"Idempotency-Key 应为 8—128 位字母、数字、下划线或短横线");
            try { requestHash=hash(json.writeValueAsString(r)); } catch(JsonProcessingException ex) { throw new IllegalStateException(ex); }
            var submissions=rows("SELECT request_hash,entry_id FROM entry_submission WHERE user_id=? AND request_key=?",user,requestKey);
            if(!submissions.isEmpty()) {
                var submission=submissions.get(0);
                if(!requestHash.equals(submission.get("requestHash"))) throw conflict("同一 Idempotency-Key 不能用于不同请求");
                return entryDetail(user,string(submission,"entryId"));
            }
        }
        validateEntry(user,r);
        String entryId=id();
        db.update("INSERT INTO ledger_entry(id,book_id,account_id,target_account_id,recorder_id,type,amount,category,entry_date,note,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                entryId,r.bookId(),r.accountId(),r.targetAccountId(),user,r.type().name(),cents(r.amount()),r.category(),r.date(),r.note()==null?"":r.note(),now(),now());
        var entry=entryRaw(entryId); recalculate(affected(entry));
        if(requestKey!=null) db.update("INSERT INTO entry_submission(user_id,request_key,request_hash,entry_id) VALUES (?,?,?,?)",user,requestKey,requestHash,entryId);
        entryAudit(user,entryId,"ENTRY_CREATE",null,entry);
        return entryView(entry);
    }

    @Transactional
    public Map<String,Object> updateEntry(String user,String entryId,EntryRequest r) {
        lock(); var before=entryRaw(entryId); entryPermission(user,before,true);
        require(r.version()!=null,"修改流水必须传入当前 version");
        if(number(before,"version")!=r.version()) throw conflict("流水已被修改，请刷新后重试");
        // Keep recorder and book ownership immutable; unassigned records can be assigned by their recorder.
        require(Objects.equals(before.get("bookId"),r.bookId()) || (before.get("bookId")==null && user.equals(before.get("recorderId"))),"已归属流水不可迁移到账本之外");
        validateEntry(user,r);
        db.update("UPDATE ledger_entry SET book_id=?,account_id=?,target_account_id=?,type=?,amount=?,category=?,entry_date=?,note=?,version=version+1,updated_at=? WHERE id=?",
                r.bookId(),r.accountId(),r.targetAccountId(),r.type().name(),cents(r.amount()),r.category(),r.date(),r.note()==null?"":r.note(),now(),entryId);
        var after=entryRaw(entryId); var affected=affected(before); affected.addAll(affected(after)); recalculate(affected);
        entryAudit(user,entryId,"ENTRY_UPDATE",before,after);
        return entryView(after);
    }

    @Transactional
    public void deleteEntry(String user,String entryId,int version,boolean confirm) {
        lock(); require(confirm,"请确认删除流水"); var before=entryRaw(entryId); entryPermission(user,before,true);
        if(number(before,"version")!=version) throw conflict("流水已被修改，请刷新后重试");
        db.update("UPDATE ledger_entry SET deleted=TRUE,version=version+1,updated_at=? WHERE id=?",now(),entryId);
        recalculate(affected(before)); entryAudit(user,entryId,"ENTRY_DELETE",before,null);
    }

    private YearMonth month(String value) {
        try {
            var result=YearMonth.parse(value);
            require(result.getYear()>=1900 && result.getYear()<=9999,"年份范围为 1900—9999");
            return result;
        } catch (DateTimeException e) { throw bad("月份格式应为 yyyy-MM"); }
    }

    private record Scope(String sql, List<Object> args) {}
    private Scope scope(String user,String bookId,boolean unassigned) {
        if(bookId!=null) {
            require(!unassigned,"bookId 与 unassigned 不能同时设置"); book(user,bookId,false,false);
            // Accounts are independent; only explicit book attribution determines this scope.
            return new Scope("e.deleted=FALSE AND e.book_id=?",List.of(bookId));
        }
        return new Scope("e.deleted=FALSE AND e.recorder_id=? AND " + (unassigned?"e.book_id IS NULL":"(e.book_id IS NULL OR EXISTS (SELECT 1 FROM book_member m WHERE m.book_id=e.book_id AND m.user_id=?))"),
                unassigned?List.of(user):List.of(user,user));
    }

    public Map<String,Object> entries(String user,String bookId,String month,boolean unassigned,int page,int size) {
        return entriesForAccount(user,bookId,month,unassigned,page,size,null);
    }

    public Map<String,Object> accountEntries(String user,String accountId,String month,int page,int size) {
        account(user,accountId,false);
        return entriesForAccount(user,null,month,false,page,size,accountId);
    }

    private Map<String,Object> entriesForAccount(String user,String bookId,String month,boolean unassigned,int page,int size,String accountId) {
        require(page>=1 && page<=1000000 && size>=1 && size<=100,"page 从 1 开始，size 为 1—100");
        var scope=accountId==null ? scope(user,bookId,unassigned) : new Scope("e.deleted=FALSE AND e.recorder_id=?",List.of(user)); String where=scope.sql(); var args=new ArrayList<>(scope.args());
        if(accountId!=null) { where+=" AND (e.account_id=? OR e.target_account_id=?)"; args.add(accountId); args.add(accountId); }
        if(month!=null) { var ym=month(month); where+=" AND e.entry_date>=? AND e.entry_date<?"; args.add(ym.atDay(1)); args.add(ym.plusMonths(1).atDay(1)); }
        long total=count("SELECT COUNT(*) FROM ledger_entry e WHERE "+where,args.toArray());
        args.add(size); args.add((page-1)*size);
        var result=rows("SELECT e.*,u.nickname AS recorder_name,b.name AS book_name,a.name AS account_name FROM ledger_entry e JOIN app_user u ON e.recorder_id=u.id LEFT JOIN ledger_book b ON b.id=e.book_id LEFT JOIN ledger_account a ON a.id=e.account_id WHERE "
                +where+" ORDER BY e.entry_date DESC,e.created_at DESC,e.id DESC LIMIT ? OFFSET ?",args.toArray());
        // Shared book access never grants access to another user's private accounts.
        for(var e:result) redactEntry(user,e);
        return Map.of("items",result.stream().map(this::entryView).toList(),"total",total,"page",page,"size",size);
    }

    private Map<String,Object> summary(String user,String bookId,LocalDate start,LocalDate end) {
        var scope=scope(user,bookId,false); var args=new ArrayList<>(scope.args()); args.add(start); args.add(end);
        var row=one("SELECT COALESCE(SUM(CASE WHEN e.type='INCOME' THEN e.amount ELSE 0 END),0) AS income, COALESCE(SUM(CASE WHEN e.type='EXPENSE' THEN e.amount ELSE 0 END),0) AS expense, COUNT(*) AS entry_count FROM ledger_entry e WHERE "
                +scope.sql()+" AND e.entry_date>=? AND e.entry_date<? AND e.type<>'TRANSFER'",args.toArray());
        var result=moneyFields(row,"income","expense"); result.put("net",money(number(row,"income")-number(row,"expense"))); return result;
    }

    public Map<String,Object> monthlySummary(String user,String bookId,String month) {
        var ym=month(month); var result=summary(user,bookId,ym.atDay(1),ym.plusMonths(1).atDay(1)); result.put("month",ym.toString()); return result;
    }
    public Map<String,Object> yearlySummary(String user,String bookId,int year) {
        require(year>=1900 && year<=9998,"年份范围为 1900—9998");
        var result=summary(user,bookId,LocalDate.of(year,1,1),LocalDate.of(year+1,1,1));
        List<Map<String,Object>> months=new ArrayList<>();
        for(int m=1;m<=12;m++) months.add(monthlySummary(user,bookId,YearMonth.of(year,m).toString()));
        var scope=scope(user,bookId,false);
        var args=new ArrayList<>(scope.args());
        args.add(LocalDate.of(year,1,1)); args.add(LocalDate.of(year+1,1,1));
        var categories=rows("SELECT COALESCE(NULLIF(TRIM(e.category),''),'其他') AS category, SUM(e.amount) AS amount FROM ledger_entry e WHERE "
                +scope.sql()+" AND e.entry_date>=? AND e.entry_date<? AND e.type='EXPENSE' GROUP BY COALESCE(NULLIF(TRIM(e.category),''),'其他') ORDER BY amount DESC, category",args.toArray());
        result.put("expenseCategories",categories.stream().map(row -> moneyFields(row,"amount")).toList());
        result.put("year",year); result.put("months",months); return result;
    }

    public Map<String,Object> settings(String user) {
        var settings=rows("SELECT default_book_id,theme FROM user_preference WHERE user_id=?",user);
        if(!settings.isEmpty()) return settings.get(0);
        Map<String,Object> defaults=new LinkedHashMap<>(); defaults.put("defaultBookId",null); defaults.put("theme","LIGHT"); return defaults;
    }

    @Transactional
    public Map<String,Object> updateSettings(String user,SettingsRequest r) {
        lock(); if(r.defaultBookId()!=null) book(user,r.defaultBookId(),true,false);
        if(count("SELECT COUNT(*) FROM user_preference WHERE user_id=?",user)==0) db.update("INSERT INTO user_preference(user_id,default_book_id,theme) VALUES (?,?,?)",user,r.defaultBookId(),r.theme().name());
        else db.update("UPDATE user_preference SET default_book_id=?,theme=? WHERE user_id=?",r.defaultBookId(),r.theme().name(),user);
        return settings(user);
    }

    public List<Map<String,Object>> members(String user,String bookId) {
        book(user,bookId,false,false);
        return rows("SELECT m.user_id,u.nickname,m.role,m.joined_at FROM book_member m JOIN app_user u ON m.user_id=u.id WHERE m.book_id=? ORDER BY m.role DESC,m.joined_at",bookId);
    }

    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    @Transactional
    public Map<String,Object> invite(String user,String bookId) {
        lock(); book(user,bookId,true,true);
        byte[] bytes=new byte[32]; new SecureRandom().nextBytes(bytes); String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String invitationId=id(); var expiresAt=now().plusDays(7);
        db.update("INSERT INTO book_invitation(id,book_id,token_hash,expires_at,created_at) VALUES (?,?,?,?,?)",invitationId,bookId,hash(token),expiresAt,now());
        audit(user,bookId,invitationId,"INVITE_CREATE",null,Map.of("expiresAt",expiresAt));
        return Map.of("id",invitationId,"bookId",bookId,"token",token,"expiresAt",expiresAt,"status","PENDING");
    }

    public List<Map<String,Object>> invitations(String user,String bookId) {
        book(user,bookId,false,true);
        return rows("SELECT id,book_id,CASE WHEN status='PENDING' AND expires_at<=CURRENT_TIMESTAMP THEN 'EXPIRED' ELSE status END AS status,accepted_by,expires_at,created_at FROM book_invitation WHERE book_id=? ORDER BY created_at DESC",bookId);
    }

    public Map<String,Object> invitationPreview(String token) {
        var invitation=one("SELECT i.id,i.book_id,b.name AS book_name,i.status,i.expires_at FROM book_invitation i JOIN ledger_book b ON b.id=i.book_id WHERE i.token_hash=? AND b.archived=FALSE",hash(token));
        if(!"PENDING".equals(invitation.get("status")) || !((OffsetDateTime)invitation.get("expiresAt")).isAfter(now())) throw conflict("邀请已失效");
        return invitation;
    }

    @Transactional
    public Map<String,Object> accept(String user,String token) {
        lock(); var invitation=invitationPreview(token); String bookId=string(invitation,"bookId");
        if(count("SELECT COUNT(*) FROM book_member WHERE book_id=? AND user_id=?",bookId,user)>0) throw conflict("你已经是该账本成员");
        db.update("INSERT INTO book_member(book_id,user_id,role,joined_at) VALUES (?,?,'MEMBER',?)",bookId,user,now());
        db.update("UPDATE book_invitation SET status='ACCEPTED',accepted_by=? WHERE id=?",user,invitation.get("id"));
        audit(user,bookId,string(invitation,"id"),"INVITE_ACCEPT",null,Map.of("userId",user));
        return bookDetail(user,bookId);
    }

    @Transactional
    public void revoke(String user,String bookId,String invitationId) {
        lock(); book(user,bookId,false,true);
        var before=one("SELECT id,status FROM book_invitation WHERE id=? AND book_id=?",invitationId,bookId);
        if(!"PENDING".equals(before.get("status"))) throw conflict("仅待接受的邀请可以撤销");
        db.update("UPDATE book_invitation SET status='REVOKED' WHERE id=?",invitationId);
        audit(user,bookId,invitationId,"INVITE_REVOKE",before,null);
    }

    @Transactional
    public void removeMember(String user,String bookId,String memberId) {
        lock(); book(user,bookId,true,!user.equals(memberId));
        var member=one("SELECT * FROM book_member WHERE book_id=? AND user_id=?",bookId,memberId);
        if("OWNER".equals(member.get("role"))) throw conflict("创建者不能退出或被移除");
        db.update("DELETE FROM book_member WHERE book_id=? AND user_id=?",bookId,memberId);
        db.update("UPDATE user_preference SET default_book_id=NULL WHERE user_id=? AND default_book_id=?",memberId,bookId);
        audit(user,bookId,memberId,"MEMBER_REMOVE",member,null);
    }

    public Map<String,Object> audits(String user,String bookId,int page,int size) {
        book(user,bookId,false,true); require(page>=1 && page<=1000000 && size>=1 && size<=100,"分页参数不正确");
        var items=rows("SELECT * FROM finance_audit WHERE book_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",bookId,size,(page-1)*size);
        for(var item:items) for(String field:List.of("beforeJson","afterJson")) {
            Object value=item.remove(field);
            if(value!=null) {
                try {
                    Map<String,Object> snapshot=json.readValue(value.toString(),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>() {});
                    if(item.get("action").toString().startsWith("ENTRY_")) redactEntry(user,snapshot);
                    item.put(field.equals("beforeJson")?"before":"after",snapshot);
                } catch(JsonProcessingException ex) { throw new IllegalStateException("审计记录格式异常",ex); }
            }
        }
        return Map.of("items",items,
                "total",count("SELECT COUNT(*) FROM finance_audit WHERE book_id=?",bookId),"page",page,"size",size);
    }

    @Transactional
    public Map<String,Object> feedback(String user,FeedbackRequest r) {
        lock(); require(r.content().trim().length()>=5,"反馈内容至少 5 个有效字符"); String feedbackId=id();
        db.update("INSERT INTO user_feedback(id,user_id,content,created_at) VALUES (?,?,?,?)",feedbackId,user,r.content().trim(),now());
        return one("SELECT id,content,status,created_at FROM user_feedback WHERE id=?",feedbackId);
    }

    public Map<String,Object> feedbackList(String user,int page,int size) {
        require(page>=1 && page<=1000000 && size>=1 && size<=100,"分页参数不正确");
        return Map.of("items",rows("SELECT id,content,status,created_at FROM user_feedback WHERE user_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",user,size,(page-1)*size),
                "total",count("SELECT COUNT(*) FROM user_feedback WHERE user_id=?",user),"page",page,"size",size);
    }
}
