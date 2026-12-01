package com.example.enaula.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class DailyConfig {

    @Value("${daily.api-key:}")
    private String apiKey;

    @Value("${daily.api-url:https://api.daily.co/v1}")
    private String apiUrl;

    @Bean
    public RestClient dailyRestClient() {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "A chave da Daily.co não foi configurada. " +
                            "Configure a variável de ambiente DAILY_API_KEY."
            );
        }

        return RestClient.builder()
                .baseUrl(apiUrl.trim())
                .defaultHeader(
                        "Authorization",
                        "Bearer " + apiKey.trim()
                )
                .defaultHeader(
                        "Content-Type",
                        "application/json"
                )
                .build();
    }
}