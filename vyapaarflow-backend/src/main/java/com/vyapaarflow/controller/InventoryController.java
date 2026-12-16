package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.erp.ProductDtos.*;
import com.vyapaarflow.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<ProductResponse>>> getInventory() {
        return ResponseEntity.ok(ApiResponse.ok("Inventory loaded.", inventoryService.getInventory()));
    }

    @GetMapping("/low-stock")
    public ResponseEntity<ApiResponse<List<ProductResponse>>> getLowStock() {
        return ResponseEntity.ok(ApiResponse.ok("Low-stock products loaded.", inventoryService.getLowStock()));
    }

    @GetMapping("/movements")
    public ResponseEntity<ApiResponse<List<StockMovementResponse>>> getMovements() {
        return ResponseEntity.ok(ApiResponse.ok("Stock movements loaded.", inventoryService.getMovements()));
    }

    @PostMapping("/adjustments")
    public ResponseEntity<ApiResponse<StockMovementResponse>> adjustStock(
            @Valid @RequestBody StockAdjustmentRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Stock adjusted.", inventoryService.adjustStock(request)));
    }
}
