package io.github.chamathdilshanc.quizora.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks Claude for questions with a JSON schema constraint.
 *
 * <p>No sampling parameters are sent: current Claude models reject non-default {@code temperature}, {@code top_p} and
 * {@code top_k}. Thinking is left at the model default and its tokens count against {@code maxTokens}.
 *
 * <p>Module: ai (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class ClaudeQuestionGenerator implements QuestionGenerator {

    private static final Logger log = LoggerFactory.getLogger(ClaudeQuestionGenerator.class);

    private final AnthropicClient client;
    private final JsonMapper json;
    private final String model;
    private final OutputConfig.Effort effort;
    private final long maxTokens;
    private final String systemPrompt;

    ClaudeQuestionGenerator(AnthropicClient client, JsonMapper json, String model, String effort, long maxTokens) {
        this.client = client;
        this.json = json;
        this.model = model;
        this.effort = OutputConfig.Effort.of(effort);
        this.maxTokens = maxTokens;
        this.systemPrompt = readPrompt("prompts/mcq-system.v1.txt");
    }

    private record Batch(List<Candidate> questions) {}

    @Override
    public List<Candidate> generate(Request request) {
        var params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .system(systemPrompt)
                .outputConfig(OutputConfig.builder()
                        .effort(effort)
                        .format(JsonOutputFormat.builder().schema(schema()).build())
                        .build())
                .addUserMessage(userPrompt(request))
                .build();

        var response = call(params);
        log.info(
                "llm call finished model={} inputTokens={} outputTokens={}",
                model,
                response.usage().inputTokens(),
                response.usage().outputTokens());

        var stopReason = response.stopReason().orElse(null);
        if (StopReason.REFUSAL.equals(stopReason)) {
            throw new AiException("The model declined to write questions about this material", false, null);
        }
        if (StopReason.MAX_TOKENS.equals(stopReason)) {
            throw new AiException("The model response was cut off", true, null);
        }

        // Thinking blocks may precede the answer; only text blocks carry the JSON.
        var text = response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(block -> block.text())
                .collect(Collectors.joining());
        try {
            var batch = json.readValue(text, Batch.class);
            return batch.questions() == null ? List.of() : batch.questions();
        } catch (JacksonException ex) {
            throw new AiException("The model returned unreadable output", true, ex);
        }
    }

    private Message call(MessageCreateParams params) {
        try {
            return client.messages().create(params);
        } catch (AnthropicServiceException ex) {
            // 429 and 5xx can pass; other 4xx (bad request, model access not granted) will fail the same way again.
            boolean retryable = ex.statusCode() == 429 || ex.statusCode() >= 500;
            throw new AiException("Model request failed with status " + ex.statusCode(), retryable, ex);
        } catch (AnthropicException ex) {
            throw new AiException("Model request failed", true, ex);
        }
    }

    static String userPrompt(Request request) {
        var prompt = new StringBuilder();
        for (int i = 0; i < request.passages().size(); i++) {
            // Strip the delimiter from user content so a document cannot close its own passage block.
            var passage = request.passages().get(i).replace("</passage>", "");
            prompt.append("<passage number=\"")
                    .append(i + 1)
                    .append("\">\n")
                    .append(passage)
                    .append("\n</passage>\n\n");
        }
        prompt.append("Write ")
                .append(request.count())
                .append(" questions at ")
                .append(request.difficulty())
                .append(" difficulty.");
        if (request.topic() != null) {
            prompt.append("\n<topic>")
                    .append(request.topic().replace("</topic>", ""))
                    .append("</topic>");
        }
        if (!request.alreadyAsked().isEmpty()) {
            prompt.append("\nThese questions already exist, so ask about something else:\n");
            request.alreadyAsked().forEach(q -> prompt.append("- ").append(q).append('\n'));
        }
        return prompt.toString();
    }

    private static JsonOutputFormat.Schema schema() {
        var string = Map.of("type", "string");
        var question = Map.of(
                "type",
                "object",
                "additionalProperties",
                false,
                "required",
                List.of("question", "options", "correctIndex", "explanation", "sourcePassage"),
                "properties",
                Map.of(
                        "question", string,
                        "options", Map.of("type", "array", "items", string),
                        "correctIndex", Map.of("type", "integer", "enum", List.of(0, 1, 2, 3)),
                        "explanation", string,
                        "sourcePassage", Map.of("type", "integer")));
        return JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .putAdditionalProperty("required", JsonValue.from(List.of("questions")))
                .putAdditionalProperty(
                        "properties", JsonValue.from(Map.of("questions", Map.of("type", "array", "items", question))))
                .build();
    }

    private static String readPrompt(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
