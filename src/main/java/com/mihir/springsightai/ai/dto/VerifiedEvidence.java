package com.mihir.springsightai.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Additive DTO carrying Java-verified structural exception evidence alongside
 * an AI root-cause analysis response.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VerifiedEvidence {

    /** Structural status enum name: CONFIRMED, PARTIAL, or UNKNOWN. */
    private String status;

    /** User-facing status label mapped from {@code ChainCompletenessStatus}. */
    private String statusLabel;

    /** Deepest {@code causedBy} exception type from the primary chain, if available. */
    private String rootExceptionType;

    /** Verified {@code File.java:line} citations extracted from stack frames. */
    private List<String> fileLineReferences;

    /** Suppressed exception descriptions (secondary — not root cause). */
    private List<String> suppressedExceptions;
}
