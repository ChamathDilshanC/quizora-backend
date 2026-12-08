package io.github.chamathdilshanc.quizora.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * All application settings. Startup fails when a required value is missing.
 *
 * <p>Module: common.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Validated
@ConfigurationProperties("quizora")
public record QuizoraProperties(
        @Valid @NotNull Worker worker,
        @Valid @NotNull Security security,
        @Valid @NotNull Aws aws,
        @Valid @NotNull Storage storage,
        @Valid @NotNull Queues queues,
        @Valid @NotNull Limits limits,
        @Valid @NotNull Ai ai) {

    public record Worker(
            boolean enabled,
            @Min(1) @Max(10) int concurrency,
            @NotNull Duration waitTime,
            @NotNull Duration visibilityTimeout,
            @Min(1) int maxAttempts,
            @NotNull Duration staleAfter) {}

    public record Security(
            @NotBlank String issuerUri,
            @NotBlank String clientId,
            @NotEmpty List<String> allowedOrigins) {}

    public record Aws(@NotBlank String region, String s3Endpoint, String s3PublicEndpoint, String sqsEndpoint) {}

    public record Storage(@NotBlank String bucket, @NotNull Duration uploadUrlTtl) {}

    public record Queues(
            @NotBlank String ingestUrl, @NotBlank String generateUrl) {}

    public record Limits(
            @Min(1) long uploadMaxBytes,
            @Min(1) int uploadsPerDay,
            @Min(1) int quizzesPerDay,
            @Min(1000) int maxExtractedChars,
            @NotNull Duration extractionTimeout) {}

    public record Ai(
            @Pattern(regexp = "bedrock|stub") String provider,
            @NotBlank String llmModel,
            @Pattern(regexp = "low|medium|high") String llmEffort,
            @Min(1000) int llmMaxTokens,
            @NotBlank String embeddingModel,
            @Min(1) @Max(16) int embeddingConcurrency) {}
}
