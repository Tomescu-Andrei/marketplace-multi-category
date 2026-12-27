package com.marketplace.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.marketplace.dto.BookMetadataResponse;
import com.marketplace.exception.BookLookupUnavailableException;
import com.marketplace.model.Isbn;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class OpenLibraryClient {
    private static final String FIELDS = "key,author_name,editions,editions.key,editions.title,editions.isbn,"
            + "editions.publish_date,editions.publisher,editions.language";
    private static final Pattern YEAR = Pattern.compile("\\b[1-9][0-9]{3}\\b");
    private static final Locale ROMANIAN = Locale.forLanguageTag("ro");
    private final RestClient http;
    private long nextRequest = System.nanoTime();

    public OpenLibraryClient(RestClient openLibraryRestClient) {
        this.http = openLibraryRestClient;
    }

    public Optional<BookMetadataResponse> find(String isbn) {
        reserveRequest(false);
        JsonNode response;
        try {
            response = http.get().uri("/search.json?q=isbn:{isbn}&fields={fields}&limit=5", isbn, FIELDS)
                    .retrieve().body(JsonNode.class);
        } catch (RestClientException ex) {
            throw new BookLookupUnavailableException();
        }
        if (response == null || !response.path("docs").isArray()) throw new BookLookupUnavailableException();
        for (var work : response.path("docs")) {
            for (var edition : work.path("editions").path("docs")) {
                boolean matches = edition.path("isbn").valueStream()
                        .anyMatch(id -> Isbn.normalize(id.asText()).filter(isbn::equals).isPresent());
                if (!matches) continue;
                String title = edition.path("title").asText("").strip();
                var year = YEAR.matcher(edition.path("publish_date").path(0).asText(""));
                return Optional.of(new BookMetadataResponse(isbn,
                        title.isEmpty() || title.length() > 200 ? null : title,
                        join(work.path("author_name")), join(edition.path("publisher")),
                        year.find() ? Integer.valueOf(year.group()) : null,
                        language(edition.path("language").path(0).asText("")),
                        pageCount(edition.path("key").asText(""))));
            }
        }
        return Optional.empty();
    }

    // Only the edition record reliably exposes the page count. Keep the search result on failure.
    private Integer pageCount(String key) {
        if (!key.matches("/books/OL[0-9]+M")) return null;
        try {
            reserveRequest(true);
            var edition = http.get().uri(key + ".json").retrieve().body(JsonNode.class);
            if (edition == null || !key.equals(edition.path("key").asText())) return null;
            var count = edition.path("number_of_pages");
            return count.isIntegralNumber() && count.canConvertToInt() && count.intValue() > 0 ? count.intValue() : null;
        } catch (RestClientException | BookLookupUnavailableException ex) {
            return null;
        }
    }

    // Space all outbound requests by one second per instance. Only the optional second call can wait.
    private void reserveRequest(boolean followUp) {
        long wait;
        synchronized (this) {
            long now = System.nanoTime();
            wait = nextRequest - now;
            if (wait > 0 && !followUp) throw new BookLookupUnavailableException();
            nextRequest = now + Math.max(0, wait) + Duration.ofSeconds(1).toNanos();
        }
        if (wait > 0) {
            try {
                Thread.sleep(Duration.ofNanos(wait));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BookLookupUnavailableException();
            }
        }
    }

    private static String join(JsonNode values) {
        String text = values.valueStream().filter(JsonNode::isTextual).map(value -> value.asText().strip())
                .filter(value -> !value.isEmpty()).distinct().collect(Collectors.joining(", "));
        return text.isEmpty() || text.length() > 1000 ? null : text;
    }

    private static String language(String code) {
        if (!code.matches("[a-z]{2,3}")) return null;
        if ("rum".equals(code)) return "Română";
        for (String id : Locale.getISOLanguages()) {
            Locale locale = Locale.forLanguageTag(id);
            if (id.equals(code) || locale.getISO3Language().equals(code)) {
                String name = locale.getDisplayLanguage(ROMANIAN);
                return name.substring(0, 1).toUpperCase(ROMANIAN) + name.substring(1);
            }
        }
        return code;
    }
}
