package com.marketplace.service;

import com.marketplace.dto.CategoryDetailsResponse;
import com.marketplace.dto.SpecificationFilter;
import com.marketplace.exception.InvalidListingException;
import com.marketplace.model.Isbn;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SpecificationFilters {
    private SpecificationFilters() {}

    static boolean isFilter(String key) {
        return key.startsWith("spec.") || key.startsWith("minSpec.") || key.startsWith("maxSpec.");
    }

    static List<SpecificationFilter> parse(CategoryDetailsResponse category, Map<String, List<String>> parameters) {
        Map<String, String> values = new HashMap<>();
        parameters.forEach((key, entries) -> {
            if (!isFilter(key)) return;
            if (entries.size() != 1 || entries.getFirst().isBlank() || entries.getFirst().length() > 1000) {
                throw new InvalidListingException(key, "Introdu o singură valoare pentru fiecare filtru.");
            }
            values.put(key, entries.getFirst().strip());
        });
        List<SpecificationFilter> filters = new ArrayList<>();
        for (var definition : category.attributes()) {
            String code = definition.code();
            String key = "spec." + code;
            String value = values.remove(key);
            if ("NUMBER".equals(definition.dataType())) {
                String min = values.remove("minSpec." + code);
                String max = values.remove("maxSpec." + code);
                if (value == null && min == null && max == null) continue;
                if (value != null && (min != null || max != null)) {
                    throw new InvalidListingException(key, "Alege o valoare exactă sau un interval.");
                }
                var lower = number(key, value == null ? min : value);
                var upper = number(key, value == null ? max : value);
                if (lower != null && upper != null && lower.compareTo(upper) > 0) {
                    throw new InvalidListingException(key, "Minimul trebuie să fie cel mult egal cu maximul.");
                }
                filters.add(new SpecificationFilter(code, null, null, lower, upper));
            } else if (value != null) {
                if ("BOOLEAN".equals(definition.dataType())) {
                    if (!value.equals("true") && !value.equals("false")) {
                        throw new InvalidListingException(key, "Alege true sau false.");
                    }
                    filters.add(new SpecificationFilter(code, null, Boolean.valueOf(value), null, null));
                } else {
                    if ("isbn".equals(code)) value = Isbn.normalize(value)
                            .orElseThrow(() -> new InvalidListingException(key, "ISBN invalid."));
                    filters.add(new SpecificationFilter(code, value, null, null, null));
                }
            }
        }
        if (!values.isEmpty()) throw new InvalidListingException(values.keySet().iterator().next(),
                "Filtrul nu este disponibil pentru această categorie sau acest tip de atribut.");
        return filters;
    }

    private static BigDecimal number(String key, String raw) {
        if (raw == null) return null;
        if (!raw.matches("-?[0-9]{1,20}(?:[.][0-9]{1,12})?")) {
            throw new InvalidListingException(key, "Valoare numerică invalidă.");
        }
        return new BigDecimal(raw);
    }
}
