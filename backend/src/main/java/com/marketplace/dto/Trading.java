package com.marketplace.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class Trading {
    private Trading() {}

    public record Seller(long id, String username, String displayName, OffsetDateTime createdAt, int soldCount) {}
    public record Profile(Seller seller, List<ListingResponse> listings) {}
    public record Text(@NotBlank @Size(max = 2000) @jakarta.validation.constraints.Pattern(regexp = "[^\\x00]*") String body) {}
    public record ThreadInfo(long id, long listingId, String title, String otherName,
                             String preview, OffsetDateTime updatedAt, int unread) {}
    public record Message(long id, long conversationId, long senderId, String body, OffsetDateTime sentAt) {}
    public record ThreadPage(ThreadInfo conversation, List<Message> messages) {}
}
