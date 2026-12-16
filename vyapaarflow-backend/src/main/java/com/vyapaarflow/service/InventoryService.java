package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.ProductDtos.*;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.entity.Product;
import com.vyapaarflow.entity.StockMovement;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import com.vyapaarflow.repository.ProductRepository;
import com.vyapaarflow.repository.StockMovementRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
public class InventoryService {

    private final ProductService productService;
    private final ProductRepository productRepository;
    private final StockMovementRepository movementRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final TenantContext tenantContext;

    public InventoryService(
            ProductService productService,
            ProductRepository productRepository,
            StockMovementRepository movementRepository,
            BusinessSettingsRepository settingsRepository,
            TenantContext tenantContext) {
        this.productService = productService;
        this.productRepository = productRepository;
        this.movementRepository = movementRepository;
        this.settingsRepository = settingsRepository;
        this.tenantContext = tenantContext;
    }

    public List<ProductResponse> getInventory() {
        return productService.listProducts(null, null, false);
    }

    public List<ProductResponse> getLowStock() {
        return productService.listProducts(null, null, true);
    }

    public List<StockMovementResponse> getMovements() {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<Long, Product> productMap = new HashMap<>();
        for (Product p : productRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            productMap.put(p.getId(), p);
        }
        return movementRepository.findTop100ByBusinessIdOrderByCreatedAtDesc(businessId).stream()
                .map(m -> {
                    Product p = productMap.get(m.getProductId());
                    return new StockMovementResponse(
                            m.getId(), m.getProductId(),
                            p != null ? p.getName() : "Unknown",
                            p != null ? p.getSku() : "-",
                            m.getMovementType(), m.getQuantityChange(), m.getBalanceAfter(),
                            m.getUnitCost(), m.getReferenceType(), m.getReferenceId(),
                            m.getNotes(), m.getCreatedAt()
                    );
                })
                .toList();
    }

    @Transactional
    public StockMovementResponse adjustStock(StockAdjustmentRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Product product = productRepository.findByIdAndBusinessId(req.productId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        String type = req.movementType().trim().toUpperCase(Locale.ROOT);
        boolean isIncrease = switch (type) {
            case "STOCK_IN", "ADJUSTMENT_IN" -> true;
            case "STOCK_OUT", "ADJUSTMENT_OUT" -> false;
            default -> throw new BadRequestException("Movement type must be STOCK_IN, STOCK_OUT, ADJUSTMENT_IN, or ADJUSTMENT_OUT.");
        };

        BigDecimal signedDelta = isIncrease ? req.quantity() : req.quantity().negate();
        BigDecimal newBalance = product.getCurrentStock().add(signedDelta);

        if (newBalance.compareTo(BigDecimal.ZERO) < 0) {
            boolean allowNeg = settingsRepository.findByBusinessId(businessId)
                    .map(BusinessSettings::isAllowNegativeStock)
                    .orElse(false);
            if (!allowNeg) {
                throw new BadRequestException("Insufficient stock for '" + product.getName()
                        + "'. Available: " + product.getCurrentStock() + " " + product.getUnit());
            }
        }

        product.setCurrentStock(newBalance);
        productRepository.save(product);

        StockMovement mv = new StockMovement();
        mv.setBusinessId(businessId);
        mv.setProductId(product.getId());
        mv.setMovementType(type);
        mv.setQuantityChange(signedDelta);
        mv.setBalanceAfter(newBalance);
        mv.setUnitCost(product.getPurchasePrice());
        mv.setReferenceType("MANUAL_ADJUSTMENT");
        mv.setReferenceId(product.getId());
        mv.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : "Manual stock adjustment");
        mv.setCreatedByUserId(tenantContext.getCurrentUserId());
        StockMovement saved = movementRepository.save(mv);

        return new StockMovementResponse(
                saved.getId(), product.getId(), product.getName(), product.getSku(),
                saved.getMovementType(), saved.getQuantityChange(), saved.getBalanceAfter(),
                saved.getUnitCost(), saved.getReferenceType(), saved.getReferenceId(),
                saved.getNotes(), saved.getCreatedAt()
        );
    }
}
