package com.marketplace.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class OpenLibraryConfig {
    @Bean
    RestClient openLibraryRestClient(RestClient.Builder builder,
                                     @Value("${OPEN_LIBRARY_CONTACT:}") String contact) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        String agent = "MultiCategoryMarketplace/1.0" + (contact.isBlank() ? "" : " (" + contact.strip() + ")");
        return builder.baseUrl("https://openlibrary.org")
                .defaultHeader(HttpHeaders.USER_AGENT, agent)
                .requestFactory(factory).build();
    }
}
