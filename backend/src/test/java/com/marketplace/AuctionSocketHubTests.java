package com.marketplace;

import com.marketplace.dto.AuctionResponse;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.service.AuctionSocketHub;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuctionSocketHubTests {
    @Test
    void sendsSnapshotAndBroadcastsThenStopsAfterDisconnect() throws Exception {
        var repository = mock(AuctionRepository.class);
        var session = mock(WebSocketSession.class);
        var auction = new AuctionResponse(42, 3, OffsetDateTime.now(), OffsetDateTime.now().plusHours(1),
                new java.math.BigDecimal("100.00"), new java.math.BigDecimal("5.00"), null, "OPEN", null, null, 0);
        when(repository.findByListingId(42)).thenReturn(Optional.of(auction));
        when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/auctions/42"));
        when(session.isOpen()).thenReturn(true);
        var hub = new AuctionSocketHub(repository, Jackson2ObjectMapperBuilder.json().build());

        hub.afterConnectionEstablished(session);
        verify(session).sendMessage(argThat(message -> message instanceof TextMessage text
                && payloadContains(text, "\"type\":\"snapshot\"")));
        hub.publish(42, "bid", auction, java.util.Map.of("amount", 110));
        verify(session).sendMessage(argThat(message -> message instanceof TextMessage text
                && payloadContains(text, "\"type\":\"bid\"")));

        hub.afterConnectionClosed(session, org.springframework.web.socket.CloseStatus.NORMAL);
        hub.publish(42, "status", auction, null);
        verify(session, never()).sendMessage(argThat(message -> message instanceof TextMessage text
                && payloadContains(text, "\"type\":\"status\"")));
    }

    private boolean payloadContains(TextMessage message, String value) {
        return message.getPayload().contains(value);
    }
}
