package io.github.chamathdilshanc.quizora.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Titan request shape, ordering and error mapping.
 *
 * <p>Module: ai (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class TitanEmbeddingClientTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void returnsVectorsInInputOrder() {
        var client = client(request -> {
            var input = json.readTree(request.body().asUtf8String());
            assertThat(input.get("dimensions").asInt()).isEqualTo(1024);
            var vector = new float[1024];
            vector[0] = Float.parseFloat(input.get("inputText").asString());
            return response(vector);
        });

        var vectors = client.embed(List.of("1", "2", "3", "4", "5"));

        assertThat(vectors).extracting(v -> v[0]).containsExactly(1f, 2f, 3f, 4f, 5f);
    }

    @Test
    void wrongVectorSizeIsPermanent() {
        var client = client(request -> response(new float[3]));

        var failure = catchThrowableOfType(AiException.class, () -> client.embed(List.of("a")));

        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void transportFailureIsRetryable() {
        var client = client(request -> {
            throw SdkClientException.create("offline");
        });

        var failure = catchThrowableOfType(AiException.class, () -> client.embed(List.of("a")));

        assertThat(failure.retryable()).isTrue();
    }

    private InvokeModelResponse response(float[] vector) {
        return InvokeModelResponse.builder()
                .body(SdkBytes.fromUtf8String(json.writeValueAsString(Map.of("embedding", vector))))
                .build();
    }

    private TitanEmbeddingClient client(Function<InvokeModelRequest, InvokeModelResponse> behaviour) {
        var bedrock = new BedrockRuntimeClient() {
            @Override
            public InvokeModelResponse invokeModel(InvokeModelRequest request) {
                return behaviour.apply(request);
            }

            @Override
            public String serviceName() {
                return "bedrock";
            }

            @Override
            public void close() {}
        };
        return new TitanEmbeddingClient(bedrock, json, "amazon.titan-embed-text-v2:0", 2);
    }
}
