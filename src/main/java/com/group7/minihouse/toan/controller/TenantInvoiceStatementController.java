package com.group7.minihouse.toan.controller;

import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import com.group7.minihouse.toan.dto.InvoiceStatement;
import com.group7.minihouse.toan.service.InvoiceService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me/invoices")
public class TenantInvoiceStatementController {
    private final InvoiceService service;

    public TenantInvoiceStatementController(InvoiceService service) {
        this.service = service;
    }

    @GetMapping("/{invoiceId}/statement")
    public ApiResponse<InvoiceStatement> statement(@PathVariable("invoiceId") Integer invoiceId,
                                                  @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.statementForTenant(invoiceId, CurrentUser.requireTenantId(user)));
    }

    @GetMapping(value = "/{invoiceId}/print", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public ResponseEntity<String> print(@PathVariable("invoiceId") Integer invoiceId,
                                        @AuthenticationPrincipal AuthUser user) {
        String html = service.printableHtmlForTenant(invoiceId, CurrentUser.requireTenantId(user));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(html);
    }
}
