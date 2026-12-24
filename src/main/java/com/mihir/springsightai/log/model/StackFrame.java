package com.mihir.springsightai.log.model;

/**
 * Plain Java representation of a single stack-trace frame parsed from a log line.
 */
public class StackFrame {

    private final String className;
    private final String methodName;
    private final String fileName;
    private final Integer lineNumber;
    private final String rawLine;

    public StackFrame(String className, String methodName, String fileName, Integer lineNumber, String rawLine) {
        this.className = className;
        this.methodName = methodName;
        this.fileName = fileName;
        this.lineNumber = lineNumber;
        this.rawLine = rawLine;
    }

    public String getClassName() {
        return className;
    }

    public String getMethodName() {
        return methodName;
    }

    public String getFileName() {
        return fileName;
    }

    public Integer getLineNumber() {
        return lineNumber;
    }

    public String getRawLine() {
        return rawLine;
    }
}
