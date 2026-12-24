package com.mihir.springsightai.log.model;

/**
 * Structural parsing confidence for a reconstructed {@link ExceptionChain}.
 *
 * <p>This indicates how cleanly the stack trace text was parsed — not whether
 * the application-level root cause is proven beyond doubt.
 */
public enum ChainCompletenessStatus {
    CONFIRMED,
    PARTIAL,
    UNKNOWN
}
