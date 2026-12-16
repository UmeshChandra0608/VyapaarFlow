package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.PurchaseRequest;
import com.vyapaarflow.dto.erp.TransactionDtos.PurchaseResponse;
import com.vyapaarflow.service.PurchaseService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/purchases")
public class PurchaseController {

    private final PurchaseService purchaseService;

    public PurchaseController(PurchaseService purchaseService) {
        this.purchaseService = purchaseService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PurchaseResponse>>> list() {
        return ResponseEntity.ok(ApiResponse.ok("Purchases loaded.", purchaseService.listPurchases()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<PurchaseResponse>> create(@Valid @RequestBody PurchaseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Purchase recorded and inventory updated.", purchaseService.createPurchase(request)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PurchaseResponse>> get(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Purchase loaded.", purchaseService.getPurchase(id)));
    }
}
