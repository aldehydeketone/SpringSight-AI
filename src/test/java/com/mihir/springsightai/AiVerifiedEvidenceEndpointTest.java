package com.mihir.springsightai;

import com.fasterxml.jackson.databind.JsonNode;
import com.mihir.springsightai.ai.dto.AiAnalysisRequest;
import com.mihir.springsightai.ai.dto.AiAnalysisResponse;
import com.mihir.springsightai.ai.dto.VerifiedEvidence;
import com.mihir.springsightai.ai.service.AiOrchestrationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:phase8db;DB_CLOSE_DELAY=-1;MODE=MySQL",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
        }
)
class AiVerifiedEvidenceEndpointTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private AiOrchestrationService aiOrchestrationService;

    @Test
    void rootCauseEndpointSerializesVerifiedEvidenceAlongsideExistingFields() {
        String token = registerAndGetToken("Phase8 User", "user.phase8@example.com");

        AiAnalysisResponse stubResponse = AiAnalysisResponse.builder()
                .rootCause("Connection refused at DatabaseService.java:18")
                .severity("CRITICAL")
                .impact("Startup fails.")
                .recommendedFix("1. Check database connectivity.")
                .preventionSteps("Add readiness probes.")
                .confidence("HIGH")
                .verifiedEvidence(VerifiedEvidence.builder()
                        .status("CONFIRMED")
                        .statusLabel("Fully parsed")
                        .rootExceptionType("java.sql.SQLException")
                        .fileLineReferences(List.of("DatabaseService.java:18"))
                        .suppressedExceptions(List.of("java.io.IOException: close failed"))
                        .build())
                .build();

        when(aiOrchestrationService.processRootCauseAnalysis(any(AiAnalysisRequest.class)))
                .thenReturn(stubResponse);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> body = Map.of(
                "filename", "phase8.log",
                "totalLogs", 10,
                "errorCount", 1,
                "warnCount", 0,
                "infoCount", 9,
                "logFileId", 101L
        );

        ResponseEntity<JsonNode> response = restTemplate.exchange(
                "/api/ai/root-cause",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                JsonNode.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = response.getBody();
        assertThat(json).isNotNull();

        // Existing contract fields preserved
        assertThat(json.get("rootCause").asText()).isEqualTo("Connection refused at DatabaseService.java:18");
        assertThat(json.get("severity").asText()).isEqualTo("CRITICAL");
        assertThat(json.get("confidence").asText()).isEqualTo("HIGH");

        // Additive verifiedEvidence payload
        JsonNode evidence = json.get("verifiedEvidence");
        assertThat(evidence).isNotNull();
        assertThat(evidence.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(evidence.get("statusLabel").asText()).isEqualTo("Fully parsed");
        assertThat(evidence.get("rootExceptionType").asText()).isEqualTo("java.sql.SQLException");
        assertThat(evidence.get("fileLineReferences").get(0).asText()).isEqualTo("DatabaseService.java:18");
        assertThat(evidence.get("suppressedExceptions").get(0).asText()).isEqualTo("java.io.IOException: close failed");
    }

    private String registerAndGetToken(String name, String email) {
        Map<String, String> request = Map.of(
                "name", name,
                "email", email,
                "password", "Password@123"
        );
        ResponseEntity<JsonNode> response = restTemplate.postForEntity("/api/auth/register", request, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        return response.getBody().get("data").get("token").asText();
    }
}
