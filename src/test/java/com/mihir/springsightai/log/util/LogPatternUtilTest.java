package com.mihir.springsightai.log.util;

import org.junit.jupiter.api.Test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class LogPatternUtilTest {

    @Test
    void matchesSpringBootLogAndExtractsApplicationMessage() throws Exception {
        Matcher matcher = pattern("SPRING_BOOT_LOG_PATTERN").matcher(
                "2026-06-18 10:15:21.112 INFO 12456 --- [main] c.s.SpringSightApplication : Starting");

        assertThat(matcher.matches()).isTrue();
        assertThat(matcher.group(1)).isEqualTo("2026-06-18 10:15:21.112");
        assertThat(matcher.group(2)).isEqualTo("INFO");
        assertThat(matcher.group(3)).isEqualTo("Starting");
    }

    @Test
    void matchesIsoTimestampsAndAdditionalLevels() throws Exception {
        Pattern logPattern = pattern("LOG_PATTERN");

        assertThat(logPattern.matcher("2026-06-18T10:15:21.123Z TRACE tracing request").matches()).isTrue();
        assertThat(logPattern.matcher("2026-06-18T10:15:21+05:30 FATAL database unavailable").matches()).isTrue();
    }

    @Test
    void recognizesFrameworkAndDatabaseExceptionContinuations() throws Exception {
        Pattern continuation = pattern("EXCEPTION_CONTINUATION_PATTERN");

        assertThat(continuation.matcher("org.hibernate.exception.ConstraintViolationException: could not execute statement").matches()).isTrue();
        assertThat(continuation.matcher("java.sql.SQLIntegrityConstraintViolationException: duplicate key").matches()).isTrue();
        assertThat(continuation.matcher("io.jsonwebtoken.ExpiredJwtException: JWT expired").matches()).isTrue();
        assertThat(continuation.matcher("Caused by: java.lang.NullPointerException").matches()).isTrue();
    }

    @Test
    void matchesStackFramesIncludingNativeAndUnknownSource() throws Exception {
        Pattern frame = pattern("STACK_FRAME_PATTERN");

        Matcher standard = frame.matcher("at com.example.DatabaseService.connect(DatabaseService.java:18)");
        assertThat(standard.matches()).isTrue();
        assertThat(standard.group(1)).isEqualTo("com.example.DatabaseService");
        assertThat(standard.group(2)).isEqualTo("connect");
        assertThat(standard.group(3)).isNull();
        assertThat(standard.group(4)).isEqualTo("DatabaseService.java");
        assertThat(standard.group(5)).isEqualTo("18");

        Matcher nativeMethod = frame.matcher("at sun.nio.ch.Net.connect0(Native Method)");
        assertThat(nativeMethod.matches()).isTrue();
        assertThat(nativeMethod.group(3)).isEqualTo("Native Method");
        assertThat(nativeMethod.group(4)).isNull();
        assertThat(nativeMethod.group(5)).isNull();

        Matcher unknownSource = frame.matcher("at com.example.GeneratedProxy.invoke(Unknown Source)");
        assertThat(unknownSource.matches()).isTrue();
        assertThat(unknownSource.group(3)).isEqualTo("Unknown Source");
        assertThat(unknownSource.group(4)).isNull();
        assertThat(unknownSource.group(5)).isNull();
    }

    @Test
    void matchesCausedBySuppressedTruncationBareHeaderAndDiagnosticLines() throws Exception {
        Matcher causedBy = pattern("CAUSED_BY_PATTERN").matcher("Caused by: java.sql.SQLException: Connection refused");
        assertThat(causedBy.matches()).isTrue();
        assertThat(causedBy.group(1)).isEqualTo("java.sql.SQLException");
        assertThat(causedBy.group(2)).isEqualTo("Connection refused");

        Matcher causedByNoMsg = pattern("CAUSED_BY_PATTERN").matcher("Caused by: java.lang.NullPointerException");
        assertThat(causedByNoMsg.matches()).isTrue();
        assertThat(causedByNoMsg.group(1)).isEqualTo("java.lang.NullPointerException");
        assertThat(causedByNoMsg.group(2)).isNull();

        Matcher suppressed = pattern("SUPPRESSED_PATTERN").matcher("Suppressed: java.io.IOException: Stream closed");
        assertThat(suppressed.matches()).isTrue();
        assertThat(suppressed.group(1)).isEqualTo("java.io.IOException");
        assertThat(suppressed.group(2)).isEqualTo("Stream closed");

        Matcher truncation = pattern("TRUNCATION_PATTERN").matcher("... 14 more");
        assertThat(truncation.matches()).isTrue();
        assertThat(truncation.group(1)).isEqualTo("14");

        Matcher bareHeader = pattern("BARE_EXCEPTION_HEADER_PATTERN")
                .matcher("org.springframework.beans.factory.BeanCreationException: Error creating bean");
        assertThat(bareHeader.matches()).isTrue();
        assertThat(bareHeader.group(1)).isEqualTo("org.springframework.beans.factory.BeanCreationException");
        assertThat(bareHeader.group(2)).isEqualTo("Error creating bean");

        Pattern diagnostic = pattern("RECOGNIZED_NON_STRUCTURAL_PATTERN");
        assertThat(diagnostic.matcher("SQLState: 23000").matches()).isTrue();
        assertThat(diagnostic.matcher("SQL Error: 1062").matches()).isTrue();
        assertThat(diagnostic.matcher("Hibernate: insert into users (id) values (?)").matches()).isTrue();
        assertThat(diagnostic.matcher("at com.example.Foo.bar(Foo.java:10)").matches()).isFalse();
    }

    private Pattern pattern(String fieldName) throws Exception {
        Class<?> util = Class.forName("com.mihir.springsightai.log.util.LogPatternUtil");
        return (Pattern) util.getField(fieldName).get(null);
    }
}
