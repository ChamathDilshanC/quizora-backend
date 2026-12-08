package io.github.chamathdilshanc.quizora.auth;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Amazon Cognito access tokens have no {@code aud} claim; they carry {@code client_id} and {@code token_use}. Other
 * providers use {@code aud}. Both shapes are accepted, but a Cognito ID token is rejected: it identifies the user to
 * the frontend and is not meant to authorize API calls.
 *
 * <p>Module: auth.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class AccessTokenValidator implements OAuth2TokenValidator<Jwt> {

    private final String clientId;

    AccessTokenValidator(String clientId) {
        this.clientId = clientId;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        var tokenUse = token.getClaimAsString("token_use");
        if (tokenUse != null && !"access".equals(tokenUse)) {
            return failure("Not an access token");
        }
        var audience = token.getAudience();
        boolean issuedForUs = clientId.equals(token.getClaimAsString("client_id"))
                || (audience != null && audience.contains(clientId));
        if (!issuedForUs) {
            return failure("Token was not issued for this application");
        }
        if (token.getSubject() == null || token.getSubject().isBlank()) {
            return failure("Token has no subject");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
