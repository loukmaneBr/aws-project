package com.aulara.organization.controller;

import com.aulara.organization.dto.response.PricingBandResponse;
import com.aulara.organization.service.PricingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The public price list (Phase I) — an UNAUTHENTICATED surface for a marketing/pricing page, alongside
 * the public school directory. The gateway opens {@code GET /api/public/**} and strips client identity
 * headers; this endpoint reads only the global band catalog (no tenant data, no ids), so it is safe with
 * no caller context. Reads only.
 */
@RestController
@RequestMapping("/api/public/pricing")
public class PublicPricingController {

    private final PricingService pricing;

    public PublicPricingController(PricingService pricing) {
        this.pricing = pricing;
    }

    @GetMapping
    public List<PricingBandResponse> pricing() {
        return pricing.publicCatalog();
    }
}
