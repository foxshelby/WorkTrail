package com.worktrail.api.web;

import com.worktrail.api.security.PairingService;
import com.worktrail.api.web.dto.PairingRequest;
import com.worktrail.api.web.dto.PairingResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PairController {

    private final PairingService pairingService;

    public PairController(PairingService pairingService) {
        this.pairingService = pairingService;
    }

    @PostMapping("/pair")
    public PairingResponse pair(
            @Valid @RequestBody PairingRequest request,
            HttpServletRequest httpRequest) {
        return pairingService.pair(
                request.vaultId(),
                request.deviceName(),
                request.pairingCode(),
                httpRequest.getRemoteAddr());
    }
}
