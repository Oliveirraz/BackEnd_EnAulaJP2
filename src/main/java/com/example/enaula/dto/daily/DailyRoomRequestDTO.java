package com.example.enaula.dto.daily;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DailyRoomRequestDTO(
        String privacy,
        DailyRoomProperties properties
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyRoomProperties(
            @JsonProperty("enable_recording")
            String enableRecording
    ) {
    }
}