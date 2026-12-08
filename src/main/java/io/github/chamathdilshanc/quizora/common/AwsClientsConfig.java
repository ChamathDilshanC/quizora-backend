package io.github.chamathdilshanc.quizora.common;

import java.net.URI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Builds S3 and SQS clients. An endpoint override switches to path-style addressing and dummy credentials, which is
 * what local emulators expect; on AWS the overrides are empty.
 *
 * <p>Module: common (adapters).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Configuration(proxyBeanMethods = false)
class AwsClientsConfig {

    @Bean
    S3Client s3Client(QuizoraProperties properties) {
        var aws = properties.aws();
        var builder =
                S3Client.builder().region(Region.of(aws.region())).credentialsProvider(credentials(aws.s3Endpoint()));
        if (isSet(aws.s3Endpoint())) {
            builder.endpointOverride(URI.create(aws.s3Endpoint())).forcePathStyle(true);
        }
        return builder.build();
    }

    @Bean
    S3Presigner s3Presigner(QuizoraProperties properties) {
        var aws = properties.aws();
        // The browser uses this URL, so a containerised setup can expose a different host than the backend uses.
        var endpoint = isSet(aws.s3PublicEndpoint()) ? aws.s3PublicEndpoint() : aws.s3Endpoint();
        var builder = S3Presigner.builder().region(Region.of(aws.region())).credentialsProvider(credentials(endpoint));
        if (isSet(endpoint)) {
            builder.endpointOverride(URI.create(endpoint))
                    .serviceConfiguration(S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .build());
        }
        return builder.build();
    }

    @Bean
    SqsClient sqsClient(QuizoraProperties properties) {
        var aws = properties.aws();
        var builder =
                SqsClient.builder().region(Region.of(aws.region())).credentialsProvider(credentials(aws.sqsEndpoint()));
        if (isSet(aws.sqsEndpoint())) {
            builder.endpointOverride(URI.create(aws.sqsEndpoint()));
        }
        return builder.build();
    }

    private static AwsCredentialsProvider credentials(String endpointOverride) {
        return isSet(endpointOverride)
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local"))
                : DefaultCredentialsProvider.builder().build();
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }
}
