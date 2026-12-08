package io.github.chamathdilshanc.quizora.ai;

import com.anthropic.bedrock.backends.BedrockBackend;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.time.Duration;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Selects the AI implementation from configuration.
 *
 * <p>Module: ai.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class AiConfig {

    /** Real models on Amazon Bedrock, authenticated by the IAM role. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "quizora.ai.provider", havingValue = "bedrock")
    static class Bedrock {

        @Bean(destroyMethod = "close")
        AnthropicClient anthropicClient(QuizoraProperties properties) {
            var backend = BedrockBackend.builder()
                    .region(Region.of(properties.aws().region()))
                    .awsCredentialsProvider(DefaultCredentialsProvider.builder().build())
                    .build();
            return AnthropicOkHttpClient.builder()
                    .backend(backend)
                    .maxRetries(2)
                    .timeout(Duration.ofMinutes(3))
                    .build();
        }

        @Bean(destroyMethod = "close")
        BedrockRuntimeClient bedrockRuntimeClient(QuizoraProperties properties) {
            return BedrockRuntimeClient.builder()
                    .region(Region.of(properties.aws().region()))
                    .build();
        }

        @Bean
        QuestionGenerator questionGenerator(AnthropicClient client, JsonMapper json, QuizoraProperties properties) {
            var ai = properties.ai();
            return new ClaudeQuestionGenerator(client, json, ai.llmModel(), ai.llmEffort(), ai.llmMaxTokens());
        }

        @Bean
        EmbeddingClient embeddingClient(BedrockRuntimeClient bedrock, JsonMapper json, QuizoraProperties properties) {
            var ai = properties.ai();
            return new TitanEmbeddingClient(bedrock, json, ai.embeddingModel(), ai.embeddingConcurrency());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "quizora.ai.provider", havingValue = "stub")
    static class Stub {

        @Bean
        StubAi stubAi() {
            LoggerFactory.getLogger(AiConfig.class)
                    .warn("AI provider is 'stub': questions are placeholders. Use only for development and tests.");
            return new StubAi();
        }
    }
}
