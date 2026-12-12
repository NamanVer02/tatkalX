package com.tatkalx;

import com.fasterxml.jackson.databind.JsonNode;
import com.tatkalx.bookings.Booking;
import com.tatkalx.bookings.BookingRepository;
import com.tatkalx.bookings.BookingStateMachine;
import com.tatkalx.bookings.BookingStatus;
import com.tatkalx.bookings.InvalidStateTransitionException;
import com.tatkalx.holds.Hold;
import com.tatkalx.holds.HoldExpiryScheduler;
import com.tatkalx.holds.HoldRepository;
import com.tatkalx.holds.HoldStatus;
import com.tatkalx.slots.Slot;
import com.tatkalx.slots.SlotRepository;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("dev")
class Sprint2IntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private SlotRepository slotRepository;

    @Autowired
    private HoldRepository holdRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BookingStateMachine bookingStateMachine;

    @Autowired
    private HoldExpiryScheduler holdExpiryScheduler;

    @Test
    void placeHoldAndBookingHistoryAndValidation() {
        String operatorToken = login("operator@tatkalx.local", "Operator123!");
        String userToken = registerAndLoginUser();

        UUID slotId = createSlot(operatorToken, "Ferry 10:00", 5, 1500L);

        // Invalid seatCount (0) -> 400
        ResponseEntity<JsonNode> badSeatResp = postWithAuth(
                "/api/v1/holds",
                userToken,
                Map.of("slotId", slotId.toString(), "seatCount", 0)
        );
        assertThat(badSeatResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Missing slot -> 404
        ResponseEntity<JsonNode> missingSlotResp = postWithAuth(
                "/api/v1/holds",
                userToken,
                Map.of("slotId", UUID.randomUUID().toString(), "seatCount", 1)
        );
        assertThat(missingSlotResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        // Happy path -> 201 Created
        ResponseEntity<JsonNode> holdResp = postWithAuth(
                "/api/v1/holds",
                userToken,
                Map.of("slotId", slotId.toString(), "seatCount", 3)
        );
        assertThat(holdResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(holdResp.getBody().get("status").asText()).isEqualTo("HELD");
        UUID bookingId = UUID.fromString(holdResp.getBody().get("bookingId").asText());

        Slot updatedSlot = slotRepository.findById(slotId).orElseThrow();
        assertThat(updatedSlot.getAvailableCapacity()).isEqualTo(2);

        // Insufficient capacity -> 409 Conflict
        ResponseEntity<JsonNode> conflictResp = postWithAuth(
                "/api/v1/holds",
                userToken,
                Map.of("slotId", slotId.toString(), "seatCount", 3)
        );
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Booking history -> 200 OK
        ResponseEntity<JsonNode> historyResp = getWithAuth("/api/v1/bookings?page=0&size=10", userToken);
        assertThat(historyResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode content = historyResp.getBody().get("content");
        assertThat(content.isArray()).isTrue();
        assertThat(content).hasSize(1);
        JsonNode item = content.get(0);
        assertThat(item.get("bookingId").asText()).isEqualTo(bookingId.toString());
        assertThat(item.get("seatCount").asInt()).isEqualTo(3);
        assertThat(item.get("totalAmountCents").asLong()).isEqualTo(4500L);
        assertThat(item.get("status").asText()).isEqualTo("HELD");
        assertThat(item.get("holdExpiresAt").asText()).isNotBlank();
    }

    @Test
    void bookingStateMachineRejectsInvalidTransition() {
        Booking booking = new Booking(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                2,
                2000L,
                BookingStatus.HELD,
                Instant.now(),
                Instant.now()
        );
        assertThatThrownBy(() -> bookingStateMachine.transition(booking, BookingStatus.CONFIRMED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void holdExpirySweepReleasesSeats() {
        String operatorToken = login("operator@tatkalx.local", "Operator123!");
        String userToken = registerAndLoginUser();
        UUID slotId = createSlot(operatorToken, "Expiry Slot", 4, 1000L);

        ResponseEntity<JsonNode> holdResp = postWithAuth(
                "/api/v1/holds",
                userToken,
                Map.of("slotId", slotId.toString(), "seatCount", 2)
        );
        assertThat(holdResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID holdId = UUID.fromString(holdResp.getBody().get("holdId").asText());
        UUID bookingId = UUID.fromString(holdResp.getBody().get("bookingId").asText());

        // Force hold to be expired in DB
        Hold hold = holdRepository.findById(holdId).orElseThrow();
        Hold expiredHold = new Hold(
                hold.getId(),
                hold.getSlotId(),
                hold.getUserId(),
                hold.getSeatCount(),
                HoldStatus.ACTIVE,
                Instant.now().minus(5, ChronoUnit.MINUTES),
                hold.getCreatedAt()
        );
        holdRepository.save(expiredHold);

        holdExpiryScheduler.sweepExpiredHolds();

        Hold sweptHold = holdRepository.findById(holdId).orElseThrow();
        assertThat(sweptHold.getStatus()).isEqualTo(HoldStatus.EXPIRED);

        Booking sweptBooking = bookingRepository.findById(bookingId).orElseThrow();
        assertThat(sweptBooking.getStatus()).isEqualTo(BookingStatus.EXPIRED);

        Slot releasedSlot = slotRepository.findById(slotId).orElseThrow();
        assertThat(releasedSlot.getAvailableCapacity()).isEqualTo(4);
    }

    private String login(String email, String password) {
        ResponseEntity<JsonNode> resp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("email", email, "password", password),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody().get("token").asText();
    }

    private String registerAndLoginUser() {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<JsonNode> reg = restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", email, "password", "Password123!"),
                JsonNode.class
        );
        assertThat(reg.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return login(email, "Password123!");
    }

    private UUID createSlot(String operatorToken, String title, int capacity, long priceCents) {
        Instant start = Instant.now().plus(2, ChronoUnit.HOURS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        ResponseEntity<JsonNode> resp = postWithAuth(
                "/api/v1/slots",
                operatorToken,
                Map.of(
                        "title", title,
                        "startTime", start.toString(),
                        "endTime", end.toString(),
                        "totalCapacity", capacity,
                        "priceCents", priceCents
                )
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(resp.getBody().get("id").asText());
    }

    private ResponseEntity<JsonNode> postWithAuth(String path, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.postForEntity(path, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> getWithAuth(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }
}
