package com.marketplace.config;

import com.marketplace.service.AuctionSocketHub;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class AuctionWebSocketConfig implements WebSocketConfigurer {
    private final AuctionSocketHub socketHub;
    public AuctionWebSocketConfig(AuctionSocketHub socketHub) { this.socketHub = socketHub; }
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socketHub, "/ws/auctions/*");
    }
}
