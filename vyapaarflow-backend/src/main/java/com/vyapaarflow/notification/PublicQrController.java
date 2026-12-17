package com.vyapaarflow.notification;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/public/qr")
public class PublicQrController {

    private final SignedQrService signedQrService;

    public PublicQrController(SignedQrService signedQrService) {
        this.signedQrService = signedQrService;
    }

    @GetMapping("/{businessId}")
    public ResponseEntity<byte[]> getSignedQr(
            @PathVariable Long businessId,
            @RequestParam("exp") long exp,
            @RequestParam("sig") String sig) {
        Optional<SignedQrService.QrBinary> binary = signedQrService.resolveVerifiedQr(businessId, exp, sig);
        if (binary.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        SignedQrService.QrBinary qr = binary.get();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.parseMediaType(qr.mimeType()).toString())
                .body(qr.bytes());
    }
}
