package com.mihir.springsightai.log.service;

import com.mihir.springsightai.log.model.ChainCompletenessStatus;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.model.ParsedException;
import com.mihir.springsightai.log.model.StackFrame;
import com.mihir.springsightai.log.util.LogPatternUtil;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, stateless parser that reconstructs a structured {@link ExceptionChain}
 * from a raw multi-line exception block captured during log parsing.
 *
 * <p>Has no Spring or database dependencies so it can be unit-tested in isolation.
 */
public class ExceptionChainParser {

    static final int MAX_CHAIN_DEPTH = 50;
    static final int MAX_FRAMES_PER_EXCEPTION = 200;

    private static final Pattern EMBEDDED_EXCEPTION_HEADER = Pattern.compile(
            "((?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error))(?::\\s*(.*))?$"
    );

    /** How the exception block ended in the originating log file. */
    public enum TerminationReason {
        NEW_ENTRY_BOUNDARY,
        EOF
    }

    private record Entry(ParsedException node, int base) {
    }

    private record HeaderParseResult(ParsedException node, boolean looksGeneric, boolean headerFailed) {
    }

    public ExceptionChain parse(String rawExceptionBlock, TerminationReason terminationReason) {
        if (rawExceptionBlock == null || rawExceptionBlock.isBlank()) {
            return new ExceptionChain(null, rawExceptionBlock, ChainCompletenessStatus.UNKNOWN);
        }

        TerminationReason effectiveTermination =
                terminationReason != null ? terminationReason : TerminationReason.EOF;

        String[] lines = rawExceptionBlock.split("\n", -1);
        int headerIndex = findFirstNonBlankIndex(lines);
        if (headerIndex < 0) {
            return new ExceptionChain(null, rawExceptionBlock, ChainCompletenessStatus.UNKNOWN);
        }

        HeaderParseResult initialHeader = parseTopHeader(lines[headerIndex].trim());
        ParsedException topException = initialHeader.node();
        boolean topLooksGeneric = initialHeader.looksGeneric();
        boolean headerFailed = initialHeader.headerFailed();

        Deque<Entry> stack = new ArrayDeque<>();
        stack.push(new Entry(topException, 0));

        int totalNodes = 1;
        boolean seenFirstBodyLine = false;

        for (int i = headerIndex + 1; i < lines.length; i++) {
            String raw = lines[i];
            if (raw.isBlank()) {
                continue;
            }

            boolean isFirstBodyLine = !seenFirstBodyLine;
            seenFirstBodyLine = true;

            int indent = countLeadingWhitespace(raw);
            String trimmed = raw.trim();

            Matcher frameMatcher = LogPatternUtil.STACK_FRAME_PATTERN.matcher(trimmed);
            if (frameMatcher.matches()) {
                ParsedException current = stack.peek().node();
                if (current.getFrames().size() >= MAX_FRAMES_PER_EXCEPTION) {
                    current.setMalformed(true);
                    break;
                }
                current.getFrames().add(buildFrame(frameMatcher, raw));
                continue;
            }

            Matcher truncationMatcher = LogPatternUtil.TRUNCATION_PATTERN.matcher(trimmed);
            if (truncationMatcher.matches()) {
                stack.peek().node().setTruncatedFrameCount(Integer.parseInt(truncationMatcher.group(1)));
                continue;
            }

            Matcher causedByMatcher = LogPatternUtil.CAUSED_BY_PATTERN.matcher(trimmed);
            if (causedByMatcher.matches()) {
                if (totalNodes >= MAX_CHAIN_DEPTH) {
                    stack.peek().node().setMalformed(true);
                    break;
                }
                while (!stack.isEmpty() && stack.peek().base() > indent) {
                    stack.pop();
                }
                ParsedException newEx = new ParsedException(
                        causedByMatcher.group(1),
                        normalizeOptionalMessage(causedByMatcher.group(2))
                );
                if (stack.isEmpty() || stack.peek().base() != indent) {
                    newEx.setMalformed(true);
                    if (!stack.isEmpty()) {
                        stack.peek().node().setCausedBy(newEx);
                    }
                    stack.push(new Entry(newEx, indent));
                } else {
                    ParsedException parent = stack.peek().node();
                    parent.setCausedBy(newEx);
                    stack.pop();
                    stack.push(new Entry(newEx, indent));
                }
                totalNodes++;
                continue;
            }

            Matcher suppressedMatcher = LogPatternUtil.SUPPRESSED_PATTERN.matcher(trimmed);
            if (suppressedMatcher.matches()) {
                if (totalNodes >= MAX_CHAIN_DEPTH) {
                    stack.peek().node().setMalformed(true);
                    break;
                }
                while (!stack.isEmpty() && stack.peek().base() > (indent - 1)) {
                    stack.pop();
                }
                ParsedException newEx = new ParsedException(
                        suppressedMatcher.group(1),
                        normalizeOptionalMessage(suppressedMatcher.group(2))
                );
                if (stack.isEmpty() || stack.peek().base() != (indent - 1)) {
                    newEx.setMalformed(true);
                    if (!stack.isEmpty()) {
                        stack.peek().node().getSuppressed().add(newEx);
                    }
                    stack.push(new Entry(newEx, indent));
                } else {
                    // Do NOT pop: parent may have multiple suppressed siblings at the same indent.
                    ParsedException parent = stack.peek().node();
                    parent.getSuppressed().add(newEx);
                    stack.push(new Entry(newEx, indent));
                }
                totalNodes++;
                continue;
            }

            if (LogPatternUtil.RECOGNIZED_NON_STRUCTURAL_PATTERN.matcher(trimmed).matches()) {
                stack.peek().node().getAdditionalContext().add(trimmed);
                continue;
            }

            Matcher bareHeaderMatcher = LogPatternUtil.BARE_EXCEPTION_HEADER_PATTERN.matcher(trimmed);
            if (bareHeaderMatcher.matches() && isFirstBodyLine && topLooksGeneric) {
                topException = new ParsedException(
                        bareHeaderMatcher.group(1),
                        normalizeOptionalMessage(bareHeaderMatcher.group(2))
                );
                topLooksGeneric = false;
                headerFailed = false;
                stack.clear();
                stack.push(new Entry(topException, 0));
                totalNodes = 1;
                continue;
            }

            // Unrecognized line: mark current node malformed; raw text remains intact in rawStackTrace.
            stack.peek().node().setMalformed(true);
        }

        ChainCompletenessStatus status = computeStatus(topException, headerFailed, effectiveTermination);
        return new ExceptionChain(topException, rawExceptionBlock, status);
    }

    private HeaderParseResult parseTopHeader(String trimmedHeader) {
        Matcher bare = LogPatternUtil.BARE_EXCEPTION_HEADER_PATTERN.matcher(trimmedHeader);
        if (bare.matches()) {
            return new HeaderParseResult(
                    new ParsedException(bare.group(1), normalizeOptionalMessage(bare.group(2))),
                    false,
                    false
            );
        }

        Matcher caused = LogPatternUtil.CAUSED_BY_PATTERN.matcher(trimmedHeader);
        if (caused.matches()) {
            return new HeaderParseResult(
                    new ParsedException(caused.group(1), normalizeOptionalMessage(caused.group(2))),
                    false,
                    false
            );
        }

        Matcher embedded = EMBEDDED_EXCEPTION_HEADER.matcher(trimmedHeader);
        if (embedded.find()) {
            return new HeaderParseResult(
                    new ParsedException(embedded.group(1), normalizeOptionalMessage(embedded.group(2))),
                    false,
                    false
            );
        }

        return new HeaderParseResult(new ParsedException("UNKNOWN", trimmedHeader), true, true);
    }

    private StackFrame buildFrame(Matcher matcher, String rawLine) {
        String className = matcher.group(1);
        String methodName = matcher.group(2);
        String special = matcher.group(3);
        String fileName = special != null ? null : matcher.group(4);
        Integer lineNumber = null;
        if (special == null && matcher.group(5) != null) {
            lineNumber = Integer.parseInt(matcher.group(5));
        }
        return new StackFrame(className, methodName, fileName, lineNumber, rawLine);
    }

    private ChainCompletenessStatus computeStatus(ParsedException top,
                                                  boolean headerFailed,
                                                  TerminationReason terminationReason) {
        if (top == null || headerFailed) {
            return ChainCompletenessStatus.UNKNOWN;
        }
        if (terminationReason == TerminationReason.EOF) {
            return ChainCompletenessStatus.PARTIAL;
        }
        if (containsMalformed(top)) {
            return ChainCompletenessStatus.PARTIAL;
        }

        ParsedException deepest = top;
        while (deepest.getCausedBy() != null) {
            deepest = deepest.getCausedBy();
        }
        if (deepest != top && deepest.getFrames().isEmpty()) {
            return ChainCompletenessStatus.PARTIAL;
        }

        return ChainCompletenessStatus.CONFIRMED;
    }

    private boolean containsMalformed(ParsedException node) {
        if (node == null) {
            return false;
        }
        if (node.isMalformed()) {
            return true;
        }
        for (ParsedException suppressed : node.getSuppressed()) {
            if (containsMalformed(suppressed)) {
                return true;
            }
        }
        return containsMalformed(node.getCausedBy());
    }

    private int findFirstNonBlankIndex(String[] lines) {
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                return i;
            }
        }
        return -1;
    }

    private int countLeadingWhitespace(String line) {
        int count = 0;
        while (count < line.length() && Character.isWhitespace(line.charAt(count))) {
            count++;
        }
        return count;
    }

    private String normalizeOptionalMessage(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        return message.trim();
    }
}
