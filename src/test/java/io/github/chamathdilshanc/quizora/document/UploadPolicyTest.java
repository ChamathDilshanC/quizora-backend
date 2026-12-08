package io.github.chamathdilshanc.quizora.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.chamathdilshanc.quizora.common.ApiException;
import io.github.chamathdilshanc.quizora.common.TestProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Upload type, size and key ownership rules.
 *
 * <p>Module: document (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class UploadPolicyTest {

    private final UploadPolicy policy = new UploadPolicy(TestProperties.create());

    @Test
    void acceptsASupportedFile() {
        policy.check("Biology Notes.PDF", UploadPolicy.PDF, 1024);
    }

    @ParameterizedTest
    @CsvSource({
        "a.exe, application/octet-stream, 10",
        "a.exe, application/pdf, 10",
        "a.pdf, application/pdf, 0",
        "a.pdf, application/pdf, 1000001"
    })
    void rejectsUnsupportedFiles(String name, String type, long size) {
        assertThatThrownBy(() -> policy.check(name, type, size)).isInstanceOf(ApiException.class);
    }

    @Test
    void issuedKeysBelongToTheirUser() {
        var key = policy.newKey("user-1", UploadPolicy.PDF);

        policy.checkOwnKey("user-1", key);

        assertThat(key).startsWith("users/user-1/").endsWith(".pdf");
        assertThatThrownBy(() -> policy.checkOwnKey("user-2", key)).isInstanceOf(ApiException.class);
    }

    @Test
    void subjectsWithUnsafeCharactersAreHashed() {
        var key = policy.newKey("auth0|../../etc", UploadPolicy.TEXT);

        assertThat(key).matches("users/[0-9a-f]{64}/[0-9a-f-]{36}\\.txt");
        policy.checkOwnKey("auth0|../../etc", key);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "users/user-1/../user-2/00000000-0000-0000-0000-000000000000.pdf",
                "users/user-1/other.pdf",
                "backups/db.sql"
            })
    void rejectsKeysItDidNotIssue(String key) {
        assertThatThrownBy(() -> policy.checkOwnKey("user-1", key)).isInstanceOf(ApiException.class);
    }
}
