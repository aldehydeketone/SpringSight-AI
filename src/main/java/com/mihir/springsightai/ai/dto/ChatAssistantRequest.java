package com.mihir.springsightai.ai.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class ChatAssistantRequest {

    @NotBlank(message = "Message is required")
    @Size(max = 2000, message = "Message must be 2000 characters or fewer")
    private String message;

    @Valid
    @Size(max = 10, message = "Chat history can contain at most 10 messages")
    private List<ChatTurn> history = List.of();

    @Data
    public static class ChatTurn {
        @NotBlank
        @Pattern(regexp = "user|assistant", message = "Chat role must be user or assistant")
        private String role;

        @NotBlank
        @Size(max = 2000, message = "Chat history messages must be 2000 characters or fewer")
        private String content;
    }
}
