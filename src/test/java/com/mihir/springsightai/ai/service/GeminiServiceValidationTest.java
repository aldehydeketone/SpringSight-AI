package com.mihir.springsightai.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mihir.springsightai.ai.dto.AiAnalysisResponse;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.service.ExceptionChainParser;
import com.mihir.springsightai.log.service.ExceptionChainParser.TerminationReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GeminiServiceValidationTest {

    private GeminiService geminiService;
    private final ExceptionChainParser parser = new ExceptionChainParser();

    @BeforeEach
    void setUp() {
        geminiService = new GeminiService(
                "test-key",
                "http://localhost:8080/mock",
                new ObjectMapper(),
                WebClient.builder().build()
        );
    }

    @Test
    void rejectsFakeFileLineEvenWhenLineNumberExistsElsewhereInEvidence() {
        String raw = """
                com.example.AppException: startup failed
                \tat com.example.DatabaseService.connect(DatabaseService.java:18)""";
        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        // Prompt also contains ":18" in a timestamp, which previously fooled the loose ":\d+" matcher.
        String prompt = "Timestamp 2026-06-18 10:15:18\nDatabaseService.java:18";

        AiAnalysisResponse ai = AiAnalysisResponse.builder()
                .rootCause("Failure at DatabaseService.java:18 caused by java.sql.SQLException, see also FakeService.java:18")
                .impact("Users see errors while calling connect()")
                .recommendedFix("1. Inspect DatabaseService.java:18 and check OrderService timeout logic.")
                .preventionSteps("Add retries.")
                .severity("HIGH")
                .confidence("HIGH")
                .build();

        GeminiService.ValidationResult result =
                geminiService.validateAndSanitizeResponse(ai, prompt, List.of(chain));

        assertThat(result.hallucinated()).isTrue();
        assertThat(result.removedCount()).isEqualTo(2); // FakeService.java:18 + java.sql.SQLException
        String rootCause = result.sanitizedResponse().getRootCause();
        assertThat(rootCause)
                .contains("DatabaseService.java:18")
                .contains("[unverified reference removed]")
                .doesNotContain("FakeService.java:18")
                .doesNotContain("java.sql.SQLException");
        // Bare class names, method names, and reasoning prose must remain untouched.
        assertThat(result.sanitizedResponse().getImpact()).contains("connect()");
        assertThat(result.sanitizedResponse().getRecommendedFix()).contains("OrderService timeout logic");
        // Binary downgrade to LOW on any removal.
        assertThat(result.sanitizedResponse().getConfidence()).isEqualTo("LOW");
    }

    @Test
    void preservesValidFileLineAndExceptionTypeAndKeepsConfidence() {
        String raw = """
                com.example.AppException: startup failed
                Caused by: java.sql.SQLException: connection refused
                \tat com.example.DatabaseService.connect(DatabaseService.java:18)""";
        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        AiAnalysisResponse ai = AiAnalysisResponse.builder()
                .rootCause("SQLException thrown at DatabaseService.java:18 because connection was refused.")
                .impact("Service startup fails.")
                .recommendedFix("1. Check DB connectivity at DatabaseService.java:18.")
                .preventionSteps("Add health checks.")
                .severity("CRITICAL")
                .confidence("HIGH")
                .build();

        GeminiService.ValidationResult result =
                geminiService.validateAndSanitizeResponse(ai, raw, List.of(chain));

        assertThat(result.hallucinated()).isFalse();
        assertThat(result.sanitizedResponse().getConfidence()).isEqualTo("HIGH");
        assertThat(result.sanitizedResponse().getRootCause())
                .contains("SQLException")
                .contains("DatabaseService.java:18");
    }
}
