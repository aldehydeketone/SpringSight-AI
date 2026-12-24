package com.mihir.springsightai.ai.service;

import com.mihir.springsightai.log.model.ExceptionChain;

import java.util.List;
import java.util.Map;

/**
 * Immutable value object carrying enriched log context for the AI prompt.
 *
 * <p>Built by {@link LogAiContextBuilder} from {@code ParsedLog} records and
 * passed directly to {@link PromptBuilder#buildRootCausePrompt(Object, LogAiContext)}.
 * This type is intentionally package-private — it is an internal detail of the
 * AI service layer and must never be exposed as a REST DTO or API contract.
 */
record LogAiContext(
        Map<String, Long> exceptionFrequency,
        List<String> errorLogLines,
        List<String> warnLogLines,
        List<String> stackTraceFragments,
        String earliestTimestamp,
        String latestTimestamp,
        List<ExceptionChain> exceptionChains
) {

    /** Backward-compatible constructor when no structured exception chains are available. */
    LogAiContext(
            Map<String, Long> exceptionFrequency,
            List<String> errorLogLines,
            List<String> warnLogLines,
            List<String> stackTraceFragments,
            String earliestTimestamp,
            String latestTimestamp
    ) {
        this(exceptionFrequency, errorLogLines, warnLogLines, stackTraceFragments,
                earliestTimestamp, latestTimestamp, List.of());
    }

    /** Returns {@code true} when no meaningful diagnostic data was extracted. */
    boolean isEmpty() {
        return errorLogLines.isEmpty() && warnLogLines.isEmpty();
    }
}
