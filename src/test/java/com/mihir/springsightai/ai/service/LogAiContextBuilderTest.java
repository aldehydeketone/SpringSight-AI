package com.mihir.springsightai.ai.service;

import com.mihir.springsightai.log.entity.ParsedLog;
import com.mihir.springsightai.log.model.ChainCompletenessStatus;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.repository.ParsedLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LogAiContextBuilderTest {

    @Mock
    private ParsedLogRepository parsedLogRepository;

    @InjectMocks
    private LogAiContextBuilder builder;

    @Test
    void returnsEmptyContextWhenNoErrorOrWarnLogsExist() {
        when(parsedLogRepository.findByLogFileIdAndLogLevelIn(1L, List.of("ERROR", "WARN")))
                .thenReturn(List.of());

        LogAiContext ctx = builder.build(1L);

        assertThat(ctx.isEmpty()).isTrue();
        assertThat(ctx.exceptionChains()).isEmpty();
    }

    @Test
    void reconstructsConfirmedChainWhenFollowedByAnotherPersistedLog() {
        String rawBlock = """
                org.springframework.beans.factory.BeanCreationException: Error creating bean
                \tat com.example.App.start(App.java:10)
                Caused by: java.sql.SQLException: Connection refused
                \tat com.example.DatabaseService.connect(DatabaseService.java:18)""";

        ParsedLog error = ParsedLog.builder()
                .id(10L)
                .logFileId(5L)
                .logLevel("ERROR")
                .timestamp(LocalDateTime.of(2026, 6, 18, 10, 0, 1))
                .message("Application run failed\n" + rawBlock)
                .rawExceptionBlock(rawBlock)
                .build();
        ParsedLog followingInfo = ParsedLog.builder()
                .id(11L)
                .logFileId(5L)
                .logLevel("INFO")
                .timestamp(LocalDateTime.of(2026, 6, 18, 10, 0, 2))
                .message("Shutdown complete")
                .build();

        when(parsedLogRepository.findByLogFileIdAndLogLevelIn(5L, List.of("ERROR", "WARN")))
                .thenReturn(List.of(error));
        when(parsedLogRepository.findByLogFileId(5L))
                .thenReturn(List.of(error, followingInfo));

        LogAiContext ctx = builder.build(5L);

        assertThat(ctx.exceptionChains()).hasSize(1);
        ExceptionChain chain = ctx.exceptionChains().get(0);
        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.rootException().getExceptionType()).isEqualTo("java.sql.SQLException");
        // No duplicate raw stack trace fragment when structured ExceptionChain is available.
        assertThat(ctx.stackTraceFragments()).isEmpty();
        // Existing exceptionFrequency extraction still works.
        assertThat(ctx.exceptionFrequency()).containsKey("java.sql.SQLException");
    }

    @Test
    void marksChainPartialWhenErrorIsLastRowForFile() {
        String rawBlock = """
                java.lang.IllegalStateException: Boom
                \tat com.example.Worker.run(Worker.java:25)""";

        ParsedLog error = ParsedLog.builder()
                .id(20L)
                .logFileId(6L)
                .logLevel("ERROR")
                .timestamp(LocalDateTime.of(2026, 6, 18, 10, 0, 5))
                .message(rawBlock)
                .rawExceptionBlock(rawBlock)
                .build();

        when(parsedLogRepository.findByLogFileIdAndLogLevelIn(6L, List.of("ERROR", "WARN")))
                .thenReturn(List.of(error));
        when(parsedLogRepository.findByLogFileId(6L))
                .thenReturn(List.of(error));

        LogAiContext ctx = builder.build(6L);

        assertThat(ctx.exceptionChains()).hasSize(1);
        assertThat(ctx.exceptionChains().get(0).getChainCompletenessStatus())
                .isEqualTo(ChainCompletenessStatus.PARTIAL);
    }
}
