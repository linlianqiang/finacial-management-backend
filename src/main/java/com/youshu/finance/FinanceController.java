package com.youshu.finance;

import com.youshu.auth.AuthService.Session;
import com.youshu.auth.AuthWebConfig;
import com.youshu.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;
import static com.youshu.finance.FinanceModels.*;

@RestController
@RequestMapping("/api")
public class FinanceController {
    private final FinanceService service;
    private static final String SESSION=AuthWebConfig.SESSION_ATTRIBUTE;
    public FinanceController(FinanceService service) { this.service=service; }

    @GetMapping("/metadata")
    public ApiResponse<Map<String,Object>> metadata(@RequestAttribute(SESSION) Session s) { return ApiResponse.ok(service.metadata(s.user().id())); }

    @PostMapping("/categories")
    public ApiResponse<Map<String,Object>> createCategory(@RequestAttribute(SESSION) Session s, @Valid @RequestBody CategoryRequest r) {
        return ApiResponse.ok(service.createCategory(s.user().id(), r));
    }

    @GetMapping("/books")
    public ApiResponse<List<Map<String,Object>>> books(@RequestAttribute(SESSION) Session s,
            @RequestParam(defaultValue="false") boolean includeArchived) {
        return ApiResponse.ok(service.books(s.user().id(),includeArchived));
    }
    @PostMapping("/books")
    public ApiResponse<Map<String,Object>> createBook(@RequestAttribute(SESSION) Session s,@Valid @RequestBody BookRequest r) {
        return ApiResponse.ok(service.createBook(s.user().id(),r));
    }
    @GetMapping("/books/{id}")
    public ApiResponse<Map<String,Object>> book(@RequestAttribute(SESSION) Session s,@PathVariable String id) {
        return ApiResponse.ok(service.bookDetail(s.user().id(),id));
    }
    @PutMapping("/books/{id}")
    public ApiResponse<Map<String,Object>> updateBook(@RequestAttribute(SESSION) Session s,@PathVariable String id,@Valid @RequestBody BookRequest r) {
        return ApiResponse.ok(service.updateBook(s.user().id(),id,r));
    }
    @PostMapping("/books/{id}/archive")
    public ApiResponse<Map<String,Object>> archive(@RequestAttribute(SESSION) Session s,@PathVariable String id) {
        return ApiResponse.ok(service.archiveBook(s.user().id(),id,true));
    }
    @PostMapping("/books/{id}/restore")
    public ApiResponse<Map<String,Object>> restore(@RequestAttribute(SESSION) Session s,@PathVariable String id) {
        return ApiResponse.ok(service.archiveBook(s.user().id(),id,false));
    }
    @DeleteMapping("/books/{id}")
    public ApiResponse<Void> deleteBook(@RequestAttribute(SESSION) Session s,@PathVariable String id,@RequestParam(defaultValue="false") boolean confirm) {
        service.deleteBook(s.user().id(),id,confirm); return ApiResponse.ok(null);
    }
    @PostMapping("/accounts")
    public ApiResponse<Map<String,Object>> createAccount(@RequestAttribute(SESSION) Session s,@Valid @RequestBody AccountRequest r) {
        return ApiResponse.ok(service.createAccount(s.user().id(),r));
    }
    @GetMapping("/accounts/summary")
    public ApiResponse<Map<String,Object>> accountSummary(@RequestAttribute(SESSION) Session s) {
        return ApiResponse.ok(service.assets(s.user().id()));
    }
    @PutMapping("/accounts/summary/accounts/{id}")
    public ApiResponse<Void> linkAssetAccount(@RequestAttribute(SESSION) Session s, @PathVariable String id) {
        service.setAssetAccountLinked(s.user().id(), id, true); return ApiResponse.ok(null);
    }
    @DeleteMapping("/accounts/summary/accounts/{id}")
    public ApiResponse<Void> unlinkAssetAccount(@RequestAttribute(SESSION) Session s, @PathVariable String id) {
        service.setAssetAccountLinked(s.user().id(), id, false); return ApiResponse.ok(null);
    }
    @GetMapping("/accounts")
    public ApiResponse<List<Map<String,Object>>> allAccounts(@RequestAttribute(SESSION) Session s) {
        return ApiResponse.ok(service.allAccounts(s.user().id()));
    }
    @GetMapping("/accounts/{id}")
    public ApiResponse<Map<String,Object>> account(@RequestAttribute(SESSION) Session s,@PathVariable String id) {
        return ApiResponse.ok(service.accountDetail(s.user().id(),id));
    }
    @PostMapping("/accounts/{id}/entries")
    public ApiResponse<Map<String,Object>> createAccountEntry(@RequestAttribute(SESSION) Session s,@PathVariable String id,
            @Valid @RequestBody AccountEntryRequest r,
            @RequestHeader(value="Idempotency-Key",required=false) String requestKey) {
        return ApiResponse.ok(service.createAccountEntry(s.user().id(),id,r,requestKey));
    }
    @GetMapping("/accounts/{id}/entries")
    public ApiResponse<Map<String,Object>> accountEntries(@RequestAttribute(SESSION) Session s,@PathVariable String id,
            @RequestParam(required=false) String month,@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(service.accountEntries(s.user().id(),id,month,page,size));
    }
    @PutMapping("/accounts/{id}")
    public ApiResponse<Map<String,Object>> updateAccount(@RequestAttribute(SESSION) Session s,@PathVariable String id,@Valid @RequestBody AccountUpdateRequest r) {
        return ApiResponse.ok(service.updateAccount(s.user().id(),id,r));
    }
    @DeleteMapping("/accounts/{id}")
    public ApiResponse<Void> deleteAccount(@RequestAttribute(SESSION) Session s,@PathVariable String id,@RequestParam(defaultValue="false") boolean confirm) {
        service.deleteAccount(s.user().id(),id,confirm); return ApiResponse.ok(null);
    }
    @GetMapping("/entries")
    public ApiResponse<Map<String,Object>> entries(@RequestAttribute(SESSION) Session s,@RequestParam(required=false) String bookId,
            @RequestParam(required=false) String month,@RequestParam(defaultValue="false") boolean unassigned,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(service.entries(s.user().id(),bookId,month,unassigned,page,size));
    }
    @PostMapping("/entries")
    public ApiResponse<Map<String,Object>> createEntry(@RequestAttribute(SESSION) Session s,@Valid @RequestBody EntryRequest r,
            @RequestHeader(value="Idempotency-Key",required=false) String requestKey) {
        return ApiResponse.ok(service.createEntry(s.user().id(),r,requestKey));
    }
    @GetMapping("/entries/{id}")
    public ApiResponse<Map<String,Object>> entry(@RequestAttribute(SESSION) Session s,@PathVariable String id) {
        return ApiResponse.ok(service.entryDetail(s.user().id(),id));
    }
    @PutMapping("/entries/{id}")
    public ApiResponse<Map<String,Object>> updateEntry(@RequestAttribute(SESSION) Session s,@PathVariable String id,@Valid @RequestBody EntryRequest r) {
        return ApiResponse.ok(service.updateEntry(s.user().id(),id,r));
    }
    @DeleteMapping("/entries/{id}")
    public ApiResponse<Void> deleteEntry(@RequestAttribute(SESSION) Session s,@PathVariable String id,@RequestParam int version,
            @RequestParam(defaultValue="false") boolean confirm) {
        service.deleteEntry(s.user().id(),id,version,confirm); return ApiResponse.ok(null);
    }
    @GetMapping("/statistics/monthly")
    public ApiResponse<Map<String,Object>> monthly(@RequestAttribute(SESSION) Session s,@RequestParam String month,@RequestParam(required=false) String bookId) {
        return ApiResponse.ok(service.monthlySummary(s.user().id(),bookId,month));
    }
    @GetMapping("/statistics/yearly")
    public ApiResponse<Map<String,Object>> yearly(@RequestAttribute(SESSION) Session s,@RequestParam int year,@RequestParam(required=false) String bookId) {
        return ApiResponse.ok(service.yearlySummary(s.user().id(),bookId,year));
    }
    @GetMapping("/profile/settings")
    public ApiResponse<Map<String,Object>> settings(@RequestAttribute(SESSION) Session s) { return ApiResponse.ok(service.settings(s.user().id())); }
    @PutMapping("/profile/settings")
    public ApiResponse<Map<String,Object>> settings(@RequestAttribute(SESSION) Session s,@Valid @RequestBody SettingsRequest r) {
        return ApiResponse.ok(service.updateSettings(s.user().id(),r));
    }
    @GetMapping("/books/{id}/members")
    public ApiResponse<List<Map<String,Object>>> members(@RequestAttribute(SESSION) Session s,@PathVariable String id) { return ApiResponse.ok(service.members(s.user().id(),id)); }
    @DeleteMapping("/books/{id}/members/{userId}")
    public ApiResponse<Void> removeMember(@RequestAttribute(SESSION) Session s,@PathVariable String id,@PathVariable String userId) {
        service.removeMember(s.user().id(),id,userId); return ApiResponse.ok(null);
    }
    @GetMapping("/books/{id}/invitations")
    public ApiResponse<List<Map<String,Object>>> invitations(@RequestAttribute(SESSION) Session s,@PathVariable String id) { return ApiResponse.ok(service.invitations(s.user().id(),id)); }
    @PostMapping("/books/{id}/invitations")
    public ApiResponse<Map<String,Object>> invite(@RequestAttribute(SESSION) Session s,@PathVariable String id) { return ApiResponse.ok(service.invite(s.user().id(),id)); }
    @DeleteMapping("/books/{id}/invitations/{invitationId}")
    public ApiResponse<Void> revoke(@RequestAttribute(SESSION) Session s,@PathVariable String id,@PathVariable String invitationId) {
        service.revoke(s.user().id(),id,invitationId); return ApiResponse.ok(null);
    }
    @PostMapping("/invitations/preview")
    public ApiResponse<Map<String,Object>> preview(@Valid @RequestBody AcceptRequest r) { return ApiResponse.ok(service.invitationPreview(r.token())); }
    @PostMapping("/invitations/accept")
    public ApiResponse<Map<String,Object>> accept(@RequestAttribute(SESSION) Session s,@Valid @RequestBody AcceptRequest r) { return ApiResponse.ok(service.accept(s.user().id(),r.token())); }
    @GetMapping("/books/{id}/audits")
    public ApiResponse<Map<String,Object>> audits(@RequestAttribute(SESSION) Session s,@PathVariable String id,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(service.audits(s.user().id(),id,page,size));
    }
    @PostMapping("/feedback")
    public ApiResponse<Map<String,Object>> feedback(@RequestAttribute(SESSION) Session s,@Valid @RequestBody FeedbackRequest r) { return ApiResponse.ok(service.feedback(s.user().id(),r)); }
    @GetMapping("/feedback")
    public ApiResponse<Map<String,Object>> feedback(@RequestAttribute(SESSION) Session s,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return ApiResponse.ok(service.feedbackList(s.user().id(),page,size)); }
}
