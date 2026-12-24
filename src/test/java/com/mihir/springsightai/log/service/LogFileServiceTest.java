package com.mihir.springsightai.log.service;

import com.mihir.springsightai.auth.entity.User;
import com.mihir.springsightai.exception.InvalidFileTypeException;
import com.mihir.springsightai.exception.LogFileNotFoundException;
import com.mihir.springsightai.log.dto.LogFileResponse;
import com.mihir.springsightai.log.entity.LogFile;
import com.mihir.springsightai.log.repository.LogFileRepository;
import com.mihir.springsightai.log.repository.ParsedLogRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LogFileServiceTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsMissingUploadDirectoryAndStoresFileSafely() throws Exception {
        authenticateAs(15L);
        Path nestedUploadDir = tempDir.resolve("nested/uploads");
        assertThat(Files.exists(nestedUploadDir)).isFalse();

        LogFileRepository repo = mock(LogFileRepository.class);
        when(repo.save(any(LogFile.class))).thenAnswer(inv -> {
            LogFile lf = inv.getArgument(0);
            lf.setId(100L);
            return lf;
        });

        LogFileService service = new LogFileService(repo);
        ReflectionTestUtils.setField(service, "uploadDir", nestedUploadDir.toString());

        MockMultipartFile file = new MockMultipartFile(
                "file", "app.log", "text/plain",
                "2026-06-18 10:00:00 INFO Startup ok".getBytes(StandardCharsets.UTF_8)
        );

        LogFileResponse response = service.uploadLogFile(file);

        assertThat(Files.isDirectory(nestedUploadDir)).isTrue();
        assertThat(response.getId()).isEqualTo(100L);
        assertThat(response.getFileName()).isEqualTo("app.log");
        try (var stream = Files.list(nestedUploadDir)) {
            List<Path> files = stream.toList();
            assertThat(files).hasSize(1);
            assertThat(files.get(0).toAbsolutePath().normalize()).startsWith(nestedUploadDir.toAbsolutePath().normalize());
        }
    }

    @Test
    void rejectsPathTraversalFilename() {
        authenticateAs(15L);
        LogFileRepository repo = mock(LogFileRepository.class);
        LogFileService service = new LogFileService(repo);
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());

        MockMultipartFile malicious = new MockMultipartFile(
                "file", "..\\..\\outside.log", "text/plain",
                "2026-06-18 10:00:00 INFO test".getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> service.uploadLogFile(malicious))
                .isInstanceOf(InvalidFileTypeException.class)
                .hasMessageContaining("path traversal");
    }

    @Test
    void parserHandlesMissingPhysicalFileGracefullyWithLogFileNotFoundException() {
        authenticateAs(15L);
        LogFileRepository logFileRepo = mock(LogFileRepository.class);
        ParsedLogRepository parsedLogRepo = mock(ParsedLogRepository.class);

        LogFile missing = LogFile.builder()
                .id(55L)
                .fileName("gone.log")
                .filePath(tempDir.resolve("does-not-exist.log").toString())
                .uploadedByUserId(15L)
                .build();
        when(logFileRepo.findById(55L)).thenReturn(Optional.of(missing));

        LogParserService parserService = new LogParserService(logFileRepo, parsedLogRepo);

        assertThatThrownBy(() -> parserService.parseLogFile(55L))
                .isInstanceOf(LogFileNotFoundException.class)
                .hasMessageContaining("Physical file not found on disk");
    }

    private void authenticateAs(Long userId) {
        User user = new User();
        user.setId(userId);
        user.setEmail("user" + userId + "@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of())
        );
    }
}
