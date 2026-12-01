
package com.example.enaula.service;

import com.example.enaula.dto.daily.DailyMeetingTokenRequestDTO;
import com.example.enaula.dto.daily.DailyMeetingTokenResponseDTO;
import com.example.enaula.dto.daily.DailyRoomRequestDTO;
import com.example.enaula.dto.daily.DailyRoomResponseDTO;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class DailyService {

    private final RestClient dailyRestClient;

    public DailyRoomResponseDTO criarSalaComGravacao() {

        DailyRoomRequestDTO requestBody = new DailyRoomRequestDTO(
                "private",
                new DailyRoomRequestDTO.DailyRoomProperties("cloud")
        );

        DailyRoomResponseDTO response = dailyRestClient.post()
                .uri("/rooms")
                .body(requestBody)
                .retrieve()
                .body(DailyRoomResponseDTO.class);

        if (response == null
                || response.url() == null
                || response.url().isBlank()
                || response.name() == null
                || response.name().isBlank()) {

            throw new IllegalStateException(
                    "A Daily não retornou os dados necessários para criar a sala."
            );
        }

        return response;
    }

    public String gerarToken(
            String nomeSala,
            String nomeParticipante,
            boolean professor
    ) {

        if (nomeSala == null || nomeSala.isBlank()) {
            throw new IllegalArgumentException(
                    "O nome da sala é obrigatório."
            );
        }

        if (nomeParticipante == null || nomeParticipante.isBlank()) {
            throw new IllegalArgumentException(
                    "O nome do participante é obrigatório."
            );
        }

        long expiracao = Instant.now()
                .plus(4, ChronoUnit.HOURS)
                .getEpochSecond();

        DailyMeetingTokenRequestDTO.Properties properties =
                new DailyMeetingTokenRequestDTO.Properties(
                        nomeSala,
                        nomeParticipante,
                        professor,
                        expiracao,
                        professor ? "cloud" : null,
                        professor
                );

        DailyMeetingTokenResponseDTO response = dailyRestClient.post()
                .uri("/meeting-tokens")
                .body(new DailyMeetingTokenRequestDTO(properties))
                .retrieve()
                .body(DailyMeetingTokenResponseDTO.class);

        if (response == null
                || response.token() == null
                || response.token().isBlank()) {

            throw new IllegalStateException(
                    "A Daily não retornou um token válido."
            );
        }

        return response.token();
    }

    public String gerarLinkEntrada(
            String urlSala,
            String token
    ) {

        if (urlSala == null || urlSala.isBlank()) {
            throw new IllegalArgumentException(
                    "A URL da sala não foi informada."
            );
        }

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException(
                    "O token de acesso não foi informado."
            );
        }

        return urlSala
                + (urlSala.contains("?") ? "&" : "?")
                + "t=" + token;
    }

    /**
     * Busca a gravação mais recente que já foi finalizada
     * pela Daily para a sala da aula.
     */
    public String buscarIdUltimaGravacaoConcluida(
            String nomeSala
    ) {

        if (nomeSala == null || nomeSala.isBlank()) {
            throw new IllegalArgumentException(
                    "A sala Daily da aula não está cadastrada."
            );
        }

        JsonNode resposta = dailyRestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/recordings")
                        .queryParam("room_name", nomeSala)
                        .queryParam("limit", 100)
                        .build())
                .retrieve()
                .body(JsonNode.class);

        JsonNode gravacoes =
                resposta == null ? null : resposta.path("data");

        if (gravacoes == null || !gravacoes.isArray()) {
            return null;
        }

        JsonNode maisRecente = null;
        long maiorTimestamp = Long.MIN_VALUE;

        for (JsonNode gravacao : gravacoes) {

            String status = gravacao
                    .path("status")
                    .asText("");

            String sala = gravacao
                    .path("room_name")
                    .asText(nomeSala);

            String id = gravacao
                    .path("id")
                    .asText("");

            if (!"finished".equalsIgnoreCase(status)
                    || !nomeSala.equals(sala)
                    || id.isBlank()) {
                continue;
            }

            long timestamp = gravacao
                    .path("start_ts")
                    .asLong(0);

            if (maisRecente == null
                    || timestamp > maiorTimestamp) {

                maisRecente = gravacao;
                maiorTimestamp = timestamp;
            }
        }

        return maisRecente == null
                ? null
                : maisRecente.path("id").asText(null);
    }

    /**
     * Solicita à Daily um link temporário para baixar
     * o arquivo de gravação.
     */
    public String gerarLinkDownloadGravacao(
            String recordingId
    ) {

        if (recordingId == null || recordingId.isBlank()) {
            throw new IllegalArgumentException(
                    "ID da gravação Daily não informado."
            );
        }

        JsonNode resposta = dailyRestClient.get()
                .uri(
                        "/recordings/{id}/access-link?valid_for_secs=3600",
                        recordingId
                )
                .retrieve()
                .body(JsonNode.class);

        String link = resposta == null
                ? null
                : resposta.path("download_link").asText(null);

        if (link == null || link.isBlank()) {
            throw new IllegalStateException(
                    "A Daily não retornou o link de download da gravação."
            );
        }

        return link;
    }
}
