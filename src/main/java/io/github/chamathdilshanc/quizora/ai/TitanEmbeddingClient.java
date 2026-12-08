package io.github.chamathdilshanc.quizora.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Titan embeds one text per request, so requests run concurrently up to a fixed bound.
 *
 * <p>Module: ai (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class TitanEmbeddingClient implements EmbeddingClient {

    private final BedrockRuntimeClient bedrock;
    private final JsonMapper json;
    private final String model;
    private final int concurrency;

    TitanEmbeddingClient(BedrockRuntimeClient bedrock, JsonMapper json, String model, int concurrency) {
        this.bedrock = bedrock;
        this.json = json;
        this.model = model;
        this.concurrency = concurrency;
    }

    private record Response(float[] embedding) {}

    @Override
    public List<float[]> embed(List<String> texts) {
        var permits = new Semaphore(concurrency);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<float[]>>(texts.size());
            for (var text : texts) {
                futures.add(executor.submit(() -> {
                    permits.acquire();
                    try {
                        return embedOne(text);
                    } finally {
                        permits.release();
                    }
                }));
            }
            var vectors = new ArrayList<float[]>(texts.size());
            for (var future : futures) {
                vectors.add(future.get());
            }
            return vectors;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiException("Embedding was interrupted", true, ex);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof AiException ai) {
                throw ai;
            }
            throw new AiException("Embedding failed", true, ex);
        }
    }

    private float[] embedOne(String text) {
        var body = json.writeValueAsString(Map.of("inputText", text, "dimensions", DIMENSIONS, "normalize", true));
        try {
            var response = bedrock.invokeModel(request -> request.modelId(model)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromUtf8String(body)));
            var vector = json.readValue(response.body().asUtf8String(), Response.class)
                    .embedding();
            if (vector == null || vector.length != DIMENSIONS) {
                throw new AiException("Embedding model returned an unexpected vector size", false, null);
            }
            return vector;
        } catch (SdkException ex) {
            throw new AiException("Embedding request failed", true, ex);
        }
    }
}
