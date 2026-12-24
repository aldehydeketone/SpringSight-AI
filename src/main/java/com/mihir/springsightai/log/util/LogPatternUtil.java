package com.mihir.springsightai.log.util;

import java.util.regex.Pattern;

/** Compiled patterns shared by the log parser. */
public final class LogPatternUtil {

    /**
     * Date/time accepted by the parser. It supports the traditional logging
     * separator, ISO-8601's {@code T}, optional fractional seconds and an
     * optional UTC/offset suffix.
     */
    public static final String TIMESTAMP_PATTERN =
            "\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2})?";

    /** Standard application log: timestamp, level and message. */
    public static final Pattern LOG_PATTERN = Pattern.compile(
            "^(" + TIMESTAMP_PATTERN + ")\\s+(TRACE|DEBUG|INFO|WARN|ERROR|FATAL|UNKNOWN)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Default Spring Boot console format. Group 3 deliberately contains only
     * the application message; PID, thread and logger are format metadata.
     */
    public static final Pattern SPRING_BOOT_LOG_PATTERN = Pattern.compile(
            "^(" + TIMESTAMP_PATTERN + ")\\s+(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\\s+\\d+\\s+---\\s+\\[[^]]+]\\s+.+?\\s*:\\s*(.*)$",
            Pattern.CASE_INSENSITIVE
    );

    /** Timestamped line with an application-specific, unknown level token. */
    public static final Pattern UNKNOWN_LEVEL_PATTERN = Pattern.compile(
            "^(" + TIMESTAMP_PATTERN + ")\\s+(\\S+)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    /** Lines that belong to the exception emitted by the preceding log entry. */
    public static final Pattern EXCEPTION_CONTINUATION_PATTERN = Pattern.compile(
            "^\\s*(?:" +
                    "at\\s+.+|" +
                    "Caused by:\\s*.+|" +
                    "Suppressed:\\s*.+|" +
                    "\\.\\.\\.\\s+\\d+\\s+more|" +
                    "(?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error)(?::.*)?|" +
                    "SQL(?:State| Error)\\s*:.*|" +
                    "Hibernate\\s*:.*" +
                    ")\\s*$",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Single stack frame line (trimmed).
     * Captures: (1) full class name (optional module prefix), (2) method name,
     * (3) "Native Method" or "Unknown Source" when file/line absent,
     * (4) file name, (5) line number.
     */
    public static final Pattern STACK_FRAME_PATTERN = Pattern.compile(
            "^at\\s+([\\w$./]+)\\.([\\w$<>]+)\\((?:(Native Method|Unknown Source)|([^:()]+?)(?::(\\d+))?)\\)$"
    );

    /** Caused-by header line (trimmed): captures (1) exception type, (2) optional message. */
    public static final Pattern CAUSED_BY_PATTERN = Pattern.compile(
            "^Caused by:\\s*([\\w$.]+)(?::\\s*(.*))?$"
    );

    /** Suppressed header line (trimmed): captures (1) exception type, (2) optional message. */
    public static final Pattern SUPPRESSED_PATTERN = Pattern.compile(
            "^Suppressed:\\s*([\\w$.]+)(?::\\s*(.*))?$"
    );

    /** Truncation indicator line (trimmed): captures (1) frame count N. */
    public static final Pattern TRUNCATION_PATTERN = Pattern.compile(
            "^\\.\\.\\.\\s+(\\d+)\\s+more$"
    );

    /** Bare exception header line (trimmed) without a "Caused by:" prefix. */
    public static final Pattern BARE_EXCEPTION_HEADER_PATTERN = Pattern.compile(
            "^((?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error))(?::\\s*(.*))?$"
    );

    /** Recognized non-structural diagnostic lines (SQL / Hibernate) preserved as additional context. */
    public static final Pattern RECOGNIZED_NON_STRUCTURAL_PATTERN = Pattern.compile(
            "^(?:SQL(?:State| Error)\\s*:.*|Hibernate\\s*:.*)$",
            Pattern.CASE_INSENSITIVE
    );

    private LogPatternUtil() {
        throw new UnsupportedOperationException("LogPatternUtil is a utility class");
    }
}
