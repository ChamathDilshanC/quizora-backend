package io.github.chamathdilshanc.quizora.jobs;

import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.util.UUID;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Messages carry only the entity ID; the worker reads current state from the database.
 *
 * <p>Module: jobs (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
public class JobPublisher {

    private final SqsClient sqs;
    private final QuizoraProperties.Queues queues;

    JobPublisher(SqsClient sqs, QuizoraProperties properties) {
        this.sqs = sqs;
        this.queues = properties.queues();
    }

    /** @throws software.amazon.awssdk.core.exception.SdkException if the message could not be sent */
    public void publish(JobType type, UUID id) {
        sqs.sendMessage(message -> message.queueUrl(queueUrl(type)).messageBody(id.toString()));
    }

    String queueUrl(JobType type) {
        return switch (type) {
            case INGEST -> queues.ingestUrl();
            case GENERATE -> queues.generateUrl();
        };
    }
}
