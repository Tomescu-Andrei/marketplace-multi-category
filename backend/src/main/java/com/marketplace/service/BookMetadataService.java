package com.marketplace.service;

import com.marketplace.client.OpenLibraryClient;
import com.marketplace.dto.BookMetadataResponse;
import com.marketplace.exception.InvalidListingException;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.model.Isbn;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Optional;

@Service
public class BookMetadataService {
    private record Entry(Optional<BookMetadataResponse> result, long expiresAt) {}

    private final OpenLibraryClient client;
    private final LinkedHashMap<String, Entry> cache = new LinkedHashMap<>();

    public BookMetadataService(OpenLibraryClient client) {
        this.client = client;
    }

    public BookMetadataResponse lookup(String raw) {
        String isbn = Isbn.normalize(raw).orElseThrow(() -> new InvalidListingException("isbn", "ISBN invalid"));
        Entry entry;
        synchronized (cache) {
            entry = cache.get(isbn);
        }
        if (entry == null || System.nanoTime() - entry.expiresAt() >= 0) {
            var result = client.find(isbn);
            var ttl = result.isPresent() ? Duration.ofHours(1) : Duration.ofMinutes(5);
            entry = new Entry(result, System.nanoTime() + ttl.toNanos());
            synchronized (cache) {
                cache.put(isbn, entry);
                if (cache.size() > 500) cache.pollFirstEntry();
            }
        }
        return entry.result().orElseThrow(() -> new ResourceNotFoundException("No matching edition in Open Library"));
    }
}
