package com.mihir.springsightai;

import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionHardeningPhase1Test {

    @Test
    void prodProfileFailsFastWhenRequiredSecretsAreMissing() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(SpringsightAiApplication.class)
                .profiles("prod")
                .web(WebApplicationType.NONE)
                .run("--spring.main.banner-mode=off"))
                .isInstanceOf(Exception.class);
    }

    @SpringBootTest(
            webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = {
                    "spring.profiles.active=prod",
                    "SPRING_DATASOURCE_URL=jdbc:h2:mem:prodcorstest;DB_CLOSE_DELAY=-1;MODE=MySQL",
                    "SPRING_DATASOURCE_USERNAME=sa",
                    "SPRING_DATASOURCE_PASSWORD=",
                    "spring.datasource.driver-class-name=org.h2.Driver",
                    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
                    "JWT_SECRET=test-only-signing-key-value-for-prod-cors-verification",
                    "GEMINI_API_KEY=test-only-gemini-key",
                    "CORS_ALLOWED_ORIGINS=https://springsight.vercel.app"
            }
    )
    static class ProdCorsTest {

        @Autowired
        private TestRestTemplate restTemplate;

        @Test
        void acceptsConfiguredVercelOriginAndRejectsUnauthorizedOrigin() {
            HttpHeaders allowedHeaders = new HttpHeaders();
            allowedHeaders.setOrigin("https://springsight.vercel.app");
            ResponseEntity<String> allowed = restTemplate.exchange(
                    "/v3/api-docs",
                    HttpMethod.GET,
                    new HttpEntity<>(allowedHeaders),
                    String.class
            );
            assertThat(allowed.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(allowed.getHeaders().getAccessControlAllowOrigin())
                    .isEqualTo("https://springsight.vercel.app");

            HttpHeaders blockedHeaders = new HttpHeaders();
            blockedHeaders.setOrigin("https://evil.example.com");
            ResponseEntity<String> blocked = restTemplate.exchange(
                    "/v3/api-docs",
                    HttpMethod.GET,
                    new HttpEntity<>(blockedHeaders),
                    String.class
            );
            assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        }
    }
}
