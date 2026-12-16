package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.InvoiceResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.SaleRequest;
import com.vyapaarflow.dto.erp.TransactionDtos.SaleResponse;
import com.vyapaarflow.service.SaleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sales")
public class SaleController {

    private final SaleService saleService;

    public SaleController(SaleService saleService) {
        this.saleService = saleService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SaleResponse>>> list() {
        return ResponseEntity.ok(ApiResponse.ok("Sales loaded.", saleService.listSales()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SaleResponse>> create(@Valid @RequestBody SaleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Sale completed and invoice generated.", saleService.createSale(request)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<SaleResponse>> get(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Sale loaded.", saleService.getSale(id)));
    }

    @GetMapping("/{id}/invoice")
    public ResponseEntity<ApiResponse<InvoiceResponse>> invoice(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Invoice loaded.", saleService.getInvoice(id)));
    }
}
