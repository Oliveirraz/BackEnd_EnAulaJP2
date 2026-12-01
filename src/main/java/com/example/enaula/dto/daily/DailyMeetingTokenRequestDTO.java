package com.example.enaula.dto.daily;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DailyMeetingTokenRequestDTO(
        Properties properties
) {
    public record Properties(
            @JsonProperty("room_name")
            String roomName,

            @JsonProperty("user_name")
            String userName,

            @JsonProperty("is_owner")
            Boolean isOwner,

            @JsonProperty("exp")
            Long expiration,

            @JsonProperty("enable_recording")
            String enableRecording,

            @JsonProperty("start_cloud_recording")
            Boolean startCloudRecording
    ) {
    }
}