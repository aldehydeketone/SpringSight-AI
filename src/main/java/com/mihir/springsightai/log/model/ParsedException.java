package com.mihir.springsightai.log.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Plain Java node representing a single exception in a reconstructed cause/suppressed tree.
 */
public class ParsedException {

    private String exceptionType;
    private String message;
    private List<StackFrame> frames = new ArrayList<>();
    private Integer truncatedFrameCount;
    private ParsedException causedBy;
    private List<ParsedException> suppressed = new ArrayList<>();
    private List<String> additionalContext = new ArrayList<>();
    private boolean malformed = false;

    public ParsedException(String exceptionType, String message) {
        this.exceptionType = exceptionType;
        this.message = message;
    }

    public String getExceptionType() {
        return exceptionType;
    }

    public void setExceptionType(String exceptionType) {
        this.exceptionType = exceptionType;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public List<StackFrame> getFrames() {
        return frames;
    }

    public void setFrames(List<StackFrame> frames) {
        this.frames = frames != null ? frames : new ArrayList<>();
    }

    public Integer getTruncatedFrameCount() {
        return truncatedFrameCount;
    }

    public void setTruncatedFrameCount(Integer truncatedFrameCount) {
        this.truncatedFrameCount = truncatedFrameCount;
    }

    public ParsedException getCausedBy() {
        return causedBy;
    }

    public void setCausedBy(ParsedException causedBy) {
        this.causedBy = causedBy;
    }

    public List<ParsedException> getSuppressed() {
        return suppressed;
    }

    public void setSuppressed(List<ParsedException> suppressed) {
        this.suppressed = suppressed != null ? suppressed : new ArrayList<>();
    }

    public List<String> getAdditionalContext() {
        return additionalContext;
    }

    public void setAdditionalContext(List<String> additionalContext) {
        this.additionalContext = additionalContext != null ? additionalContext : new ArrayList<>();
    }

    public boolean isMalformed() {
        return malformed;
    }

    public void setMalformed(boolean malformed) {
        this.malformed = malformed;
    }
}
