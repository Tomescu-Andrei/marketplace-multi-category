package com.marketplace.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.repository.AuctionRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AuctionSocketHub extends TextWebSocketHandler {
    private final AuctionRepository repository;
    private final ObjectMapper mapper;
    private final ConcurrentHashMap<Long, Set<WebSocketSession>> sessions = new ConcurrentHashMap<>();

    public AuctionSocketHub(AuctionRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        long listingId = listingId(session);
        sessions.computeIfAbsent(listingId, ignored -> ConcurrentHashMap.newKeySet()).add(session);
        var auction = repository.findByListingId(listingId).orElse(null);
        session.sendMessage(new TextMessage(mapper.writeValueAsString(
                auction == null ? new SocketEvent("error", null, null) : new SocketEvent("snapshot", auction, null))));
    }

    @Override public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        long listingId = listingId(session);
        var group = sessions.get(listingId);
        if (group != null) {
            group.remove(session);
            if (group.isEmpty()) sessions.remove(listingId, group);
        }
    }

    public void publish(long listingId, String type, Object auction, Object bid) {
        var group = sessions.get(listingId);
        if (group == null) return;
        final TextMessage message;
        try { message = new TextMessage(mapper.writeValueAsString(new SocketEvent(type, auction, bid))); }
        catch (Exception exception) { return; }
        for (var session : group) {
            try { if (session.isOpen()) session.sendMessage(message); }
            catch (Exception exception) { try { session.close(CloseStatus.SERVER_ERROR); } catch (Exception ignored) { } }
        }
    }

    private long listingId(WebSocketSession session) {
        String path = session.getUri().getPath();
        return Long.parseLong(path.substring(path.lastIndexOf('/') + 1));
    }

    private record SocketEvent(String type, Object auction, Object bid) { }
}
