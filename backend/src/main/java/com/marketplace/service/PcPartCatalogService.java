package com.marketplace.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.PcPartProduct;
import com.marketplace.exception.InvalidListingException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

@Service
public class PcPartCatalogService {
    private final Map<String, List<PcPartProduct>> catalog;

    public PcPartCatalogService(ObjectMapper mapper) throws IOException {
        var resource = new ClassPathResource("valuation/pc-catalog.json.gz");
        try (var input = new GZIPInputStream(resource.getInputStream())) {
            catalog = mapper.readValue(input, new TypeReference<>() {});
        }
    }

    public List<PcPartProduct> search(String slug, String query) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.length() < 2 || term.length() > 100) {
            throw new InvalidListingException("q", "Caută după un model de 2 până la 100 de caractere.");
        }
        return catalog.getOrDefault(slug, List.of()).stream()
                .filter(p -> p.name().toLowerCase(Locale.ROOT).contains(term))
                .limit(10).toList();
    }
}
