package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.PartyDtos.*;
import com.vyapaarflow.entity.Supplier;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.SupplierLedgerRepository;
import com.vyapaarflow.repository.SupplierRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final SupplierLedgerRepository ledgerRepository;
    private final TenantContext tenantContext;

    public SupplierService(
            SupplierRepository supplierRepository,
            SupplierLedgerRepository ledgerRepository,
            TenantContext tenantContext) {
        this.supplierRepository = supplierRepository;
        this.ledgerRepository = ledgerRepository;
        this.tenantContext = tenantContext;
    }

    public List<SupplierResponse> listSuppliers() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .map(this::toResponse)
                .toList();
    }

    public SupplierResponse getSupplier(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Supplier s = supplierRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));
        return toResponse(s);
    }

    @Transactional
    public SupplierResponse createSupplier(SupplierRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Supplier s = new Supplier();
        s.setBusinessId(businessId);
        s.setName(req.name().trim());
        s.setPhone(req.phone().trim());
        s.setEmail(trimOrNull(req.email()));
        s.setAddress(trimOrNull(req.address()));
        s.setGstNumber(trimOrNull(req.gstNumber()));
        return toResponse(supplierRepository.save(s));
    }

    @Transactional
    public SupplierResponse updateSupplier(Long id, SupplierRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Supplier s = supplierRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));
        s.setName(req.name().trim());
        s.setPhone(req.phone().trim());
        s.setEmail(trimOrNull(req.email()));
        s.setAddress(trimOrNull(req.address()));
        s.setGstNumber(trimOrNull(req.gstNumber()));
        return toResponse(supplierRepository.save(s));
    }

    public List<LedgerEntryResponse> getLedger(Long supplierId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        getSupplier(supplierId);
        return ledgerRepository.findAllByBusinessIdAndSupplierIdOrderByCreatedAtDescIdDesc(businessId, supplierId)
                .stream()
                .map(e -> new LedgerEntryResponse(
                        e.getId(), e.getEntryType(), e.getReferenceType(), e.getReferenceId(),
                        e.getDebitAmount(), e.getCreditAmount(), e.getBalanceAfter(),
                        e.getDescription(), e.getCreatedAt()
                ))
                .toList();
    }

    public SupplierResponse toResponse(Supplier s) {
        return new SupplierResponse(
                s.getId(), s.getName(), s.getPhone(), s.getEmail(), s.getAddress(),
                s.getGstNumber(), s.getTotalPurchases(), s.getTotalPaid(),
                s.getOutstandingBalance(), s.getCreatedAt()
        );
    }

    private String trimOrNull(String v) {
        if (v == null) return null;
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
