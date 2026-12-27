package com.marketplace.service;

import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Comparator;

@Service
public class BookValuationService {
    static final List<String> CONDITIONS = List.of("Uzată", "Bună", "Foarte bună", "Ca nouă");
    private final ListingRepository listings;
    private final CategoryService categories;
    public BookValuationService(ListingRepository listings, CategoryService categories) {
        this.listings = listings;
        this.categories = categories;
    }

    public record Estimate(String status, BigDecimal amount, String currency, int comparableCount) {}
    private record Neighbor(int distance, BigDecimal price) {}

    @Transactional(readOnly = true)
    public Estimate estimate(long id) {
        var book = listings.findById(id).orElseThrow(() -> new ResourceNotFoundException("Listing not found"));
        if (!"books".equals(categories.findById(book.categoryId()).slug()))
            throw new ResourceNotFoundException("Book listing not found");
        var isbn = book.attributes().get("isbn");
        var condition = book.attributes().get("book_condition");
        if (isbn == null || isbn.isNull() || condition == null || !CONDITIONS.contains(condition.asText()))
            return new Estimate("MISSING_ATTRIBUTES", null, book.currency(), 0);
        int grade = CONDITIONS.indexOf(condition.asText());
        var nearest = listings.bookComparables(book, isbn.asText()).stream()
                .filter(row -> CONDITIONS.contains(row.condition()))
                .map(row -> new Neighbor(Math.abs(grade - CONDITIONS.indexOf(row.condition())), row.price()))
                .filter(n -> n.distance() <= 1)
                .sorted(Comparator.comparingInt(Neighbor::distance)).limit(5).toList();
        if (nearest.size() < 3) return new Estimate("INSUFFICIENT_DATA", null, book.currency(), nearest.size());
        BigDecimal sum = BigDecimal.ZERO;
        int weights = 0;
        for (var n : nearest) {
            int weight = n.distance() == 0 ? 2 : 1;
            sum = sum.add(n.price().multiply(BigDecimal.valueOf(weight)));
            weights += weight;
        }
        return new Estimate("LOCAL_ASKING_PRICES", sum.divide(BigDecimal.valueOf(weights), 2, RoundingMode.HALF_UP),
                book.currency(), nearest.size());
    }
}
