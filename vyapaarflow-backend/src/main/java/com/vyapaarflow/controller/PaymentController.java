package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.*;
import com.vyapaarflow.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PaymentResponse>>> list() {
        return ResponseEntity.ok(ApiResponse.ok("Payments loaded.", paymentService.listPayments()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<PaymentResponse>> record(@Valid @RequestBody PaymentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Payment recorded and allocated.", paymentService.recordPayment(request)));
    }

    @GetMapping("/outstanding")
    public ResponseEntity<ApiResponse<OutstandingSummaryResponse>> outstanding() {
        return ResponseEntity.ok(ApiResponse.ok("Outstanding summary loaded.", paymentService.getOutstandingSummary()));
    }
}
