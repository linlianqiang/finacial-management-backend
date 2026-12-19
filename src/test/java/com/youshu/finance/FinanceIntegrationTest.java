package com.youshu.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youshu.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static com.youshu.finance.FinanceModels.*;

@SpringBootTest(properties={"spring.sql.init.schema-locations=classpath:schema-h2.sql", "spring.datasource.username=sa", "spring.datasource.url=jdbc:h2:mem:finance-test;DB_CLOSE_DELAY=-1", "logging.level.root=WARN", "debug=false"})
@AutoConfigureMockMvc
class FinanceIntegrationTest {
    @Autowired FinanceService service;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private static final LocalDate DATE=LocalDate.of(2026,1,1);

    @BeforeEach
    void setup() throws Exception {
        for(String table:List.of("user_category","entry_submission","finance_audit","user_feedback","user_preference","book_invitation","ledger_entry","ledger_account","book_member","ledger_book","auth_session","app_user")) db.update("DELETE FROM "+table);
        for(String user:List.of("owner","member","stranger")) {
            db.update("INSERT INTO app_user(id,app_id,open_id,nickname,created_at) VALUES (?,'test',?,?,?)",user,user,user,OffsetDateTime.now());
            String token=token(user);
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
            db.update("INSERT INTO auth_session(token_hash,user_id,expires_at) VALUES (?,?,?)",hash,user,OffsetDateTime.now().plusDays(1));
        }
    }
    @Test
    void creditLimitPersistsAndManualNetAssetsWin() {
        var input=new HashMap<String,Object>(Map.of("name","信用卡","type","CREDIT_CARD","openingDate",DATE.toString(),"openingBalance",0,"openingDebt",1500,"creditLimit","10000.00","availableCredit","8000.00"));
        var created=service.saveAccountPayload("owner",null,input);
        String id=created.get("id").toString();
        money(created,"creditLimit","10000");
        money(created,"netAssets","-1500");
        var updated=service.saveAccountPayload("owner",id,Map.of("name","新名称"));
        money(updated,"creditLimit","10000");
        money(updated,"debt","1500");
        status(()->service.saveAccountPayload("owner",id,Map.of("availableCredit",10001)),400);
        status(()->service.saveAccountPayload("owner",id,Map.of("creditLimit",-1)),400);
        input.put("type","CASH");input.put("openingDebt",0);input.remove("availableCredit");
        status(()->service.saveAccountPayload("owner",null,input),400);
    }

    @Test
    void mortgageAutomaticallyReducesDebtWithoutDoubleCountingManualPayment() {
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate due=today.minusDays(1);
        var input=new HashMap<String,Object>(Map.of("name","房贷","type","MORTGAGE","openingDate",today.toString(),"openingBalance",0,"openingDebt",300,"mortgageStartDate",due.toString(),"loanPeriods",4,"installmentAmount",100));
        var created=service.saveAccountPayload("owner",null,input);
        String id=created.get("id").toString();
        money(created,"debt","300");
        assertThat(created.get("remainingPeriods")).isEqualTo(3);
        db.update("UPDATE ledger_account SET opening_date=?,mortgage_effective_date=? WHERE id=?",due,due,id);
        money(service.accountDetail("owner",id),"debt","200");
        money(service.accountDetail("owner",id),"debt","200");
        service.createEntry("owner",new EntryRequest(null,id,null,EntryType.INCOME,new BigDecimal("40"),"其他",due,null,null),null);
        money(service.accountDetail("owner",id),"debt","200");
        service.settleMortgages();
        money(service.accountDetail("owner",id),"remainingLoan","200");
    }

    @Test
    void mortgageMonthEndAndDueDayBoundaries() {
        LocalDate start=LocalDate.of(2024,1,31);
        assertThat(MortgageSchedule.remaining(start,3,LocalDate.of(2024,2,29))).isEqualTo(2);
        assertThat(MortgageSchedule.remaining(start,3,LocalDate.of(2024,3,1))).isEqualTo(1);
        assertThat(MortgageSchedule.remaining(start,3,LocalDate.of(2024,3,31))).isEqualTo(1);
        assertThat(MortgageSchedule.remaining(start,3,LocalDate.of(2024,4,1))).isZero();
    }

    @Test
    void accountExtensionsRoundTripAndPartialUpdate() throws Exception {
        var input=new HashMap<String,Object>(Map.of("name","信用卡","type","CREDIT_CARD","openingDate",DATE.toString(),"openingBalance",0,"openingDebt","8000.00","availableCredit","22000.00","billDay",10,"repaymentDay",28));
        var first=service.saveAccountPayload("owner",null,input);
        String id=first.get("id").toString();
        assertThat(service.saveAccountPayload("owner",null,input).get("id")).isNotEqualTo(id);
        var update=new HashMap<String,Object>(); update.put("billDay",null);
        var result=service.saveAccountPayload("owner",id,update);
        assertThat(result.get("billDay")).isNull();
        assertThat(result.get("repaymentDay")).isEqualTo(28);
        assertThat(result.get("availableCredit").toString()).isEqualTo("22000.00");
        money(result,"debt","8000"); money(result,"balance","0");
        http("stranger","GET","/api/accounts/"+id,null,404);
        var fund=new HashMap<String,Object>(Map.of("name","基金","type","INVESTMENT","openingDate",DATE.toString(),"openingBalance","28000","openingDebt",0,"investmentKind","FUND","holdingValue","25000","investmentCash","3000"));
        var saved=service.saveAccountPayload("owner",null,fund);
        assertThat(service.accountDetail("owner",saved.get("id").toString()).get("investmentKind")).isEqualTo("FUND");
        fund.put("openingBalance","28001");
        status(()->service.saveAccountPayload("owner",null,fund),400);
        input.put("availableCredit","0.001");
        status(()->service.saveAccountPayload("owner",null,input),400);
    }

    @Test
    void billsUpdateAccountsAndRemainVisible() throws Exception {
        String a=account(null,AccountType.CASH,"100","0");
        http("owner","POST","/api/entries",
                Map.of("accountId",a,"type","INCOME","amount",20,"category","其他","date",DATE.toString()),200);
        http("owner","POST","/api/entries",
                Map.of("accountId",a,"type","EXPENSE","amount",5,"category","其他","date",DATE.toString()),200);
        money(service.accountDetail("owner",a),"balance","115");
        assertThat(service.accountEntries("owner",a,null,1,20).get("total")).isEqualTo(2L);
        assertThat(service.entries("owner",null,null,false,1,20).get("total")).isEqualTo(2L);
        http("member","POST","/api/entries",
                Map.of("accountId",a,"type","INCOME","amount",1,"category","其他","date",DATE.toString()),404);
    }

    @Test
    void mortgageFieldsAreStoredAndValidated() {
        var mortgage=service.createAccount("owner",new AccountRequest("房贷",AccountType.MORTGAGE,
                BigDecimal.ZERO,new BigDecimal("100000"),DATE,null,null,
                240,120,new BigDecimal("1500"),new BigDecimal("100000")));
        assertThat(mortgage.get("loanPeriods")).isEqualTo(240);
        assertThat(mortgage.get("remainingPeriods")).isEqualTo(120);
        status(()->service.createAccount("owner",new AccountRequest("房贷",AccountType.MORTGAGE,
                BigDecimal.ZERO,BigDecimal.ZERO,DATE,null,null,
                120,121,BigDecimal.ONE,BigDecimal.TEN)),400);
    }

    @Test
    void customCategoriesAreScopedByUserAndType() {
        service.createCategory("owner", new CategoryRequest(EntryType.EXPENSE, "宠物"));
        assertThat((List<String>) service.metadata("owner").get("expenseCategories")).contains("宠物","日用","礼金");
        assertThat((List<String>) service.metadata("owner").get("incomeCategories")).doesNotContain("宠物");
        assertThat((List<String>) service.metadata("member").get("expenseCategories")).doesNotContain("宠物");
        assertThatThrownBy(() -> service.createCategory("owner", new CategoryRequest(EntryType.EXPENSE,"宠物"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.createCategory("owner", new CategoryRequest(EntryType.TRANSFER,"转账"))).isInstanceOf(ApiException.class);
    }

    @Test
    void defaultAccountsAreIdempotentPrivateAndCannotBeDeletedAfterRename() {
        var accounts = service.allAccounts("owner");
        assertThat(accounts).hasSize(2);
        assertThat(accounts).extracting(a -> a.get("name")).containsExactlyInAnyOrder("微信", "支付宝");
        service.ensureDefaultAccounts("owner");
        assertThat(service.allAccounts("owner")).hasSize(2);
        var other = service.allAccounts("member");
        assertThat(other).extracting(a -> a.get("id")).doesNotContain(accounts.get(0).get("id"), accounts.get(1).get("id"));
        for (var account : accounts) {
            assertThat(account.get("isDefault")).isEqualTo(true);
            assertThat(account.get("deletable")).isEqualTo(false);
            db.update("UPDATE ledger_account SET name='改名' WHERE id=?", id(account));
            assertThatThrownBy(() -> service.deleteAccount("owner", id(account), true))
                    .isInstanceOf(ApiException.class).hasMessage("默认账户不可删除");
        }
    }

    private String token(String user) { return switch(user) { case "owner" -> "a".repeat(43); case "member" -> "b".repeat(43); default -> "c".repeat(43); }; }
    private String id(Map<String,Object> map) { return (String)map.get("id"); }
    private String book(BookKind kind) { return id(service.createBook("owner",new BookRequest("日常生活",kind))); }
    private String account(String book,AccountType type,String balance,String debt) {
        return id(service.createAccount("owner",new AccountRequest(type.name(),type,new BigDecimal(balance),new BigDecimal(debt),DATE,null,null)));
    }
    private EntryRequest request(String book,String account,String target,EntryType type,String amount,Integer version) {
        return new EntryRequest(book,account,target,type,new BigDecimal(amount),type==EntryType.TRANSFER?null:type==EntryType.INCOME?"工资":"餐饮",DATE,"备注",version);
    }
    private Map<String,Object> entry(String user,String book,String account,String target,EntryType type,String amount) {
        return service.createEntry(user,request(book,account,target,type,amount,null),null);
    }
    private void money(Map<String,Object> value,String field,String expected) { assertThat((BigDecimal)value.get(field)).isEqualByComparingTo(expected); }
    private void join(String book) { service.accept("member",(String)service.invite("owner",book).get("token")); }
    private void status(Runnable action,int expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.status().value()).isEqualTo(expected));
    }
    private JsonNode http(String user,String method,String path,Object body,int expected) throws Exception {
        var request=MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method),path).header("Authorization","Bearer "+token(user));
        if(body!=null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        var response=mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expected);
        return json.readTree(response.getContentAsString()).get("data");
    }

    @Test
    void editingOpeningAmountsReplaysHistoryAndRollsBackInvalidChanges() {
        String book=book(BookKind.PERSONAL);
        String account=account(book,AccountType.CASH,"100","0");
        service.createEntry("owner",new EntryRequest(book,account,null,EntryType.EXPENSE,new BigDecimal("30"),"餐饮",DATE,"",null),null);
        var updated=service.updateAccount("owner",account,new AccountUpdateRequest("现金",AccountType.CASH,new BigDecimal("200"),BigDecimal.ZERO,DATE.minusDays(1),null,null));
        money(updated,"balance","170");
        status(()->service.updateAccount("owner",account,new AccountUpdateRequest("错误",null,BigDecimal.ZERO,null,null,null,null)),409);
        money(service.accountDetail("owner",account),"openingBalance","200");
        status(()->service.updateAccount("owner",account,new AccountUpdateRequest("错误",null,null,null,DATE.plusDays(1),null,null)),400);
        status(()->service.updateAccount("owner",account,new AccountUpdateRequest("错误",AccountType.CREDIT_CARD,null,null,null,null,null)),400);
    }

    @Test
    void accountsArePrivateAndIndependentOfBookLifecycle() throws Exception {
        String book=book(BookKind.PERSONAL);
        String own=account(book,AccountType.CASH,"100","0");
        join(book);
        assertThat(http("owner","GET","/api/accounts",null,200).size()).isEqualTo(3);
        assertThat(http("member","GET","/api/accounts",null,200).size()).isEqualTo(2);
        http("member","GET","/api/accounts/"+own,null,404);
        service.archiveBook("owner",book,true);
        assertThat(http("owner","GET","/api/accounts",null,200).size()).isEqualTo(3);
        service.deleteBook("owner",book,true);
        money(service.accountDetail("owner",own),"balance","100");
        assertThat(service.accountDetail("owner",own)).containsKey("ownerId").doesNotContainKey("bookId");
        assertThat(mvc.perform(MockMvcRequestBuilders.get("/api/accounts")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void assetsOnlyIncludeSelectedAccountsAndUnlinkPersists() throws Exception {
        var defaults = service.allAccounts("owner");
        assertThat((List<?>)service.assets("owner").get("accounts")).hasSize(2);
        String custom = account(null, AccountType.CASH, "100", "0");
        money(service.assets("owner"), "totalAssets", "0");
        http("owner", "PUT", "/api/accounts/summary/accounts/" + custom, null, 200);
        http("owner", "PUT", "/api/accounts/summary/accounts/" + custom, null, 200);
        money(service.assets("owner"), "totalAssets", "100");
        http("member", "PUT", "/api/accounts/summary/accounts/" + custom, null, 404);
        http("member", "DELETE", "/api/accounts/summary/accounts/" + custom, null, 404);
        http("owner", "DELETE", "/api/accounts/summary/accounts/" + custom, null, 200);
        for (var a : defaults) service.setAssetAccountLinked("owner", id(a), false);
        service.ensureDefaultAccounts("owner");
        assertThat((List<?>)service.assets("owner").get("accounts")).isEmpty();
        assertThat(service.allAccounts("owner")).hasSize(3);
        money(service.assets("owner"), "netAssets", "0");
        service.setAssetAccountLinked("owner", custom, true);
        service.deleteAccount("owner", custom, true);
        assertThat((List<?>)service.assets("owner").get("accounts")).isEmpty();
    }

    @Test
    void openingBalancesAreNotIncomeAndNetAssetsAreCorrect() {
        String book=book(BookKind.PERSONAL); account(book,AccountType.DEBIT_CARD,"30000","0"); account(book,AccountType.CREDIT_CARD,"0","4000");
        service.allAccounts("owner").forEach(a -> service.setAssetAccountLinked("owner", id(a), true));
        var detail=service.bookDetail("owner",book);
        @SuppressWarnings("unchecked") var assets=service.assets("owner");
        assertThat(detail).doesNotContainKeys("accounts","assets");
        money(assets,"totalAssets","30000"); money(assets,"totalDebt","4000"); money(assets,"netAssets","26000");
        money(service.monthlySummary("owner",book,"2026-01"),"income","0");
    }

    @Test
    void creditConsumptionRepaymentRefundAndDeletionRecalculateExactly() {
        String book=book(BookKind.PERSONAL), bank=account(book,AccountType.DEBIT_CARD,"2000","0"), credit=account(book,AccountType.CREDIT_CARD,"0","400");
        var spend=entry("owner",book,credit,null,EntryType.EXPENSE,"100");
        entry("owner",book,bank,credit,EntryType.TRANSFER,"300");
        entry("owner",book,credit,null,EntryType.INCOME,"50");
        money(service.accountDetail("owner",credit),"debt","150"); money(service.accountDetail("owner",bank),"balance","1700");
        money(service.monthlySummary("owner",book,"2026-01"),"expense","100");
        money(service.monthlySummary("owner",book,"2026-01"),"income","50");
        service.deleteEntry("owner",id(spend),1,true);
        money(service.accountDetail("owner",credit),"debt","50");
        var refund=entry("owner",book,credit,null,EntryType.INCOME,"80");
        money(service.accountDetail("owner",credit),"debt","0"); money(service.accountDetail("owner",credit),"balance","30");
        service.updateEntry("owner",id(refund),request(book,credit,null,EntryType.INCOME,"60",1));
        money(service.accountDetail("owner",credit),"balance","10");
    }

    @Test
    void failedTransferRollsBackBothAccountsEntryAndAudit() {
        String book=book(BookKind.PERSONAL), source=account(book,AccountType.CASH,"100","0"), target=account(book,AccountType.DIGITAL,"0","0");
        long audits=db.queryForObject("SELECT COUNT(*) FROM finance_audit",Long.class);
        status(()->entry("owner",book,source,target,EntryType.TRANSFER,"101"),409);
        money(service.accountDetail("owner",source),"balance","100"); money(service.accountDetail("owner",target),"balance","0");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM ledger_entry",Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM finance_audit",Long.class)).isEqualTo(audits);
    }

    @Test
    void optimisticVersionAndFailedEditPreserveOriginalBalance() {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0");
        String entry=id(entry("owner",book,account,null,EntryType.EXPENSE,"20"));
        service.updateEntry("owner",entry,request(book,account,null,EntryType.EXPENSE,"30",1));
        status(()->service.updateEntry("owner",entry,request(book,account,null,EntryType.EXPENSE,"40",1)),409);
        status(()->service.updateEntry("owner",entry,request(book,account,null,EntryType.EXPENSE,"150",2)),409);
        money(service.accountDetail("owner",account),"balance","70");
        assertThat(service.entryDetail("owner",entry).get("version")).isEqualTo(2);
        service.deleteEntry("owner",entry,2,true); money(service.accountDetail("owner",account),"balance","100");
        status(()->service.entryDetail("owner",entry),404);
        status(()->service.deleteAccount("owner",account,true),409);
        status(()->service.deleteBook("owner",book,true),409);
    }

    @Test
    void unassignedEntriesArePrivateAndCanBeAssignedWithoutDuplicatingStatistics() {
        var unassigned=entry("owner",null,null,null,EntryType.EXPENSE,"12.34");
        status(()->service.entryDetail("member",id(unassigned)),404);
        assertThat(service.entries("member",null,"2026-01",false,1,20).get("total")).isEqualTo(0L);
        money(service.monthlySummary("owner",null,"2026-01"),"expense","12.34");
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0");
        service.updateEntry("owner",id(unassigned),request(book,account,null,EntryType.EXPENSE,"12.34",1));
        money(service.accountDetail("owner",account),"balance","87.66"); money(service.monthlySummary("owner",null,"2026-01"),"expense","12.34");
        money(service.monthlySummary("owner",book,"2026-01"),"expense","12.34");
        assertThat(service.entries("owner",null,null,true,1,20).get("total")).isEqualTo(0L);
    }

    @Test
    void invitationsGateAccessAndMembersOnlyEditTheirOwnEntries() {
        String book=book(BookKind.SHARED), account=account(book,AccountType.CASH,"100","0");
        var invite=service.invite("owner",book);
        status(()->service.bookDetail("member",book),404);
        assertThat(service.invitationPreview((String)invite.get("token"))).doesNotContainKeys("tokenHash","accounts");
        service.accept("member",(String)invite.get("token"));
        status(()->service.accept("stranger",(String)invite.get("token")),409);
        var ownerEntry=entry("owner",book,account,null,EntryType.EXPENSE,"10");
        status(()->service.updateEntry("member",id(ownerEntry),request(book,account,null,EntryType.EXPENSE,"5",1)),403);
        var memberEntry=entry("member",book,null,null,EntryType.EXPENSE,"20");
        service.updateEntry("owner",id(memberEntry),request(book,null,null,EntryType.EXPENSE,"15",1));
        money(service.monthlySummary("member",null,"2026-01"),"expense","15");
        money(service.monthlySummary("owner",null,"2026-01"),"expense","10");
        money(service.monthlySummary("member",book,"2026-01"),"expense","25");
        status(()->service.invite("member",book),403); status(()->service.deleteAccount("member",account,true),404);
        assertThat(service.audits("owner",book,1,100).get("total")).isNotNull();
        status(()->service.audits("member",book,1,20),403);
        service.updateSettings("member",new SettingsRequest(book,Theme.DARK));
        service.removeMember("owner",book,"member");
        status(()->service.entryDetail("member",id(memberEntry)),404);
        assertThat(service.settings("member").get("defaultBookId")).isNull();
        money(service.monthlySummary("member",null,"2026-01"),"expense","0");
        assertThat(service.members("owner",book)).hasSize(1);
        status(()->service.removeMember("owner",book,"owner"),409);
    }

    @Test
    void expiredRevokedAndPersonalBookInvitationsAreRejected() {
        String book=book(BookKind.SHARED); var invitation=service.invite("owner",book);
        db.update("UPDATE book_invitation SET expires_at=? WHERE id=?",OffsetDateTime.now().minusDays(1),id(invitation));
        status(()->service.accept("member",(String)invitation.get("token")),409);
        assertThat(service.invitations("owner",book).get(0).get("status")).isEqualTo("EXPIRED");
        var revoked=service.invite("owner",book); service.revoke("owner",book,id(revoked));
        status(()->service.accept("member",(String)revoked.get("token")),409);
        String personal=book(BookKind.PERSONAL);
        var personalInvite=service.invite("owner",personal);
        var joined=service.accept("member",(String)personalInvite.get("token"));
        assertThat(joined.get("id")).isEqualTo(personal);
        assertThat(joined.get("role")).isEqualTo("MEMBER");
        assertThat(joined.get("kind")).isEqualTo("PERSONAL");
        status(()->service.invite("member",personal),403);
        status(()->service.invite("stranger",personal),404);
        status(()->service.accept("stranger",(String)personalInvite.get("token")),409);
    }

    @Test
    void archiveBlocksWritesClearsDefaultAndPreservesReadAccess() {
        String book=book(BookKind.SHARED), account=account(book,AccountType.CASH,"100","0"); join(book);
        var e=entry("member",book,null,null,EntryType.EXPENSE,"10");
        var invitation=service.invite("owner",book);
        service.updateSettings("owner",new SettingsRequest(book,Theme.DARK)); service.archiveBook("owner",book,true);
        assertThat(service.books("owner",false)).isEmpty(); assertThat(service.books("owner",true)).hasSize(1);
        assertThat(service.settings("owner").get("defaultBookId")).isNull();
        money(service.entryDetail("member",id(e)),"amount","10");
        status(()->entry("member",book,null,null,EntryType.INCOME,"5"),409);
        status(()->service.deleteEntry("owner",id(e),1,true),409);
        status(()->service.accept("stranger",(String)invitation.get("token")),404);
        service.archiveBook("owner",book,false); entry("member",book,null,null,EntryType.INCOME,"5");
    }

    @Test
    void sameAccountWorksAcrossBooksAndWithoutBook() {
        String first=book(BookKind.PERSONAL),second=book(BookKind.PERSONAL);
        String source=account(first,AccountType.CASH,"200","0"),target=account(first,AccountType.CASH,"0","0");
        entry("owner",first,source,null,EntryType.EXPENSE,"10");
        entry("owner",null,source,target,EntryType.TRANSFER,"30");
        var expense=entry("owner",second,source,null,EntryType.EXPENSE,"20");
        money(service.accountDetail("owner",source),"balance","140");
        money(service.accountDetail("owner",target),"balance","30");
        service.updateEntry("owner",id(expense),request(second,target,null,EntryType.EXPENSE,"20",1));
        money(service.accountDetail("owner",source),"balance","160");
        money(service.accountDetail("owner",target),"balance","10");
        service.deleteEntry("owner",id(expense),2,true);
        money(service.accountDetail("owner",target),"balance","30");
    }

    @Test
    void parallelExpensesCannotOverspend() throws Exception {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0");
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch start=new CountDownLatch(1);
        Callable<Boolean> task=()->{ start.await(); try { entry("owner",book,account,null,EntryType.EXPENSE,"80"); return true; } catch(ApiException ex) { assertThat(ex.status().value()).isEqualTo(409); return false; } };
        try {
            Future<Boolean> a=pool.submit(task),b=pool.submit(task); start.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            money(service.accountDetail("owner",account),"balance","20");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM ledger_entry",Integer.class)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void idempotentSubmissionCannotDuplicateOrChangeAnEntry() {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0"); var request=request(book,account,null,EntryType.EXPENSE,"10",null);
        var first=service.createEntry("owner",request,"request-123"); var retry=service.createEntry("owner",request,"request-123");
        assertThat(id(retry)).isEqualTo(id(first)); money(service.accountDetail("owner",account),"balance","90");
        status(()->service.createEntry("owner",request(book,account,null,EntryType.EXPENSE,"20",null),"request-123"),409);
    }

    @Test
    void invalidDatesCategoriesOwnershipAndSelfTransfersAreRejected() {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0"), other=book(BookKind.PERSONAL);
        status(()->entry("stranger",book,account,null,EntryType.EXPENSE,"1"),404);
        entry("owner",other,account,null,EntryType.EXPENSE,"1");
        status(()->entry("owner",book,account,account,EntryType.TRANSFER,"1"),400);
        status(()->service.createEntry("owner",new EntryRequest(book,account,null,EntryType.EXPENSE,BigDecimal.ONE,"工资",DATE,"",null),null),400);
        status(()->service.createEntry("owner",new EntryRequest(book,account,null,EntryType.EXPENSE,BigDecimal.ONE,"餐饮",DATE.minusDays(1),"",null),null),400);
        status(()->service.monthlySummary("owner",null,"2026-13"),400);
        status(()->service.entries("owner",null,null,false,0,20),400);
    }

    @Test
    void restValidationAndPageContracts() throws Exception {
        var b=http("owner","POST","/api/books",new BookRequest("家庭",BookKind.SHARED),200); String book=b.get("id").asText();
        http("owner","POST","/api/entries",Map.of("type","EXPENSE","amount",0,"category","餐饮","date","2026-01-01"),400);
        http("owner","POST","/api/entries",Map.of("type","EXPENSE","amount",1.001,"category","餐饮","date","2026-01-01"),400);
        http("owner","POST","/api/books",Map.of("name"," ","kind","PERSONAL"),400);
        http("owner","POST","/api/books",Map.of("name","测试","kind","INVALID"),400);
        http("owner","GET","/api/entries?page=0",null,400);
        http("owner","GET","/api/statistics/monthly?month=invalid",null,400);
        http("owner","GET","/api/statistics/yearly?year=2026",null,200);
        http("owner","GET","/api/metadata",null,200);
        http("stranger","GET","/api/books/"+book,null,404);
        http("owner","DELETE","/api/books/"+book,null,400);
        http("owner","DELETE","/api/books/"+book+"?confirm=true",null,200);
        var unauthorized=mvc.perform(MockMvcRequestBuilders.get("/api/books")).andReturn().getResponse(); assertThat(unauthorized.getStatus()).isEqualTo(401);
    }

    @Test
    void yearlyExpenseCategoriesMatchTotalAndRespectScope() {
        service.createEntry("owner",new EntryRequest(null,null,null,EntryType.EXPENSE,new BigDecimal("12.34"),"餐饮",DATE,null,null),null);
        service.createEntry("owner",new EntryRequest(null,null,null,EntryType.EXPENSE,new BigDecimal("2.66"),"餐饮",DATE.plusMonths(1),null,null),null);
        service.createEntry("owner",new EntryRequest(null,null,null,EntryType.EXPENSE,new BigDecimal("5"),"交通",DATE,null,null),null);
        entry("member",null,null,null,EntryType.EXPENSE,"99");
        entry("owner",null,null,null,EntryType.INCOME,"100");
        var year=service.yearlySummary("owner",null,2026);
        money(year,"expense","20");
        @SuppressWarnings("unchecked") var categories=(List<Map<String,Object>>)year.get("expenseCategories");
        assertThat(categories).hasSize(2);
        assertThat(categories.get(0).get("category")).isEqualTo("餐饮");
        money(categories.get(0),"amount","15"); money(categories.get(1),"amount","5");
        assertThat((List<?>)service.yearlySummary("owner",null,2025).get("expenseCategories")).isEmpty();
    }

    @Test
    void feedbackSettingsAndYearlySummaryWork() throws Exception {
        http("owner","PUT","/api/profile/settings",Map.of("theme","DARK"),200);
        assertThat(service.settings("owner").get("theme")).isEqualTo("DARK");
        http("owner","POST","/api/feedback",Map.of("content","希望增加更详细的统计"),200);
        assertThat(service.feedbackList("member",1,20).get("total")).isEqualTo(0L);
        assertThat(service.feedbackList("owner",1,20).get("total")).isEqualTo(1L);
        entry("owner",null,null,null,EntryType.INCOME,"0.10"); entry("owner",null,null,null,EntryType.INCOME,"0.20");
        var year=service.yearlySummary("owner",null,2026); money(year,"income","0.30"); assertThat((List<?>)year.get("months")).hasSize(12);
        assertThat(service.entries("owner",null,"2026-01",false,1,1).get("total")).isEqualTo(2L);
    }

    @Test
    void sharingDoesNotExposeOrAllowChangingPrivateAccounts() {
        String shared=book(BookKind.SHARED); join(shared);
        String privateAccount=id(service.createAccount("member",new AccountRequest("私房钱",AccountType.CASH,new BigDecimal("100"),BigDecimal.ZERO,DATE,null,null)));
        var e=entry("member",shared,privateAccount,null,EntryType.EXPENSE,"20");
        assertThat(service.entryDetail("owner",id(e)).get("accountId")).isNull();
        status(()->service.deleteEntry("owner",id(e),1,true),404);
        status(()->service.updateEntry("owner",id(e),request(shared,null,null,EntryType.EXPENSE,"10",1)),404);
        status(()->entry("owner",shared,privateAccount,null,EntryType.EXPENSE,"1"),404);
        String own=account(shared,AccountType.CASH,"100","0");
        status(()->entry("owner",shared,own,privateAccount,EntryType.TRANSFER,"1"),404);
        money(service.accountDetail("member",privateAccount),"balance","80");
        var items=(List<Map<String,Object>>)service.audits("owner",shared,1,100).get("items");
        var audit=items.stream().filter(i->i.get("action").equals("ENTRY_CREATE")).findFirst().orElseThrow();
        assertThat(((Map<?,?>)audit.get("after")).get("accountId")).isNull();
    }

    @Test
    void accountOpeningComponentsAndEmptyResourceLifecycle() throws Exception {
        String book=book(BookKind.PERSONAL);
        var account=http("owner","POST","/api/accounts",new AccountRequest("信用卡",AccountType.CREDIT_CARD,new BigDecimal("100"),new BigDecimal("300"),DATE,10,28),200);
        String accountId=account.get("id").asText();
        money(service.accountDetail("owner",accountId),"netAssets","-200");
        http("owner","PUT","/api/accounts/"+accountId,new RenameRequest("新名称",12,30),200);
        assertThat(http("owner","GET","/api/accounts/"+accountId,null,200).get("repaymentDay").asInt()).isEqualTo(30);
        http("owner","DELETE","/api/accounts/"+accountId+"?confirm=true",null,200);
        http("owner","PUT","/api/books/"+book,new BookRequest("新账本名",BookKind.PERSONAL),200);
        http("owner","PUT","/api/profile/settings",new SettingsRequest(book,Theme.LIGHT),200);
        http("owner","DELETE","/api/books/"+book+"?confirm=true",null,200);
        assertThat(service.settings("owner").get("defaultBookId")).isNull();
    }

    @Test
    void httpEntryVersionAndIdempotencyContracts() throws Exception {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"100","0");
        var body=request(book,account,null,EntryType.EXPENSE,"10",null);
        String entryId=null;
        for(int i=0;i<2;i++) {
            var response=mvc.perform(MockMvcRequestBuilders.post("/api/entries").header("Authorization","Bearer "+token("owner"))
                    .header("Idempotency-Key","http-request-123").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn().getResponse();
            assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
            String current=json.readTree(response.getContentAsString()).get("data").get("id").asText();
            if(entryId!=null) assertThat(current).isEqualTo(entryId); entryId=current;
        }
        http("owner","PUT","/api/entries/"+entryId,request(book,account,null,EntryType.EXPENSE,"12",1),200);
        http("owner","PUT","/api/entries/"+entryId,request(book,null,null,EntryType.EXPENSE,"15",1),409);
        http("owner","DELETE","/api/entries/"+entryId+"?version=2&confirm=true",null,200);
        money(service.accountDetail("owner",account),"balance","100");
    }

    @Test
    void deletingHistoricalIncomeCannotLeaveUnfundedExpenses() {
        String book=book(BookKind.PERSONAL), account=account(book,AccountType.CASH,"0","0");
        var income=entry("owner",book,account,null,EntryType.INCOME,"100");
        entry("owner",book,account,null,EntryType.EXPENSE,"80");
        status(()->service.deleteEntry("owner",id(income),1,true),409);
        money(service.entryDetail("owner",id(income)),"amount","100");
        money(service.accountDetail("owner",account),"balance","20");
    }
}
