package com.mihir.springsightai.log.model;

/**
 * Plain Java root container for a reconstructed exception chain.
 */
public class ExceptionChain {

    private final ParsedException topException;
    private final String rawStackTrace;
    private final ChainCompletenessStatus chainCompletenessStatus;

    public ExceptionChain(ParsedException topException,
                          String rawStackTrace,
                          ChainCompletenessStatus chainCompletenessStatus) {
        this.topException = topException;
        this.rawStackTrace = rawStackTrace;
        this.chainCompletenessStatus = chainCompletenessStatus;
    }

    public ParsedException getTopException() {
        return topException;
    }

    public String getRawStackTrace() {
        return rawStackTrace;
    }

    public ChainCompletenessStatus getChainCompletenessStatus() {
        return chainCompletenessStatus;
    }

    /**
     * Walks the {@code causedBy} chain starting at {@link #topException} and returns
     * the deepest node (or {@code null} if {@link #topException} is {@code null}).
     */
    public ParsedException rootException() {
        ParsedException current = topException;
        if (current == null) {
            return null;
        }
        while (current.getCausedBy() != null) {
            current = current.getCausedBy();
        }
        return current;
    }
}
