package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.ProductDtos.*;
import com.vyapaarflow.entity.Category;
import com.vyapaarflow.entity.Product;
import com.vyapaarflow.entity.StockMovement;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.CategoryRepository;
import com.vyapaarflow.repository.ProductRepository;
import com.vyapaarflow.repository.StockMovementRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
public class ProductService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final TenantContext tenantContext;

    public ProductService(
            CategoryRepository categoryRepository,
            ProductRepository productRepository,
            StockMovementRepository stockMovementRepository,
            TenantContext tenantContext) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.tenantContext = tenantContext;
    }

    public List<CategoryResponse> listCategories() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return categoryRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .map(c -> new CategoryResponse(c.getId(), c.getName(), c.getDescription(), c.getCreatedAt()))
                .toList();
    }

    @Transactional
    public CategoryResponse createCategory(CategoryRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        String name = req.name().trim();
        if (categoryRepository.existsByBusinessIdAndNameIgnoreCase(businessId, name)) {
            throw new ConflictException("Category '" + name + "' already exists.");
        }
        Category c = new Category();
        c.setBusinessId(businessId);
        c.setName(name);
        c.setDescription(req.description() != null ? req.description().trim() : null);
        Category saved = categoryRepository.save(c);
        return new CategoryResponse(saved.getId(), saved.getName(), saved.getDescription(), saved.getCreatedAt());
    }

    public List<ProductResponse> listProducts(String search, Long categoryId, boolean lowStockOnly) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<Long, String> catNames = categoryMap(businessId);
        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        return productRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .filter(p -> categoryId == null || Objects.equals(p.getCategoryId(), categoryId))
                .filter(p -> q.isEmpty()
                        || p.getName().toLowerCase(Locale.ROOT).contains(q)
                        || p.getSku().toLowerCase(Locale.ROOT).contains(q))
                .filter(p -> !lowStockOnly || (p.isActive() && p.getCurrentStock().compareTo(p.getMinStockLevel()) <= 0))
                .map(p -> toResponse(p, catNames.get(p.getCategoryId())))
                .toList();
    }

    public ProductResponse getProduct(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Product p = productRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));
        String catName = p.getCategoryId() != null
                ? categoryRepository.findByIdAndBusinessId(p.getCategoryId(), businessId).map(Category::getName).orElse(null)
                : null;
        return toResponse(p, catName);
    }

    @Transactional
    public ProductResponse createProduct(ProductRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        String sku = req.sku().trim().toUpperCase(Locale.ROOT);
        if (productRepository.existsByBusinessIdAndSkuIgnoreCase(businessId, sku)) {
            throw new ConflictException("SKU '" + sku + "' already exists for this business.");
        }
        validateCategory(businessId, req.categoryId());

        BigDecimal opening = req.openingStock() != null ? req.openingStock() : BigDecimal.ZERO;

        Product p = new Product();
        p.setBusinessId(businessId);
        p.setCategoryId(req.categoryId());
        p.setSku(sku);
        p.setBarcode(trimOrNull(req.barcode()));
        p.setName(req.name().trim());
        p.setDescription(trimOrNull(req.description()));
        p.setUnit(req.unit().trim().toUpperCase(Locale.ROOT));
        p.setPurchasePrice(req.purchasePrice());
        p.setSellingPrice(req.sellingPrice());
        p.setCurrentStock(opening);
        p.setMinStockLevel(req.minStockLevel());
        p.setActive(true);

        Product saved = productRepository.save(p);

        if (opening.compareTo(BigDecimal.ZERO) > 0) {
            StockMovement mv = new StockMovement();
            mv.setBusinessId(businessId);
            mv.setProductId(saved.getId());
            mv.setMovementType("OPENING_STOCK");
            mv.setQuantityChange(opening);
            mv.setBalanceAfter(opening);
            mv.setUnitCost(saved.getPurchasePrice());
            mv.setReferenceType("PRODUCT");
            mv.setReferenceId(saved.getId());
            mv.setNotes("Opening stock on product creation");
            mv.setCreatedByUserId(tenantContext.getCurrentUserId());
            stockMovementRepository.save(mv);
        }

        return getProduct(saved.getId());
    }

    @Transactional
    public ProductResponse updateProduct(Long id, ProductRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Product p = productRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        String sku = req.sku().trim().toUpperCase(Locale.ROOT);
        if (!p.getSku().equalsIgnoreCase(sku) && productRepository.existsByBusinessIdAndSkuIgnoreCase(businessId, sku)) {
            throw new ConflictException("SKU '" + sku + "' already exists for this business.");
        }
        validateCategory(businessId, req.categoryId());

        p.setCategoryId(req.categoryId());
        p.setSku(sku);
        p.setBarcode(trimOrNull(req.barcode()));
        p.setName(req.name().trim());
        p.setDescription(trimOrNull(req.description()));
        p.setUnit(req.unit().trim().toUpperCase(Locale.ROOT));
        p.setPurchasePrice(req.purchasePrice());
        p.setSellingPrice(req.sellingPrice());
        p.setMinStockLevel(req.minStockLevel());

        productRepository.save(p);
        return getProduct(p.getId());
    }

    @Transactional
    public void deactivateProduct(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Product p = productRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));
        p.setActive(false);
        productRepository.save(p);
    }

    private void validateCategory(Long businessId, Long categoryId) {
        if (categoryId != null && categoryRepository.findByIdAndBusinessId(categoryId, businessId).isEmpty()) {
            throw new ResourceNotFoundException("Selected category does not belong to this business.");
        }
    }

    private Map<Long, String> categoryMap(Long businessId) {
        Map<Long, String> map = new HashMap<>();
        for (Category c : categoryRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            map.put(c.getId(), c.getName());
        }
        return map;
    }

    private ProductResponse toResponse(Product p, String categoryName) {
        boolean lowStock = p.isActive() && p.getCurrentStock().compareTo(p.getMinStockLevel()) <= 0;
        return new ProductResponse(
                p.getId(), p.getCategoryId(), categoryName, p.getSku(), p.getBarcode(),
                p.getName(), p.getDescription(), p.getUnit(), p.getPurchasePrice(),
                p.getSellingPrice(), p.getCurrentStock(), p.getMinStockLevel(),
                lowStock, p.isActive(), p.getCreatedAt()
        );
    }

    private String trimOrNull(String v) {
        if (v == null) return null;
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
