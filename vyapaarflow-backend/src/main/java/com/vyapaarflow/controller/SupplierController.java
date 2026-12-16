package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.erp.PartyDtos.*;
import com.vyapaarflow.service.SupplierService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/suppliers")
public class SupplierController {

    private final SupplierService supplierService;

    public SupplierController(SupplierService supplierService) {
        this.supplierService = supplierService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SupplierResponse>>> list() {
        return ResponseEntity.ok(ApiResponse.ok("Suppliers loaded.", supplierService.listSuppliers()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SupplierResponse>> create(@Valid @RequestBody SupplierRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier created.", supplierService.createSupplier(request)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<SupplierResponse>> get(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Supplier loaded.", supplierService.getSupplier(id)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<SupplierResponse>> update(
            @PathVariable Long id, @Valid @RequestBody SupplierRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Supplier updated.", supplierService.updateSupplier(id, request)));
    }

    @GetMapping("/{id}/ledger")
    public ResponseEntity<ApiResponse<List<LedgerEntryResponse>>> ledger(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Supplier ledger loaded.", supplierService.getLedger(id)));
    }
}
