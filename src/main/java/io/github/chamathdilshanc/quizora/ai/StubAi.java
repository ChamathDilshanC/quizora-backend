package io.github.chamathdilshanc.quizora.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lets the whole system run without an AWS account. The questions are placeholders built from the document text; they
 * exercise the pipeline and say nothing about real question quality.
 *
 * <p>Module: ai (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class StubAi implements QuestionGenerator, EmbeddingClient {

    @Override
    public List<Candidate> generate(Request request) {
        var candidates = new ArrayList<Candidate>();
        int start = request.alreadyAsked().size();
        for (int i = 0; i < request.count(); i++) {
            int passage = i % request.passages().size();
            var excerpt = request.passages().get(passage).strip().replaceAll("\\s+", " ");
            excerpt = excerpt.substring(0, Math.min(excerpt.length(), 120));
            candidates.add(new Candidate(
                    "[stub] Which excerpt appears in your document? (question " + (start + i + 1) + ")",
                    List.of(excerpt, "A made-up statement A", "A made-up statement B", "A made-up statement C"),
                    0,
                    "[stub] The correct option is copied from passage " + (passage + 1) + ".",
                    passage + 1));
        }
        return candidates;
    }

    /** Hashed bag of words: texts that share words get similar vectors. */
    @Override
    public List<float[]> embed(List<String> texts) {
        return texts.stream().map(StubAi::vector).toList();
    }

    private static float[] vector(String text) {
        var vector = new float[DIMENSIONS];
        for (var word : text.toLowerCase(Locale.ROOT).split("\\W+")) {
            vector[Math.floorMod(word.hashCode(), DIMENSIONS)] += 1;
        }
        double sum = 0;
        for (float value : vector) {
            sum += value * value;
        }
        if (sum == 0) {
            vector[0] = 1;
            return vector;
        }
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= norm;
        }
        return vector;
    }
}
