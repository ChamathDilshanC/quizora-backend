package io.github.chamathdilshanc.quizora.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import io.github.chamathdilshanc.quizora.common.TestProperties;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Runs the production decoder against a local issuer with Cognito-shaped tokens, which have neither a {@code typ}
 * header nor an {@code aud} claim.
 *
 * <p>Module: auth (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class JwtDecoderTest {

    private static HttpServer server;
    private static String issuer;
    private static RSAKey key;
    private static JwtDecoder decoder;

    @BeforeAll
    static void startIssuer() throws IOException, JOSEException {
        key = new RSAKeyGenerator(2048)
                .keyID("k1")
                .algorithm(JWSAlgorithm.RS256)
                .generate();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        issuer = "http://127.0.0.1:" + server.getAddress().getPort() + "/pool";
        serve("/pool/.well-known/openid-configuration", """
                {"issuer":"%s","jwks_uri":"%s/jwks","subject_types_supported":["public"],\
                "response_types_supported":["code"],"id_token_signing_alg_values_supported":["RS256"],\
                "authorization_endpoint":"%s/authorize","token_endpoint":"%s/token"}""".formatted(issuer, issuer, issuer, issuer));
        serve("/pool/jwks", new JWKSet(key.toPublicJWK()).toString());
        server.start();

        var base = TestProperties.create();
        var properties = new QuizoraProperties(
                base.worker(),
                new QuizoraProperties.Security(issuer, "app-client", List.of("http://localhost:3000")),
                base.aws(),
                base.storage(),
                base.queues(),
                base.limits(),
                base.ai());
        decoder = new SecurityConfig().jwtDecoder(properties);
    }

    @AfterAll
    static void stopIssuer() {
        server.stop(0);
    }

    @Test
    void acceptsACognitoShapedAccessToken() throws JOSEException {
        assertThat(decoder.decode(token(issuer, "access", Instant.now().plusSeconds(300)))
                        .getSubject())
                .isEqualTo("user-1");
    }

    @Test
    void rejectsIdTokensExpiredTokensAndForeignIssuers() throws JOSEException {
        var idToken = token(issuer, "id", Instant.now().plusSeconds(300));
        var expired = token(issuer, "access", Instant.now().minusSeconds(300));
        var foreign = token("https://other.example", "access", Instant.now().plusSeconds(300));

        assertThatThrownBy(() -> decoder.decode(idToken)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(expired)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(foreign)).isInstanceOf(JwtException.class);
    }

    private static String token(String tokenIssuer, String use, Instant expiry) throws JOSEException {
        var claims = new JWTClaimsSet.Builder()
                .issuer(tokenIssuer)
                .subject("user-1")
                .claim("client_id", "app-client")
                .claim("token_use", use)
                .expirationTime(Date.from(expiry))
                .build();
        var jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static void serve(String path, String body) {
        server.createContext(path, exchange -> {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("content-type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }
}
