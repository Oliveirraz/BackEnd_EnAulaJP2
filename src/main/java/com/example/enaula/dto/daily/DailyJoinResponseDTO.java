package com.example.enaula.dto.daily;

public record DailyJoinResponseDTO(
        String url,
        String roomName,
        String participantName,
        String role
) {
}