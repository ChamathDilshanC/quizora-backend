package io.github.chamathdilshanc.quizora;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sqs.SqsClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end API and worker behaviour against real infrastructure, with stub AI.
 *
 * <p>Module: integration test.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@SpringBootTest
@AutoConfigureMockMvc
class QuizFlowIT {

    private static final String NOTES = """
            Mitochondria are the organelles that produce most of the cell's ATP through cellular respiration.

            Chloroplasts capture light energy and use it to make glucose during photosynthesis.

            Ribosomes assemble proteins by translating messenger RNA.
            """;

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17").asCompatibleSubstituteFor("postgres"));
    private static final GenericContainer<?> REDIS = container("redis:8.8-alpine", 6379);
    private static final GenericContainer<?> SQS = container("softwaremill/elasticmq-native:1.7.1", 9324);
    private static final GenericContainer<?> S3 = container("adobe/s3mock:5.2.3", 9090);

    static {
        POSTGRES.start();
        REDIS.start();
        SQS.start();
        S3.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.url", () -> "redis://" + address(REDIS, 6379));
        registry.add("quizora.security.issuer-uri", () -> "http://issuer.invalid");
        registry.add("quizora.security.client-id", () -> "test-client");
        registry.add("quizora.aws.s3-endpoint", () -> "http://" + address(S3, 9090));
        registry.add("quizora.aws.sqs-endpoint", () -> "http://" + address(SQS, 9324));
        registry.add("quizora.storage.bucket", () -> "uploads");
        registry.add("quizora.queues.ingest-url", () -> queueUrl("ingest-jobs"));
        registry.add("quizora.queues.generate-url", () -> queueUrl("generate-jobs"));
        registry.add("quizora.ai.provider", () -> "stub");
        registry.add("quizora.worker.wait-time", () -> "1s");
        registry.add("quizora.limits.quizzes-per-day", () -> "3");
        registry.add("quizora.limits.uploads-per-day", () -> "2");
    }

    @BeforeAll
    static void createBucketAndQueues(@Autowired S3Client s3, @Autowired SqsClient sqs) {
        s3.createBucket(request -> request.bucket("uploads"));
        sqs.createQueue(request -> request.queueName("ingest-jobs"));
        sqs.createQueue(request -> request.queueName("generate-jobs"));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcClient jdbc;

    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void uploadGenerateAnswerAndReview() throws Exception {
        var user = user();
        var other = user();

        var documentId = uploadAndAwaitReady(user, "notes.txt", "text/plain", NOTES.getBytes(StandardCharsets.UTF_8));
        assertThat(jdbc.sql("SELECT count(*) FROM chunks WHERE document_id = ?::uuid")
                        .param(documentId)
                        .query(Long.class)
                        .single())
                .isPositive();

        // Another user can neither see the document nor generate a quiz from it.
        expect(404, other, get("/api/v1/documents/" + documentId));
        expect(404, other, get("/api/v1/documents/" + documentId + "/status"));
        expect(404, other, body(post("/api/v1/quizzes"), quizRequest(documentId, 3, null)));

        var quizId = expect(202, user, body(post("/api/v1/quizzes"), quizRequest(documentId, 3, null)))
                .get("id")
                .asString();
        var quiz = awaitStatus(user, "/api/v1/quizzes/" + quizId, "/quiz/status", "READY");
        assertThat(quiz.get("questions").size()).isEqualTo(3);

        // Nothing that reveals an answer leaves the server before submission.
        var raw = raw(user, get("/api/v1/quizzes/" + quizId));
        assertThat(raw).doesNotContain("correctIndex", "explanation", "sourcePassage");
        assertThat(raw(user, get("/api/v1/quizzes"))).doesNotContain("correctIndex", "explanation");
        expect(404, other, get("/api/v1/quizzes/" + quizId));

        var answers = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 3; i++) {
            var question = quiz.get("questions").get(i);
            int right = correctOption(question);
            // Two right answers and one wrong one.
            answers.add(Map.of(
                    "questionId", question.get("id").asString(), "selectedIndex", i < 2 ? right : (right + 1) % 4));
        }
        var attemptsUrl = "/api/v1/quizzes/" + quizId + "/attempts";
        expect(400, user, body(post(attemptsUrl), Map.of("answers", answers)));
        expect(
                404,
                other,
                body(post(attemptsUrl), Map.of("answers", answers)).header("Idempotency-Key", "other-key-1"));

        var review = expect(
                201,
                user,
                body(post(attemptsUrl), Map.of("answers", answers)).header("Idempotency-Key", "attempt-key-1"));
        assertThat(review.at("/attempt/score").asInt()).isEqualTo(2);
        assertThat(review.at("/attempt/total").asInt()).isEqualTo(3);
        assertThat(review.at("/questions/0/explanation").asString()).isNotBlank();
        assertThat(review.at("/questions/0/sourcePassage").asString()).contains("Mitochondria");

        // Replaying the key cannot change an already revealed result.
        var replay = expect(
                201,
                user,
                body(post(attemptsUrl), Map.of("answers", List.of())).header("Idempotency-Key", "attempt-key-1"));
        assertThat(replay.at("/attempt/id").asString())
                .isEqualTo(review.at("/attempt/id").asString());
        assertThat(replay.at("/attempt/score").asInt()).isEqualTo(2);

        var history = expect(200, user, get("/api/v1/attempts"));
        assertThat(history.get("total").asInt()).isEqualTo(1);
        var attemptId = history.at("/items/0/id").asString();
        assertThat(expect(200, user, get("/api/v1/attempts/" + attemptId))
                        .at("/attempt/score")
                        .asInt())
                .isEqualTo(2);
        expect(404, other, get("/api/v1/attempts/" + attemptId));
        assertThat(expect(200, other, get("/api/v1/attempts")).get("total").asInt())
                .isZero();
        assertThat(expect(200, other, get("/api/v1/documents")).get("total").asInt())
                .isZero();

        // A topic quiz goes through the vector search.
        var topicQuiz = expect(202, user, body(post("/api/v1/quizzes"), quizRequest(documentId, 2, "photosynthesis")))
                .get("id")
                .asString();
        awaitStatus(user, "/api/v1/quizzes/" + topicQuiz, "/quiz/status", "READY");
    }

    @Test
    void concurrentSubmissionsWithOneKeyStoreOneAttempt() throws Exception {
        var user = user();
        var documentId = uploadAndAwaitReady(user, "notes.md", "text/markdown", NOTES.getBytes(StandardCharsets.UTF_8));
        var quizId = expect(202, user, body(post("/api/v1/quizzes"), quizRequest(documentId, 1, null)))
                .get("id")
                .asString();
        awaitStatus(user, "/api/v1/quizzes/" + quizId, "/quiz/status", "READY");

        try (var executor = Executors.newFixedThreadPool(6)) {
            var calls = IntStream.range(0, 6)
                    .mapToObj(i -> executor.submit(() -> expect(
                                    201,
                                    user,
                                    body(post("/api/v1/quizzes/" + quizId + "/attempts"), Map.of("answers", List.of()))
                                            .header("Idempotency-Key", "same-key-123"))
                            .at("/attempt/id")
                            .asString()))
                    .toList();
            var ids = new ArrayList<String>();
            for (var call : calls) {
                ids.add(call.get());
            }
            assertThat(ids).containsOnly(ids.getFirst());
        }
        assertThat(expect(200, user, get("/api/v1/attempts")).get("total").asInt())
                .isEqualTo(1);
    }

    @Test
    void damagedFilesFailWithAReasonAndCanBeRetried() throws Exception {
        var user = user();
        var documentId = upload(user, "broken.pdf", "application/pdf", "not a pdf".getBytes(StandardCharsets.UTF_8));

        var status = awaitStatus(user, "/api/v1/documents/" + documentId + "/status", "/status", "FAILED");
        assertThat(status.get("failureReason").asString()).contains("does not match");
        expect(409, user, body(post("/api/v1/quizzes"), quizRequest(documentId, 1, null)));

        expect(202, user, post("/api/v1/documents/" + documentId + "/retry"));
        awaitStatus(user, "/api/v1/documents/" + documentId + "/status", "/status", "FAILED");
    }

    @Test
    void quizGenerationIsLimitedPerDay() throws Exception {
        var user = user();
        var documentId = uploadAndAwaitReady(user, "notes.txt", "text/plain", NOTES.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 3; i++) {
            expect(202, user, body(post("/api/v1/quizzes"), quizRequest(documentId, 1, null)));
        }

        var result = mvc.perform(body(post("/api/v1/quizzes"), quizRequest(documentId, 1, null))
                        .with(jwt().jwt(token -> token.subject(user))))
                .andReturn()
                .getResponse();

        assertThat(result.getStatus()).isEqualTo(429);
        assertThat(result.getHeader("Retry-After")).isNotBlank();
    }

    @Test
    void uploadUrlsAreLimitedEvenWhenNothingIsRegistered() throws Exception {
        var user = user();
        var request = Map.of("fileName", "a.txt", "contentType", "text/plain", "sizeBytes", 10);
        for (int i = 0; i < 4; i++) {
            expect(200, user, body(post("/api/v1/documents/upload-url"), request));
        }

        expect(429, user, body(post("/api/v1/documents/upload-url"), request));
    }

    @Test
    void onlyTheConfiguredOriginMayCallFromABrowser() throws Exception {
        var allowed = mvc.perform(options("/api/v1/documents")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key"))
                .andReturn()
                .getResponse();
        var denied = mvc.perform(options("/api/v1/documents")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andReturn()
                .getResponse();

        assertThat(allowed.getStatus()).isEqualTo(200);
        assertThat(allowed.getHeader("Access-Control-Allow-Origin")).isEqualTo("http://localhost:3000");
        assertThat(denied.getStatus()).isEqualTo(403);
        assertThat(denied.getHeader("Access-Control-Allow-Origin")).isNull();
    }

    @Test
    void invalidRequestsGetProblemDetails() throws Exception {
        var user = user();

        var problem = expect(
                400,
                user,
                body(post("/api/v1/quizzes"), quizRequest(UUID.randomUUID().toString(), 50, null)));

        assertThat(problem.get("detail").asString()).contains("questionCount");
        assertThat(problem.get("traceId").asString()).isNotBlank();
        expect(400, user, body(post("/api/v1/documents"), Map.of("s3Key", "users/someone-else/x.pdf", "title", "t")));
        expect(
                400,
                user,
                body(
                        post("/api/v1/documents/upload-url"),
                        Map.of("fileName", "a.exe", "contentType", "application/x-msdownload", "sizeBytes", 10)));
        expect(400, user, get("/api/v1/documents?size=500"));
        expect(404, user, get("/api/v1/quizzes/" + UUID.randomUUID()));
    }

    @Test
    void onlyHealthIsPublic() throws Exception {
        assertThat(mvc.perform(get("/api/v1/documents"))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(401);
        assertThat(mvc.perform(get("/actuator/health"))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        assertThat(mvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus())
                .isEqualTo(401);
    }

    private String upload(String user, String fileName, String contentType, byte[] content) throws Exception {
        var ticket = expect(
                200,
                user,
                body(
                        post("/api/v1/documents/upload-url"),
                        Map.of("fileName", fileName, "contentType", contentType, "sizeBytes", content.length)));
        var put = HttpRequest.newBuilder(URI.create(ticket.get("uploadUrl").asString()))
                .header("Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content))
                .build();
        assertThat(http.send(put, HttpResponse.BodyHandlers.discarding()).statusCode())
                .isEqualTo(200);

        var create = Map.of("s3Key", ticket.get("s3Key").asString(), "title", fileName);
        var id = expect(202, user, body(post("/api/v1/documents"), create))
                .get("id")
                .asString();
        // Registering the same upload twice does not create a second document.
        assertThat(expect(202, user, body(post("/api/v1/documents"), create))
                        .get("id")
                        .asString())
                .isEqualTo(id);
        return id;
    }

    private String uploadAndAwaitReady(String user, String fileName, String contentType, byte[] content)
            throws Exception {
        var id = upload(user, fileName, contentType, content);
        awaitStatus(user, "/api/v1/documents/" + id + "/status", "/status", "READY");
        return id;
    }

    private JsonNode awaitStatus(String user, String url, String pointer, String expected) {
        return await().atMost(Duration.ofSeconds(60))
                .until(
                        () -> expect(200, user, get(url)),
                        node -> node.at(pointer).asString().equals(expected));
    }

    private JsonNode expect(int status, String user, MockHttpServletRequestBuilder request)
            throws IOException, Exception {
        var response = mvc.perform(request.with(jwt().jwt(token -> token.subject(user))))
                .andReturn()
                .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        var content = response.getContentAsString();
        return content.isEmpty() ? json.createObjectNode() : json.readTree(content);
    }

    private String raw(String user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(jwt().jwt(token -> token.subject(user))))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object payload) {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
    }

    private static Map<String, Object> quizRequest(String documentId, int count, String topic) {
        return topic == null
                ? Map.of("documentId", documentId, "questionCount", count, "difficulty", "EASY")
                : Map.of("documentId", documentId, "questionCount", count, "difficulty", "EASY", "topic", topic);
    }

    /** The stub's correct option is the only one copied from the document. */
    private static int correctOption(JsonNode question) {
        for (int i = 0; i < 4; i++) {
            if (!question.get("options").get(i).asString().startsWith("A made-up statement")) {
                return i;
            }
        }
        throw new AssertionError("No correct option in " + question);
    }

    private static String user() {
        return UUID.randomUUID().toString();
    }

    private static GenericContainer<?> container(String image, int port) {
        return new GenericContainer<>(DockerImageName.parse(image)).withExposedPorts(port);
    }

    private static String address(GenericContainer<?> container, int port) {
        return container.getHost() + ":" + container.getMappedPort(port);
    }

    private static String queueUrl(String name) {
        return "http://" + address(SQS, 9324) + "/000000000000/" + name;
    }
}
