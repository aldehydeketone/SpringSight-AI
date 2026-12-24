package com.mihir.springsightai.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mihir.springsightai.ai.dto.AiAnalysisRequest;
import com.mihir.springsightai.ai.dto.AiAnalysisResponse;
import com.mihir.springsightai.ai.dto.VerifiedEvidence;
import com.mihir.springsightai.auth.entity.User;
import com.mihir.springsightai.log.entity.LogFile;
import com.mihir.springsightai.log.model.ChainCompletenessStatus;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.model.ParsedException;
import com.mihir.springsightai.log.model.StackFrame;
import com.mihir.springsightai.log.repository.LogFileRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Service to interact with Google Gemini API.
 * Uses Gemini 2.5 Flash model via REST API with WebClient.
 * Supports both raw text generation and structured root cause analysis.
 */
@Service
@Slf4j
public class GeminiService {

    private static final String DEFAULT_GEMINI_API_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_RETRIES = 3;
    private static final long[] RETRY_DELAYS_SECONDS = {2L, 4L, 8L};
    private static final Pattern FILE_LINE_CLAIM_PATTERN = Pattern.compile(
            "([A-Za-z_$][\\w$]*\\.java):(\\d+)"
    );
    private static final Pattern EXCEPTION_TYPE_CLAIM_PATTERN = Pattern.compile(
            "\\b(?:[a-z_][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error)\\b|\\b[A-Z][A-Za-z0-9_]*(?:Exception|Error)\\b"
    );
    private static final String UNVERIFIED_REPLACEMENT = "[unverified reference removed]";

    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String geminiApiUrl;
    private final boolean debugReturnRawError;
    private final LogAiContextBuilder contextBuilder;
    private final LogFileRepository logFileRepository;

    @Autowired
    public GeminiService(
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.api.url:" + DEFAULT_GEMINI_API_URL + "}") String geminiApiUrl,
            @Value("${gemini.debug.return-raw-error:true}") boolean debugReturnRawError,
            ObjectMapper objectMapper,
            LogAiContextBuilder contextBuilder,
            LogFileRepository logFileRepository
    ) {
        this(apiKey, geminiApiUrl, debugReturnRawError, objectMapper, contextBuilder, logFileRepository,
                WebClient.builder().baseUrl(geminiApiUrl).build());
    }

    GeminiService(String apiKey, String geminiApiUrl, boolean debugReturnRawError,
                  ObjectMapper objectMapper, LogAiContextBuilder contextBuilder, LogFileRepository logFileRepository, WebClient webClient) {
        this.apiKey = apiKey;
        this.geminiApiUrl = geminiApiUrl;
        this.debugReturnRawError = debugReturnRawError;
        this.objectMapper = objectMapper;
        this.contextBuilder = contextBuilder;
        this.logFileRepository = logFileRepository;
        this.webClient = webClient;
        log.info("[GeminiService] Initialized with Gemini 2.5 Flash model");
        log.info("[GeminiService] Gemini config loaded. url={}, apiKeyConfigured={}, debugReturnRawError={}",
                geminiApiUrl, isApiKeyConfigured(), debugReturnRawError);
    }

    /** Package-private constructor for unit tests — no context builder needed for non-enriched tests. */
    GeminiService(String apiKey, String geminiApiUrl, ObjectMapper objectMapper, WebClient webClient) {
        this(apiKey, geminiApiUrl, false, objectMapper, null, null, webClient);
    }

    /**
     * Sends a prompt to Gemini API and returns the text response.
     */
    public String generateContent(String prompt) {
        log.info("[GeminiService] generateContent prompt length={}", prompt == null ? 0 : prompt.length());
        return callGeminiApi(prompt);
    }

    /**
     * Generates AI Root Cause Analysis from log analysis data.
     *
     * <p>When {@link AiAnalysisRequest#getLogFileId()} is present and a
     * {@link LogAiContextBuilder} is available, the method fetches detailed
     * {@code ParsedLog} records and builds an enriched prompt. Otherwise it
     * falls back to the summary-only prompt for backward compatibility.
     *
     * @param request the analysis request from the client
     * @return structured AI diagnosis
     */
    public AiAnalysisResponse generateRootCauseAnalysis(AiAnalysisRequest request) {
        log.info("[GeminiService] Starting root cause analysis for file: {}", request.getFilename());

        // Build prompt — enriched path when logFileId is available, summary path otherwise
        String prompt;
        List<ExceptionChain> exceptionChains = List.of();
        Long resolvedLogFileId = resolveLogFileId(request);
        boolean contextEnabled = contextBuilder != null && resolvedLogFileId != null;
        log.info("[GeminiService] AI Context Builder: {}", contextEnabled ? "ENABLED" : "FALLBACK");
        if (contextEnabled) {
            log.info("[GeminiService] Resolved logFileId={} — building enriched AI context", resolvedLogFileId);
            LogAiContext context = contextBuilder.build(resolvedLogFileId);
            exceptionChains = context.exceptionChains() != null ? context.exceptionChains() : List.of();
            int parsedLogCount = context.errorLogLines().size() + context.warnLogLines().size();
            log.info("[GeminiService] Parsed Logs Used: {}", parsedLogCount);
            log.info("[GeminiService] ERROR count: {}", context.errorLogLines().size());
            log.info("[GeminiService] WARN count: {}", context.warnLogLines().size());
            log.info("[GeminiService] INFO count: {}", Math.max(0, request.getInfoCount()));
            log.info("[GeminiService] Number of log lines sent to Gemini: {}", parsedLogCount + context.stackTraceFragments().size() + context.exceptionFrequency().size());
            if (context.isEmpty()) {
                log.warn("[GeminiService] Enriched context is empty for logFileId={} — falling back to summary prompt",
                        resolvedLogFileId);
                log.info("[GeminiService] AI Context Builder: FALLBACK");
                prompt = PromptBuilder.buildRootCausePrompt(request);
            } else {
                prompt = PromptBuilder.buildRootCausePrompt(request, context);
                log.info("[GeminiService] Enriched prompt built. length={}", prompt.length());
            }
        } else {
            log.info("[GeminiService] AI Context Builder: FALLBACK");
            log.info("[GeminiService] No reliable log evidence could be resolved — using summary-based prompt");
            prompt = PromptBuilder.buildRootCausePrompt(request);
        }

        log.info("[GeminiService] Prompt length={}", prompt.length());
        log.info("[GeminiService] Prompt Length: {}", prompt.length());

        String rawResponse = callGeminiApi(prompt);

        if (rawResponse == null || rawResponse.isBlank()) {
            log.error("[GeminiService] Gemini returned empty response");
            throw new RuntimeException("Gemini API returned empty response");
        }

        // Always log raw Gemini response for debugging
        log.info("[GeminiService] Raw Gemini response: {}", rawResponse);

        String cleanedJson = cleanJsonResponse(rawResponse);
        log.info("[GeminiService] Cleaned JSON response: {}", cleanedJson);

        try {
            AiAnalysisResponse response = objectMapper.readValue(cleanedJson, AiAnalysisResponse.class);
            normalizeResponse(response);
            ValidationResult validationResult = validateAndSanitizeResponse(response, prompt, exceptionChains);
            log.info("[GeminiService] Hallucination Validation: {}",
                    validationResult.hallucinated() ? "FAILED" : "PASSED");
            if (validationResult.hallucinated()) {
                log.warn("[GeminiService] Removed {} fabricated references.", validationResult.removedCount());
            }
            if (validationResult.hallucinated()) {
                response = validationResult.sanitizedResponse();
            }
            response.setVerifiedEvidence(buildVerifiedEvidence(exceptionChains));
            log.info("[GeminiService] Root cause analysis completed. Severity={}, Confidence={}",
                    response.getSeverity(), response.getConfidence());
            return response;

        } catch (Exception e) {
            log.error("[GeminiService] Failed to parse Gemini response. Raw: {}", rawResponse, e);
            AiAnalysisResponse fallback = buildFallbackResponse(request);
            log.info("[GeminiService] Hallucination Validation: PASSED");
            return fallback;
        }
    }

    /**
     * Normalises all fields of a successfully parsed AI response:
     * trims whitespace, de-duplicates blank lines in recommendedFix,
     * and applies safe defaults for missing mandatory fields.
     */
    private void normalizeResponse(AiAnalysisResponse response) {
        if (response.getRootCause() == null || response.getRootCause().isBlank()) {
            response.setRootCause("Root cause could not be determined from available log evidence.");
        }
        if (response.getRecommendedFix() == null || response.getRecommendedFix().isBlank()) {
            response.setRecommendedFix(
                    "1. Review the full stack trace in the application log.\n" +
                    "2. Confirm all dependent services are reachable and healthy.\n" +
                    "3. Validate application configuration properties.");
        } else {
            // Trim each line and remove blank lines — ensures clean numbered list rendering
            String normalized = java.util.Arrays.stream(response.getRecommendedFix().split("\\n"))
                    .map(String::trim)
                    .filter(line -> !line.isBlank())
                    .collect(Collectors.joining("\n"));
            response.setRecommendedFix(normalized);
        }
        if (response.getSeverity() == null || response.getSeverity().isBlank()) {
            response.setSeverity("MEDIUM");
        }
        if (response.getConfidence() == null || response.getConfidence().isBlank()) {
            response.setConfidence("MEDIUM");
        }
        if (response.getImpact() == null || response.getImpact().isBlank()) {
            response.setImpact("Service degradation. Affected users may experience errors or downtime.");
        }
        if (response.getPreventionSteps() == null || response.getPreventionSteps().isBlank()) {
            response.setPreventionSteps(
                    "Add structured alerting on ERROR-level log patterns and configure health-check monitors.");
        }
    }

    /**
     * Builds a professional fallback response when Gemini fails or returns unparseable output.
     * References detected exception names where available — never fabricates details.
     */
    private AiAnalysisResponse buildFallbackResponse(AiAnalysisRequest request) {
        String rootCause;
        String recommendedFix;

        List<String> topErrors = request.getTopErrors();
        if (topErrors != null && !topErrors.isEmpty()) {
            // Use the most frequent exception name as the anchor for the fallback
            String primaryException = topErrors.get(0);
            rootCause = "The available logs do not contain sufficient evidence to determine the exact root cause.";
            recommendedFix = String.format(
                    "1. Review the stack trace and error messages associated with '%s'.\n" +
                    "2. Validate connectivity to the downstream service or resource implicated by the exception.\n" +
                    "3. Inspect recent deployment or configuration changes related to the detected failure.\n" +
                    "4. Correlate the exception frequency with the timestamps in the log evidence.",
                    primaryException);
        } else {
            rootCause = "The available logs do not contain sufficient evidence to determine the exact root cause.";
            recommendedFix =
                    "1. Review the ERROR-level entries and surrounding context in the log evidence.\n" +
                    "2. Confirm whether the observed exception recurs at the same timestamp window.\n" +
                    "3. Check the health of any downstream dependency explicitly mentioned in the logs.";
        }

        return AiAnalysisResponse.builder()
                .rootCause(rootCause)
                .severity("LOW")
                .impact("The available logs are insufficient to determine the precise incident impact.")
                .recommendedFix(recommendedFix)
                .preventionSteps("Improve log coverage with structured error context and correlate exception timestamps with deployment events.")
                .confidence("LOW")
                .build();
    }

    private Long resolveLogFileId(AiAnalysisRequest request) {
        if (request.getLogFileId() != null) {
            return request.getLogFileId();
        }

        if (logFileRepository == null || request.getFilename() == null || request.getFilename().isBlank()) {
            return null;
        }

        Long authenticatedUserId = getAuthenticatedUserId().orElse(null);
        if (authenticatedUserId == null) {
            return null;
        }

        List<LogFile> matches = logFileRepository.findByUploadedByUserId(authenticatedUserId).stream()
                .filter(file -> file.getFileName() != null && file.getFileName().equalsIgnoreCase(request.getFilename()))
                .sorted(Comparator.comparing(LogFile::getUploadedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(LogFile::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        if (matches.isEmpty()) {
            log.info("[GeminiService] No reliable LogFile match found for userId={} and filename='{}'",
                    authenticatedUserId, request.getFilename());
            return null;
        }

        if (matches.size() > 1) {
            log.info("[GeminiService] Multiple LogFile matches found for userId={} and filename='{}'. Using deterministic latest upload id={}",
                    authenticatedUserId, request.getFilename(), matches.get(0).getId());
        }

        Optional<LogFile> bestMatch = matches.stream()
                .findFirst();

        bestMatch.ifPresent(file -> log.info("[GeminiService] Resolved logFileId from filename '{}': {}", request.getFilename(), file.getId()));
        return bestMatch.map(LogFile::getId).orElse(null);
    }

    private Optional<Long> getAuthenticatedUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof User user)) {
            return Optional.empty();
        }
        return Optional.ofNullable(user.getId());
    }

    ValidationResult validateAndSanitizeResponse(AiAnalysisResponse response,
                                                 String prompt,
                                                 List<ExceptionChain> exceptionChains) {
        Set<String> verifiedFileLinePairs = buildVerifiedFileLinePairs(exceptionChains, prompt);
        Set<String> verifiedExceptionTypes = buildVerifiedExceptionTypes(exceptionChains, prompt);
        int removed = 0;

        SanitizeOutcome rootCauseOutcome = sanitizeField(response.getRootCause(), verifiedFileLinePairs, verifiedExceptionTypes);
        removed += rootCauseOutcome.removedCount();
        SanitizeOutcome impactOutcome = sanitizeField(response.getImpact(), verifiedFileLinePairs, verifiedExceptionTypes);
        removed += impactOutcome.removedCount();
        SanitizeOutcome fixOutcome = sanitizeField(response.getRecommendedFix(), verifiedFileLinePairs, verifiedExceptionTypes);
        removed += fixOutcome.removedCount();
        SanitizeOutcome preventionOutcome = sanitizeField(response.getPreventionSteps(), verifiedFileLinePairs, verifiedExceptionTypes);
        removed += preventionOutcome.removedCount();

        String sanitizedRootCause = rootCauseOutcome.text();
        if (sanitizedRootCause == null || sanitizedRootCause.isBlank()) {
            sanitizedRootCause = "Cannot be determined from the provided logs.";
        }

        AiAnalysisResponse sanitized = AiAnalysisResponse.builder()
                .rootCause(sanitizedRootCause)
                .severity(response.getSeverity())
                .impact(impactOutcome.text() == null || impactOutcome.text().isBlank()
                        ? "Cannot be determined from the provided logs."
                        : impactOutcome.text())
                .recommendedFix(fixOutcome.text() == null || fixOutcome.text().isBlank()
                        ? "1. Review the available log evidence.\n2. Correlate the detected exception with surrounding entries.\n3. Validate any dependency explicitly mentioned in the logs."
                        : fixOutcome.text())
                .preventionSteps(preventionOutcome.text() == null || preventionOutcome.text().isBlank()
                        ? "Improve log coverage and correlate exception frequency with deployment events."
                        : preventionOutcome.text())
                .confidence(response.getConfidence())
                .verifiedEvidence(response.getVerifiedEvidence())
                .build();

        if (removed > 0) {
            sanitized.setConfidence("LOW");
        }

        return new ValidationResult(sanitized, removed > 0, removed);
    }

    private SanitizeOutcome sanitizeField(String value,
                                          Set<String> verifiedFileLinePairs,
                                          Set<String> verifiedExceptionTypes) {
        if (value == null || value.isBlank()) {
            return new SanitizeOutcome(value, 0);
        }

        int removed = 0;

        // 1. Validate combined File.java:line claims strictly against verified pairs.
        Matcher fileLineMatcher = FILE_LINE_CLAIM_PATTERN.matcher(value);
        StringBuffer afterFileLines = new StringBuffer();
        while (fileLineMatcher.find()) {
            String claim = fileLineMatcher.group(1) + ":" + fileLineMatcher.group(2);
            if (verifiedFileLinePairs.contains(claim)) {
                fileLineMatcher.appendReplacement(afterFileLines, Matcher.quoteReplacement(fileLineMatcher.group(0)));
            } else {
                fileLineMatcher.appendReplacement(afterFileLines, Matcher.quoteReplacement(UNVERIFIED_REPLACEMENT));
                removed++;
            }
        }
        fileLineMatcher.appendTail(afterFileLines);

        // 2. Validate exception-type mentions against verified exception types.
        Matcher exMatcher = EXCEPTION_TYPE_CLAIM_PATTERN.matcher(afterFileLines.toString());
        StringBuffer result = new StringBuffer();
        while (exMatcher.find()) {
            String claim = exMatcher.group();
            if (verifiedExceptionTypes.contains(claim)) {
                exMatcher.appendReplacement(result, Matcher.quoteReplacement(claim));
            } else {
                exMatcher.appendReplacement(result, Matcher.quoteReplacement(UNVERIFIED_REPLACEMENT));
                removed++;
            }
        }
        exMatcher.appendTail(result);

        // Bare class names, method names, and causal-reasoning prose are intentionally left untouched.
        return new SanitizeOutcome(removed > 0 ? result.toString() : value, removed);
    }

    private Set<String> buildVerifiedFileLinePairs(List<ExceptionChain> exceptionChains, String prompt) {
        Set<String> pairs = new LinkedHashSet<>();
        if (exceptionChains != null) {
            for (ExceptionChain chain : exceptionChains) {
                collectFileLinePairs(chain.getTopException(), pairs);
            }
        }
        if (pairs.isEmpty() && prompt != null && !prompt.isBlank()) {
            Matcher matcher = FILE_LINE_CLAIM_PATTERN.matcher(prompt);
            while (matcher.find()) {
                pairs.add(matcher.group(1) + ":" + matcher.group(2));
            }
        }
        return pairs;
    }

    private void collectFileLinePairs(ParsedException node, Set<String> pairs) {
        if (node == null) {
            return;
        }
        for (StackFrame frame : node.getFrames()) {
            if (frame.getFileName() != null && frame.getLineNumber() != null) {
                pairs.add(frame.getFileName() + ":" + frame.getLineNumber());
            }
        }
        for (ParsedException sup : node.getSuppressed()) {
            collectFileLinePairs(sup, pairs);
        }
        collectFileLinePairs(node.getCausedBy(), pairs);
    }

    private Set<String> buildVerifiedExceptionTypes(List<ExceptionChain> exceptionChains, String prompt) {
        Set<String> types = new LinkedHashSet<>();
        if (exceptionChains != null) {
            for (ExceptionChain chain : exceptionChains) {
                collectExceptionTypes(chain.getTopException(), types);
            }
        }
        if (types.isEmpty() && prompt != null && !prompt.isBlank()) {
            Matcher matcher = EXCEPTION_TYPE_CLAIM_PATTERN.matcher(prompt);
            while (matcher.find()) {
                String match = matcher.group();
                types.add(match);
                int lastDot = match.lastIndexOf('.');
                if (lastDot >= 0 && lastDot < match.length() - 1) {
                    types.add(match.substring(lastDot + 1));
                }
            }
        }
        return types;
    }

    private void collectExceptionTypes(ParsedException node, Set<String> types) {
        if (node == null) {
            return;
        }
        String type = node.getExceptionType();
        if (type != null && !type.isBlank() && !"UNKNOWN".equals(type)) {
            types.add(type);
            int lastDot = type.lastIndexOf('.');
            if (lastDot >= 0 && lastDot < type.length() - 1) {
                types.add(type.substring(lastDot + 1));
            }
        }
        for (ParsedException sup : node.getSuppressed()) {
            collectExceptionTypes(sup, types);
        }
        collectExceptionTypes(node.getCausedBy(), types);
    }

    private VerifiedEvidence buildVerifiedEvidence(List<ExceptionChain> exceptionChains) {
        if (exceptionChains == null || exceptionChains.isEmpty()) {
            return null;
        }
        ExceptionChain primary = exceptionChains.get(0);
        ChainCompletenessStatus status = primary.getChainCompletenessStatus() != null
                ? primary.getChainCompletenessStatus()
                : ChainCompletenessStatus.UNKNOWN;

        Set<String> fileLinePairs = new LinkedHashSet<>();
        List<String> suppressed = new ArrayList<>();
        for (ExceptionChain chain : exceptionChains) {
            collectFileLinePairs(chain.getTopException(), fileLinePairs);
            collectSuppressedLabels(chain.getTopException(), suppressed);
        }

        ParsedException root = primary.rootException();
        String rootType = (root != null && root.getExceptionType() != null) ? root.getExceptionType() : null;

        return VerifiedEvidence.builder()
                .status(status.name())
                .statusLabel(PromptBuilder.statusLabel(status))
                .rootExceptionType(rootType)
                .fileLineReferences(new ArrayList<>(fileLinePairs))
                .suppressedExceptions(suppressed)
                .build();
    }

    private void collectSuppressedLabels(ParsedException node, List<String> suppressed) {
        if (node == null) {
            return;
        }
        for (ParsedException sup : node.getSuppressed()) {
            String label = sup.getMessage() != null && !sup.getMessage().isBlank()
                    ? sup.getExceptionType() + ": " + sup.getMessage()
                    : sup.getExceptionType();
            suppressed.add(label);
            collectSuppressedLabels(sup.getCausedBy(), suppressed);
        }
        collectSuppressedLabels(node.getCausedBy(), suppressed);
    }

    /**
     * Calls the Gemini API with retry handling for transient failures.
     */
    private String callGeminiApi(String prompt) {
        GeminiCallFailure lastFailure = null;

        for (int attempt = 1; attempt <= MAX_RETRIES + 1; attempt++) {
            try {
                return executeGeminiRequest(prompt);
            } catch (GeminiCallFailure failure) {
                lastFailure = failure;

                if (!failure.retryable() || attempt == MAX_RETRIES + 1) {
                    log.error("[GeminiService] Final failure after attempt {}. Status: {}. Reason: {}",
                            attempt, failure.statusLabel(), failure.userMessage());
                    throw new RuntimeException(failure.userMessage(), failure);
                }

                long delaySeconds = RETRY_DELAYS_SECONDS[attempt - 1];
                log.warn("[GeminiService] Retry attempt {} failed. Status: {}. Retrying in {} seconds.",
                        attempt, failure.statusLabel(), delaySeconds);
                sleepQuietly(delaySeconds);
            }
        }

        throw new RuntimeException(lastFailure != null
                ? lastFailure.userMessage()
                : "AI service is temporarily unavailable. Please try again in a few minutes.");
    }

    private String executeGeminiRequest(String prompt) {
        Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(
                                Map.of("text", prompt)
                        ))
                )
        );

        try {
            String requestJson = objectMapper.writeValueAsString(requestBody);
            log.info("[GeminiService] Sending request to Gemini endpoint {}", getMaskedRequestUrl());
            log.debug("[GeminiService] Request payload sent to Gemini: {}", requestJson);
        } catch (Exception ex) {
            log.warn("[GeminiService] Failed to serialize request body for logging", ex);
        }

        try {
            String responseJson = webClient.post()
                    .uri(uriBuilder -> uriBuilder.queryParam("key", apiKey).build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(REQUEST_TIMEOUT)
                    .block();

            log.info("[GeminiService] Raw JSON response received from Gemini");
            log.debug("[GeminiService] Gemini response body: {}", responseJson);
            return extractTextFromResponse(responseJson);

        } catch (WebClientResponseException e) {
            log.error("[GeminiService] Gemini HTTP error. url={}, status={}, statusText={}, responseBody={}",
                    getMaskedRequestUrl(), e.getStatusCode().value(), e.getStatusText(), e.getResponseBodyAsString(), e);
            throw handleGeminiResponseException(e);
        } catch (WebClientRequestException e) {
            log.error("[GeminiService] Gemini request failed. url={}, exception={}, message={}",
                    getMaskedRequestUrl(), e.getClass().getSimpleName(), e.getMessage(), e);
            throw handleNetworkFailure(e);
        } catch (RuntimeException e) {
            Throwable timeoutCause = findCause(e, TimeoutException.class, SocketTimeoutException.class);
            if (timeoutCause != null) {
                log.error("[GeminiService] Gemini request timed out. url={}, exception={}, message={}",
                        getMaskedRequestUrl(), e.getClass().getSimpleName(), e.getMessage(), e);
                throw new GeminiCallFailure(true, null,
                        "AI request timed out. Please try again.", timeoutCause);
            }
            log.error("[GeminiService] Unexpected Gemini runtime failure. url={}, exception={}, message={}",
                    getMaskedRequestUrl(), e.getClass().getSimpleName(), e.getMessage(), e);
            throw new GeminiCallFailure(false, null,
                    "AI service request failed. Please try again.", e);
        }
    }

    private GeminiCallFailure handleGeminiResponseException(WebClientResponseException e) {
        HttpStatusCode statusCode = e.getStatusCode();
        int status = statusCode.value();
        String rawMessage = buildRawHttpErrorMessage(e);

        if (status == 503) {
            return new GeminiCallFailure(true, status,
                    debugReturnRawError ? rawMessage : "AI service is temporarily unavailable. Please try again in a few minutes.", e);
        }

        if (status == 429) {
            return new GeminiCallFailure(true, status,
                    debugReturnRawError ? rawMessage : "AI service is currently busy. Please try again shortly.", e);
        }

        if (status == 401 || status == 403) {
            return new GeminiCallFailure(false, status,
                    debugReturnRawError ? rawMessage : "AI service authentication failed. Please check the API key configuration.", e);
        }

        if (status == 400) {
            return new GeminiCallFailure(false, status,
                    debugReturnRawError ? rawMessage : "AI service request was rejected. Please try again.", e);
        }

        return new GeminiCallFailure(false, status,
                debugReturnRawError ? rawMessage : "AI service returned an unexpected error. Please try again later.", e);
    }

    private GeminiCallFailure handleNetworkFailure(WebClientRequestException e) {
        Throwable timeoutCause = findCause(e, TimeoutException.class, SocketTimeoutException.class);
        if (timeoutCause != null) {
            return new GeminiCallFailure(true, null,
                    debugReturnRawError ? buildRawNetworkErrorMessage(e) : "AI request timed out. Please try again.", e);
        }

        return new GeminiCallFailure(true, null,
                debugReturnRawError ? buildRawNetworkErrorMessage(e) : "AI service is temporarily unavailable. Please try again in a few minutes.", e);
    }

    private void sleepQuietly(long delaySeconds) {
        try {
            Thread.sleep(Duration.of(delaySeconds, ChronoUnit.SECONDS).toMillis());
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("AI request was interrupted", interruptedException);
        }
    }

    private Throwable findCause(Throwable throwable, Class<? extends Throwable>... types) {
        Throwable current = throwable;
        while (current != null) {
            for (Class<? extends Throwable> type : types) {
                if (type.isInstance(current)) {
                    return current;
                }
            }
            current = current.getCause();
        }
        return null;
    }

    private String cleanJsonResponse(String response) {
        String cleaned = response.trim();

        if (cleaned.startsWith("```json")) {
            cleaned = cleaned.substring(7);
        } else if (cleaned.startsWith("```")) {
            cleaned = cleaned.substring(3);
        }

        if (cleaned.endsWith("```")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3);
        }

        return cleaned.trim();
    }

    private String extractTextFromResponse(String responseJson) {
        try {
            JsonNode root = objectMapper.readTree(responseJson);
            JsonNode candidates = root.path("candidates");

            if (candidates.isArray() && !candidates.isEmpty()) {
                JsonNode firstCandidate = candidates.get(0);
                JsonNode parts = firstCandidate.path("content").path("parts");

                if (parts.isArray() && !parts.isEmpty()) {
                    return parts.get(0).path("text").asText();
                }
            }

            log.warn("[GeminiService] Unexpected response structure returned by Gemini");
            return "No response generated";

        } catch (Exception e) {
            log.error("[GeminiService] Failed to parse Gemini response", e);
            throw new RuntimeException("Failed to parse Gemini API response", e);
        }
    }

    private String buildRawHttpErrorMessage(WebClientResponseException e) {
        String responseBody = e.getResponseBodyAsString();
        StringBuilder builder = new StringBuilder()
                .append("Gemini HTTP ")
                .append(e.getStatusCode().value())
                .append(" ")
                .append(e.getStatusText());

        if (responseBody != null && !responseBody.isBlank()) {
            builder.append(": ").append(responseBody);
        }

        return builder.toString();
    }

    private String buildRawNetworkErrorMessage(Throwable throwable) {
        StringBuilder builder = new StringBuilder()
                .append(throwable.getClass().getSimpleName());

        if (throwable.getMessage() != null && !throwable.getMessage().isBlank()) {
            builder.append(": ").append(throwable.getMessage());
        }

        Throwable rootCause = findRootCause(throwable);
        if (rootCause != null && rootCause != throwable && rootCause.getMessage() != null && !rootCause.getMessage().isBlank()) {
            builder.append(" | rootCause=")
                    .append(rootCause.getClass().getSimpleName())
                    .append(": ")
                    .append(rootCause.getMessage());
        }

        return builder.toString();
    }

    private Throwable findRootCause(Throwable throwable) {
        Throwable current = throwable;
        Throwable last = throwable;
        while (current != null) {
            last = current;
            current = current.getCause();
        }
        return last;
    }

    private String getMaskedRequestUrl() {
        String maskedKey = maskSecret(apiKey);
        return UriComponentsBuilder.fromHttpUrl(geminiApiUrl)
                .queryParam("key", maskedKey)
                .build()
                .toUriString();
    }

    private String maskSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            return "<empty>";
        }

        if (secret.length() <= 8) {
            return "****";
        }

        return secret.substring(0, 4) + "..." + secret.substring(secret.length() - 4);
    }

    private boolean isApiKeyConfigured() {
        return apiKey != null && !apiKey.isBlank() && !"PLACEHOLDER_KEY".equals(apiKey);
    }

    private record SanitizeOutcome(String text, int removedCount) {
    }

    record ValidationResult(AiAnalysisResponse sanitizedResponse, boolean hallucinated, int removedCount) {
    }

    private static final class GeminiCallFailure extends RuntimeException {
        private final boolean retryable;
        private final Integer statusCode;
        private final String userMessage;

        private GeminiCallFailure(boolean retryable, Integer statusCode, String userMessage, Throwable cause) {
            super(userMessage, cause);
            this.retryable = retryable;
            this.statusCode = statusCode;
            this.userMessage = userMessage;
        }

        private boolean retryable() {
            return retryable;
        }

        private Integer statusCode() {
            return statusCode;
        }

        private String userMessage() {
            return userMessage;
        }

        private String statusLabel() {
            return statusCode == null ? "NETWORK/TIMEOUT" : String.valueOf(statusCode);
        }
    }
}
