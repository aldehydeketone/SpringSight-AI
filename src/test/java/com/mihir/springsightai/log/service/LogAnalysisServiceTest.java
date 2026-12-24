package com.mihir.springsightai.log.service;

import com.mihir.springsightai.auth.entity.User;
import com.mihir.springsightai.exception.LogFileNotFoundException;
import com.mihir.springsightai.exception.NoParsedLogsException;
import com.mihir.springsightai.exception.UnauthorizedLogFileAccessException;
import com.mihir.springsightai.log.dto.AnalysisResponse;
import com.mihir.springsightai.log.dto.ErrorSummary;
import com.mihir.springsightai.log.dto.RecentError;
import com.mihir.springsightai.log.dto.WarningSummary;
import com.mihir.springsightai.log.entity.LogFile;
import com.mihir.springsightai.log.entity.ParsedLog;
import com.mihir.springsightai.log.repository.LogFileRepository;
import com.mihir.springsightai.log.repository.ParsedLogRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LogAnalysisServiceTest {

    private static final Long FILE_ID = 42L;
    private static final Long OWNER_ID = 10L;

    @Mock
    private LogFileRepository logFileRepository;

    @Mock
    private ParsedLogRepository parsedLogRepository;

    @InjectMocks
    private LogAnalysisService logAnalysisService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void analyzesLevelsTopSummariesRecentErrorsAndGoodHealth() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        LocalDateTime t1 = LocalDateTime.of(2026, 6, 18, 10, 0, 1);
        LocalDateTime t2 = LocalDateTime.of(2026, 6, 18, 10, 0, 2);
        List<ParsedLog> logs = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            logs.add(parsedLog("INFO", "Info message " + i, t1));
        }
        logs.add(parsedLog("warn", "Slow query", t1));
        logs.add(parsedLog("DEBUG", "Debug detail", t1));
        logs.add(parsedLog("TRACE", "Trace detail", t1));
        logs.add(parsedLog("ERROR", "Database timeout", t2));

        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(logs);

        AnalysisResponse response = logAnalysisService.analyzeLogs(FILE_ID);

        assertThat(response.getFileId()).isEqualTo(FILE_ID);
        assertThat(response.getTotalLogs()).isEqualTo(20L);
        assertThat(response.getInfoCount()).isEqualTo(16L);
        assertThat(response.getWarnCount()).isEqualTo(1L);
        assertThat(response.getErrorCount()).isEqualTo(1L);
        assertThat(response.getDebugCount()).isEqualTo(1L);
        assertThat(response.getUnknownCount()).isEqualTo(1L);
        assertThat(response.getHealthStatus()).isEqualTo("GOOD");
        assertThat(response.getTopErrors()).containsExactly(new ErrorSummary("Database timeout", 1L));
        assertThat(response.getTopWarnings()).containsExactly(new WarningSummary("Slow query", 1L));
        assertThat(response.getRecentErrors()).containsExactly(new RecentError(t2, "Database timeout"));
        assertThat(response.getSummary())
                .isEqualTo("Analysis completed. Total logs: 20. Errors detected: 1. Warnings detected: 1. Most common error: Database timeout. System health: GOOD.");
    }

    @Test
    void returnsWarningHealthStatusAtExactFifteenPercentThreshold() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        LocalDateTime base = LocalDateTime.of(2026, 6, 18, 11, 0, 0);
        List<ParsedLog> logs = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            logs.add(parsedLog("INFO", "ok", base));
        }
        for (int i = 0; i < 3; i++) {
            logs.add(parsedLog("ERROR", "boom", base.plusSeconds(i)));
        }
        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(logs);

        AnalysisResponse response = logAnalysisService.analyzeLogs(FILE_ID);

        assertThat(response.getHealthStatus()).isEqualTo("WARNING");
    }

    @Test
    void returnsCriticalHealthStatusWhenErrorPercentageExceedsFifteenPercent() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        LocalDateTime base = LocalDateTime.of(2026, 6, 18, 12, 0, 0);
        List<ParsedLog> logs = List.of(
                parsedLog("INFO", "ok", base),
                parsedLog("ERROR", "failure", base.plusSeconds(1))
        );
        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(logs);

        AnalysisResponse response = logAnalysisService.analyzeLogs(FILE_ID);

        assertThat(response.getHealthStatus()).isEqualTo("CRITICAL");
        assertThat(response.getSummary()).contains("System health: CRITICAL.");
    }

    @Test
    void limitsTopErrorsAndWarningsToFiveAndRecentErrorsToTenInDescendingTimestampOrder() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        LocalDateTime base = LocalDateTime.of(2026, 6, 18, 13, 0, 0);
        List<ParsedLog> logs = new ArrayList<>();

        // 6 distinct errors with frequencies 6, 5, 4, 3, 2, 1 (21 error entries total)
        int sec = 0;
        for (int e = 1; e <= 6; e++) {
            for (int count = 0; count < e; count++) {
                logs.add(parsedLog("ERROR", "err-" + e, base.plusSeconds(sec++)));
            }
        }
        // 6 distinct warnings with frequencies 6, 5, 4, 3, 2, 1
        for (int w = 1; w <= 6; w++) {
            for (int count = 0; count < w; count++) {
                logs.add(parsedLog("WARN", "warn-" + w, base.plusSeconds(sec++)));
            }
        }
        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(logs);

        AnalysisResponse response = logAnalysisService.analyzeLogs(FILE_ID);

        assertThat(response.getTopErrors()).containsExactly(
                new ErrorSummary("err-6", 6L),
                new ErrorSummary("err-5", 5L),
                new ErrorSummary("err-4", 4L),
                new ErrorSummary("err-3", 3L),
                new ErrorSummary("err-2", 2L)
        );
        assertThat(response.getTopWarnings()).containsExactly(
                new WarningSummary("warn-6", 6L),
                new WarningSummary("warn-5", 5L),
                new WarningSummary("warn-4", 4L),
                new WarningSummary("warn-3", 3L),
                new WarningSummary("warn-2", 2L)
        );
        assertThat(response.getRecentErrors()).hasSize(10);
        assertThat(response.getRecentErrors().get(0).getTimestamp())
                .isAfter(response.getRecentErrors().get(9).getTimestamp());
        assertThat(response.getRecentErrors().get(0).getMessage()).isEqualTo("err-6");
    }

    @Test
    void handlesLogsWithNoErrorsAndReportsNoneInSummary() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));
        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(List.of(
                parsedLog("INFO", "Application started", LocalDateTime.of(2026, 6, 18, 9, 0, 0))
        ));

        AnalysisResponse response = logAnalysisService.analyzeLogs(FILE_ID);

        assertThat(response.getHealthStatus()).isEqualTo("GOOD");
        assertThat(response.getTopErrors()).isEmpty();
        assertThat(response.getRecentErrors()).isEmpty();
        assertThat(response.getSummary()).contains("Most common error: None.");
    }

    @Test
    void throwsLogFileNotFoundExceptionWhenFileDoesNotExist() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> logAnalysisService.analyzeLogs(FILE_ID))
                .isInstanceOf(LogFileNotFoundException.class)
                .hasMessage("Log file not found");
    }

    @Test
    void throwsUnauthorizedExceptionWhenUserDoesNotOwnLogFile() {
        authenticateAs(999L);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        assertThatThrownBy(() -> logAnalysisService.analyzeLogs(FILE_ID))
                .isInstanceOf(UnauthorizedLogFileAccessException.class);
    }

    @Test
    void throwsIllegalStateExceptionWhenAuthenticatedUserIsUnavailable() {
        SecurityContextHolder.clearContext();
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));

        assertThatThrownBy(() -> logAnalysisService.analyzeLogs(FILE_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Authenticated user is unavailable");
    }

    @Test
    void throwsNoParsedLogsExceptionWhenNoParsedLogsExist() {
        authenticateAs(OWNER_ID);
        when(logFileRepository.findById(FILE_ID)).thenReturn(Optional.of(logFile(FILE_ID, OWNER_ID)));
        when(parsedLogRepository.findByLogFileId(FILE_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> logAnalysisService.analyzeLogs(FILE_ID))
                .isInstanceOf(NoParsedLogsException.class)
                .hasMessage("No parsed logs available. Parse file first.");
    }

    private void authenticateAs(Long userId) {
        User user = new User();
        user.setId(userId);
        user.setEmail("user" + userId + "@example.com");
        user.setPassword("secret");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of())
        );
    }

    private LogFile logFile(Long id, Long uploadedByUserId) {
        LogFile file = new LogFile();
        file.setId(id);
        file.setUploadedByUserId(uploadedByUserId);
        file.setFileName("application.log");
        return file;
    }

    private ParsedLog parsedLog(String level, String message, LocalDateTime timestamp) {
        return ParsedLog.builder()
                .logFileId(FILE_ID)
                .logLevel(level)
                .message(message)
                .timestamp(timestamp)
                .build();
    }
}
