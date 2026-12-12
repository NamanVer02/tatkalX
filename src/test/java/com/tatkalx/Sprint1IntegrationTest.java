package com.tatkalx;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("dev")
class Sprint1IntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void actuatorHealthIsPublic() {
        ResponseEntity<JsonNode> response = restTemplate.getForEntity("/actuator/health", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("status").asText()).isEqualTo("UP");
    }

    @Test
    void registerLoginAndRoleEscalationPrevention() {
        String email = "user-" + UUID.randomUUID() + "@example.com";

        // Register ignores client-supplied role and creates USER
        ResponseEntity<JsonNode> registerResp = restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", email, "password", "Password123!", "role", "OPERATOR"),
                JsonNode.class
        );
        assertThat(registerResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(registerResp.getBody().get("role").asText()).isEqualTo("USER");

        // Duplicate email -> 409 Conflict
        ResponseEntity<JsonNode> dupResp = restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", email, "password", "Password123!"),
                JsonNode.class
        );
        assertThat(dupResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Invalid input -> 400 Bad Request
        ResponseEntity<JsonNode> invalidResp = restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", "not-an-email", "password", "short"),
                JsonNode.class
        );
        assertThat(invalidResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Valid login -> 200 OK with token
        ResponseEntity<JsonNode> loginResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("email", email, "password", "Password123!"),
                JsonNode.class
        );
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loginResp.getBody().get("token").asText()).isNotBlank();
        assertThat(loginResp.getBody().get("role").asText()).isEqualTo("USER");

        // Bad credentials -> 401 Unauthorized
        ResponseEntity<JsonNode> badLoginResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("email", email, "password", "WrongPassword!"),
                JsonNode.class
        );
        assertThat(badLoginResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void slotCreationAuthorizationValidationAndBrowse() {
        // Unauthenticated POST /api/v1/slots -> 401
        Instant start = Instant.now().plus(2, ChronoUnit.HOURS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        ResponseEntity<JsonNode> unauthResp = restTemplate.postForEntity(
                "/api/v1/slots",
                Map.of(
                        "title", "Ferry Ride",
                        "startTime", start.toString(),
                        "endTime", end.toString(),
                        "totalCapacity", 50,
                        "priceCents", 1500
                ),
                JsonNode.class
        );
        assertThat(unauthResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // USER role POST /api/v1/slots -> 403
        String userEmail = "slot-user-" + UUID.randomUUID() + "@example.com";
        restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", userEmail, "password", "Password123!"),
                JsonNode.class
        );
        String userToken = loginAndGetToken(userEmail, "Password123!");
        ResponseEntity<JsonNode> userCreateResp = restTemplate.exchange(
                "/api/v1/slots",
                HttpMethod.POST,
                bearerEntity(userToken, Map.of(
                        "title", "Ferry Ride",
                        "startTime", start.toString(),
                        "endTime", end.toString(),
                        "totalCapacity", 50,
                        "priceCents", 1500
                )),
                JsonNode.class
        );
        assertThat(userCreateResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Seeded OPERATOR login & create slot -> 201
        String operatorToken = loginAndGetToken("operator@tatkalx.local", "Operator123!");
        ResponseEntity<JsonNode> opCreateResp = restTemplate.exchange(
                "/api/v1/slots",
                HttpMethod.POST,
                bearerEntity(operatorToken, Map.of(
                        "title", "Morning Ferry",
                        "startTime", start.toString(),
                        "endTime", end.toString(),
                        "totalCapacity", 50,
                        "priceCents", 1500
                )),
                JsonNode.class
        );
        assertThat(opCreateResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID slotId = UUID.fromString(opCreateResp.getBody().get("id").asText());
        assertThat(opCreateResp.getBody().get("availableCapacity").asInt()).isEqualTo(50);

        // Invalid time range (endTime <= startTime) -> 400
        ResponseEntity<JsonNode> badRangeResp = restTemplate.exchange(
                "/api/v1/slots",
                HttpMethod.POST,
                bearerEntity(operatorToken, Map.of(
                        "title", "Invalid Slot",
                        "startTime", start.toString(),
                        "endTime", start.toString(),
                        "totalCapacity", 10,
                        "priceCents", 500
                )),
                JsonNode.class
        );
        assertThat(badRangeResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Past startTime -> 400
        Instant past = Instant.now().minus(1, ChronoUnit.HOURS);
        ResponseEntity<JsonNode> pastResp = restTemplate.exchange(
                "/api/v1/slots",
                HttpMethod.POST,
                bearerEntity(operatorToken, Map.of(
                        "title", "Past Slot",
                        "startTime", past.toString(),
                        "endTime", end.toString(),
                        "totalCapacity", 10,
                        "priceCents", 500
                )),
                JsonNode.class
        );
        assertThat(pastResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Public browse -> 200 OK
        ResponseEntity<JsonNode> browseResp = restTemplate.getForEntity("/api/v1/slots?page=-1&size=200", JsonNode.class);
        assertThat(browseResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(browseResp.getBody().get("content")).isNotEmpty();

        // Public get by ID -> 200 OK
        ResponseEntity<JsonNode> getResp = restTemplate.getForEntity("/api/v1/slots/" + slotId, JsonNode.class);
        assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResp.getBody().get("title").asText()).isEqualTo("Morning Ferry");

        // Missing slot -> 404 Not Found
        ResponseEntity<JsonNode> missingResp = restTemplate.getForEntity("/api/v1/slots/" + UUID.randomUUID(), JsonNode.class);
        assertThat(missingResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private String loginAndGetToken(String email, String password) {
        ResponseEntity<JsonNode> resp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("email", email, "password", password),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody().get("token").asText();
    }

    private HttpEntity<Object> bearerEntity(String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }
}
