package io.github.chamathdilshanc.quizora.jobs;

import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;

/**
 * One poller per queue. A message is deleted only after its work succeeded or failed permanently; otherwise it is
 * redelivered and, after the queue's maximum receive count, moved to the dead-letter queue by SQS.
 *
 * <p>Module: jobs (transport).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
@ConditionalOnProperty(name = "quizora.worker.enabled", havingValue = "true")
class SqsJobConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SqsJobConsumer.class);
    private static final String GENERIC_FAILURE = "Something went wrong while processing. Please try again.";

    private final SqsClient sqs;
    private final JobPublisher queues;
    private final List<JobHandler> handlers;
    private final QuizoraProperties.Worker settings;

    private volatile boolean running;
    private ExecutorService executor;
    private ScheduledExecutorService heartbeats;

    SqsJobConsumer(SqsClient sqs, JobPublisher queues, List<JobHandler> handlers, QuizoraProperties properties) {
        this.sqs = sqs;
        this.queues = queues;
        this.handlers = handlers;
        this.settings = properties.worker();
    }

    @Override
    public void start() {
        running = true;
        executor = Executors.newVirtualThreadPerTaskExecutor();
        heartbeats = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("sqs-heartbeat").daemon().factory());
        handlers.forEach(handler -> executor.execute(() -> poll(handler)));
        log.info("worker started with concurrency {} per queue", settings.concurrency());
    }

    private void poll(JobHandler handler) {
        var queueUrl = queues.queueUrl(handler.type());
        var slots = new Semaphore(settings.concurrency());
        while (running) {
            try {
                slots.acquire();
                int reserved = 1 + slots.drainPermits();
                int started = 0;
                try {
                    for (var message : receive(queueUrl, Math.min(reserved, 10))) {
                        executor.execute(() -> {
                            try {
                                process(handler, queueUrl, message);
                            } finally {
                                slots.release();
                            }
                        });
                        started++;
                    }
                } finally {
                    slots.release(reserved - started);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException ex) {
                if (running) {
                    log.error("polling {} queue failed, retrying: {}", handler.type(), ex.getMessage());
                    pause();
                }
            }
        }
    }

    private List<Message> receive(String queueUrl, int max) {
        return sqs.receiveMessage(request -> request.queueUrl(queueUrl)
                        .maxNumberOfMessages(max)
                        .waitTimeSeconds((int) settings.waitTime().toSeconds())
                        .visibilityTimeout((int) settings.visibilityTimeout().toSeconds())
                        .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT))
                .messages();
    }

    private void process(JobHandler handler, String queueUrl, Message message) {
        UUID id;
        try {
            id = UUID.fromString(message.body().strip());
        } catch (IllegalArgumentException ex) {
            log.error("dropping malformed {} message", handler.type());
            delete(queueUrl, message);
            return;
        }
        int attempt = Integer.parseInt(
                message.attributes().getOrDefault(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, "1"));

        MDC.put("traceId", handler.type() + "-" + id);
        int visibility = (int) settings.visibilityTimeout().toSeconds();
        long interval = Math.max(1, visibility / 2);
        // Keeps a long-running job invisible so a second worker does not pick it up.
        var heartbeat = heartbeats.scheduleAtFixedRate(
                () -> changeVisibility(queueUrl, message, visibility), interval, interval, TimeUnit.SECONDS);
        try {
            handler.handle(id);
            heartbeat.cancel(false);
            delete(queueUrl, message);
        } catch (PermanentJobException ex) {
            heartbeat.cancel(false);
            log.warn("{} {} failed permanently: {}", handler.type(), id, ex.getMessage(), ex.getCause());
            handler.fail(id, ex.getMessage());
            delete(queueUrl, message);
        } catch (RuntimeException ex) {
            heartbeat.cancel(false);
            log.error("{} {} failed on attempt {}", handler.type(), id, attempt, ex);
            if (attempt >= settings.maxAttempts()) {
                // Left on the queue so SQS moves it to the dead-letter queue for inspection.
                handler.fail(id, GENERIC_FAILURE);
            }
            changeVisibility(queueUrl, message, Math.min(60, attempt * 10));
        } finally {
            heartbeat.cancel(false);
            MDC.remove("traceId");
        }
    }

    private void changeVisibility(String queueUrl, Message message, int seconds) {
        try {
            sqs.changeMessageVisibility(request -> request.queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .visibilityTimeout(seconds));
        } catch (RuntimeException ex) {
            log.warn("could not change message visibility: {}", ex.getMessage());
        }
    }

    private void delete(String queueUrl, Message message) {
        sqs.deleteMessage(request -> request.queueUrl(queueUrl).receiptHandle(message.receiptHandle()));
    }

    private void pause() {
        try {
            TimeUnit.SECONDS.sleep(5);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** Stops polling and waits for in-flight jobs; unfinished messages are redelivered later. */
    @Override
    public void stop() {
        running = false;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(25, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        heartbeats.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
