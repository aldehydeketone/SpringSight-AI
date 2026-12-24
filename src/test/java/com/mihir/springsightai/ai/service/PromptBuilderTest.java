package com.mihir.springsightai.ai.service;

import com.mihir.springsightai.ai.dto.AiAnalysisRequest;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.service.ExceptionChainParser;
import com.mihir.springsightai.log.service.ExceptionChainParser.TerminationReason;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PromptBuilderTest {

    private final ExceptionChainParser parser = new ExceptionChainParser();

    @Test
    void appendsVerifiedChainSuppressedAndIncompleteSectionsWhenPresent() {
        String raw = """
                com.example.AppException: top
                \tat com.example.App.main(App.java:10)
                \tSuppressed: java.io.IOException: close failed
                \t\tat com.example.Stream.close(Stream.java:20)
                Caused by: java.sql.SQLException: connection refused
                \tat com.example.DatabaseService.connect(DatabaseService.java:18)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.EOF);
        LogAiContext context = new LogAiContext(
                Map.of("java.sql.SQLException", 1L),
                List.of("[2026-06-18 10:00:00] [ERROR] top"),
                List.of(),
                List.of(),
                "2026-06-18 10:00:00",
                "2026-06-18 10:00:00",
                List.of(chain)
        );

        AiAnalysisRequest request = new AiAnalysisRequest();
        request.setFilename("app.log");
        request.setTotalLogs(10);
        request.setErrorCount(1);
        request.setWarnCount(0);
        request.setInfoCount(9);

        String prompt = PromptBuilder.buildRootCausePrompt(request, context);

        assertThat(prompt)
                .contains("=== VERIFIED EXCEPTION CHAIN (Java-extracted, structural ground truth) ===")
                .contains("DatabaseService.java:18")
                .contains("=== SUPPRESSED EXCEPTIONS (secondary — do NOT treat as root cause) ===")
                .contains("java.io.IOException: close failed")
                .contains("=== INCOMPLETE OR UNCERTAIN EVIDENCE ===")
                .contains("Partially parsed — log may be incomplete");
    }

    @Test
    void omitsNewSectionsWhenNoExceptionChainsExist() {
        LogAiContext context = new LogAiContext(
                Map.of(),
                List.of("[2026-06-18 10:00:00] [ERROR] generic error"),
                List.of(),
                List.of(),
                "2026-06-18 10:00:00",
                "2026-06-18 10:00:00"
        );

        AiAnalysisRequest request = new AiAnalysisRequest();
        request.setFilename("app.log");
        request.setTotalLogs(5);
        request.setErrorCount(1);
        request.setWarnCount(0);
        request.setInfoCount(4);

        String prompt = PromptBuilder.buildRootCausePrompt(request, context);

        assertThat(prompt)
                .doesNotContain("=== VERIFIED EXCEPTION CHAIN")
                .doesNotContain("=== SUPPRESSED EXCEPTIONS")
                .doesNotContain("=== INCOMPLETE OR UNCERTAIN EVIDENCE");
    }
}
