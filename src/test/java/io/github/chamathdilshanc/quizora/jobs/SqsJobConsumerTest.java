package io.github.chamathdilshanc.quizora.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.chamathdilshanc.quizora.common.TestProperties;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityResponse;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

/**
 * When messages are deleted, retried or given up on.
 *
 * <p>Module: jobs (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class SqsJobConsumerTest {

    private final Queue<Message> inbox = new ConcurrentLinkedQueue<>();
    private final List<String> deleted = new CopyOnWriteArrayList<>();
    private final List<Integer> visibility = new CopyOnWriteArrayList<>();
    private final List<String> failures = new CopyOnWriteArrayList<>();
    private SqsJobConsumer consumer;

    @AfterEach
    void stop() {
        consumer.stop();
    }

    @Test
    void successfulJobsAreDeleted() {
        start(id -> {});
        send("ok", 1);

        await().untilAsserted(() -> assertThat(deleted).containsExactly("ok"));
        assertThat(failures).isEmpty();
    }

    @Test
    void permanentFailuresAreRecordedAndDeleted() {
        start(id -> {
            throw new PermanentJobException("bad file");
        });
        send("permanent", 1);

        await().untilAsserted(() -> assertThat(deleted).containsExactly("permanent"));
        assertThat(failures).containsExactly("bad file");
    }

    @Test
    void transientFailuresStayOnTheQueueWithBackoff() {
        start(id -> {
            throw new IllegalStateException("timeout");
        });
        send("transient", 2);

        await().untilAsserted(() -> assertThat(visibility).containsExactly(20));
        assertThat(deleted).isEmpty();
        assertThat(failures).isEmpty();
    }

    @Test
    void theLastAttemptMarksTheWorkFailedAndLeavesTheMessageForTheDeadLetterQueue() {
        start(id -> {
            throw new IllegalStateException("timeout");
        });
        send("last", 3);

        await().untilAsserted(() -> assertThat(failures).hasSize(1));
        await().untilAsserted(() -> assertThat(visibility).hasSize(1));
        assertThat(deleted).isEmpty();
    }

    private void send(String receipt, int receiveCount) {
        inbox.add(Message.builder()
                .body(UUID.randomUUID().toString())
                .receiptHandle(receipt)
                .attributes(Map.of(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, String.valueOf(receiveCount)))
                .build());
    }

    private void start(Consumer<UUID> work) {
        var handler = new JobHandler() {
            @Override
            public JobType type() {
                return JobType.INGEST;
            }

            @Override
            public void handle(UUID id) {
                work.accept(id);
            }

            @Override
            public void fail(UUID id, String reason) {
                failures.add(reason);
            }

            @Override
            public int failStale(Instant cutoff) {
                return 0;
            }
        };
        var sqs = new FakeSqs();
        var properties = TestProperties.create();
        consumer = new SqsJobConsumer(sqs, new JobPublisher(sqs, properties), List.of(handler), properties);
        consumer.start();
    }

    private class FakeSqs implements SqsClient {

        @Override
        public ReceiveMessageResponse receiveMessage(ReceiveMessageRequest request) {
            var next = inbox.poll();
            if (next == null) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return ReceiveMessageResponse.builder().messages(List.of()).build();
            }
            return ReceiveMessageResponse.builder().messages(next).build();
        }

        @Override
        public DeleteMessageResponse deleteMessage(DeleteMessageRequest request) {
            deleted.add(request.receiptHandle());
            return DeleteMessageResponse.builder().build();
        }

        @Override
        public ChangeMessageVisibilityResponse changeMessageVisibility(ChangeMessageVisibilityRequest request) {
            visibility.add(request.visibilityTimeout());
            return ChangeMessageVisibilityResponse.builder().build();
        }

        @Override
        public String serviceName() {
            return "sqs";
        }

        @Override
        public void close() {}
    }
}
