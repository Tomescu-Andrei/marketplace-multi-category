package com.marketplace.controller;

import com.marketplace.dto.PcPartProduct;
import com.marketplace.service.PcPartCatalogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class PcPartCatalogController {
    private final PcPartCatalogService catalog;

    public PcPartCatalogController(PcPartCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/v1/products/pc-parts/{slug}")
    public List<PcPartProduct> search(@PathVariable String slug, @RequestParam String q) {
        return catalog.search(slug, q);
    }
}
