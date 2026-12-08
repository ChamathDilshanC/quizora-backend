package io.github.chamathdilshanc.quizora.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Which tokens may call the API.
 *
 * <p>Module: auth (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class AccessTokenValidatorTest {

    private final AccessTokenValidator validator = new AccessTokenValidator("app-client");

    @Test
    void acceptsACognitoAccessToken() {
        assertThat(isValid(Map.of("sub", "u1", "token_use", "access", "client_id", "app-client")))
                .isTrue();
    }

    @Test
    void acceptsAnAudienceBasedToken() {
        assertThat(isValid(Map.of("sub", "u1", "aud", List.of("app-client")))).isTrue();
    }

    @Test
    void rejectsIdTokensForeignClientsAndMissingSubjects() {
        assertThat(isValid(Map.of("sub", "u1", "token_use", "id", "aud", List.of("app-client"))))
                .isFalse();
        assertThat(isValid(Map.of("sub", "u1", "token_use", "access", "client_id", "other")))
                .isFalse();
        assertThat(isValid(Map.of("sub", "u1"))).isFalse();
        assertThat(isValid(Map.of("client_id", "app-client"))).isFalse();
    }

    private boolean isValid(Map<String, Object> claims) {
        var token = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .claims(all -> all.putAll(claims))
                .build();
        return !validator.validate(token).hasErrors();
    }
}
