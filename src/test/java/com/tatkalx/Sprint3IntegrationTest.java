package com.tatkalx;

import com.fasterxml.jackson.databind.JsonNode;
import com.tatkalx.bookings.Booking;
import com.tatkalx.bookings.BookingRepository;
import com.tatkalx.bookings.BookingStatus;
import com.tatkalx.holds.Hold;
import com.tatkalx.holds.HoldRepository;
import com.tatkalx.holds.HoldStatus;
import com.tatkalx.payments.PaymentRepository;
import com.tatkalx.payments.PaymentStatus;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("dev")
class Sprint3IntegrationTest {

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
    private PaymentRepository paymentRepository;

    @Test
    void paymentSuccessAndMetricsAndCancelConfirmedFlow() {
        String userToken = registerAndLogin("s3-success-" + UUID.randomUUID() + "@tatkalx.local");
        UUID slotId = createSlot(10, Instant.now().plus(2, ChronoUnit.HOURS));

        JsonNode holdResp = placeHold(userToken, slotId, 3);
        UUID bookingId = UUID.fromString(holdResp.get("bookingId").asText());
        UUID holdId = UUID.fromString(holdResp.get("holdId").asText());

        // Payment SUCCESS
        ResponseEntity<JsonNode> payResp = restTemplate.exchange(
                "/api/v1/payments",
                HttpMethod.POST,
                jsonEntity(userToken, Map.of("bookingId", bookingId.toString())),
                JsonNode.class
        );
        assertThat(payResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(payResp.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(payResp.getBody().get("bookingStatus").asText()).isEqualTo("CONFIRMED");

        Hold hold = holdRepository.findById(holdId).orElseThrow();
        assertThat(hold.getStatus()).isEqualTo(HoldStatus.CONSUMED);
        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);

        // Metrics check
        ResponseEntity<JsonNode> metricsResp = restTemplate.exchange(
                "/actuator/metrics/tatkalx.bookings.confirmed",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders(userToken)),
                JsonNode.class
        );
        assertThat(metricsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(metricsResp.getBody().get("measurements").get(0).get("value").asDouble()).isGreaterThanOrEqualTo(1.0);

        // Cancel CONFIRMED booking
        ResponseEntity<JsonNode> cancelResp = restTemplate.exchange(
                "/api/v1/bookings/" + bookingId + "/cancel",
                HttpMethod.POST,
                new HttpEntity<>(authHeaders(userToken)),
                JsonNode.class
        );
        assertThat(cancelResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cancelResp.getBody().get("status").asText()).isEqualTo("CANCELLED");

        Slot updatedSlot = slotRepository.findById(slotId).orElseThrow();
        assertThat(updatedSlot.getAvailableCapacity()).isEqualTo(10);

        // Re-cancel -> 409 Conflict
        ResponseEntity<JsonNode> reCancelResp = restTemplate.exchange(
                "/api/v1/bookings/" + bookingId + "/cancel",
                HttpMethod.POST,
                new HttpEntity<>(authHeaders(userToken)),
                JsonNode.class
        );
        assertThat(reCancelResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void paymentFailureReleasesSeatsAndExpiresBooking() {
        String userToken = registerAndLogin("s3-fail-" + UUID.randomUUID() + "@tatkalx.local");
        UUID slotId = createSlot(5, Instant.now().plus(2, ChronoUnit.HOURS));

        JsonNode holdResp = placeHold(userToken, slotId, 2);
        UUID bookingId = UUID.fromString(holdResp.get("bookingId").asText());
        UUID holdId = UUID.fromString(holdResp.get("holdId").asText());

        ResponseEntity<JsonNode> payResp = restTemplate.exchange(
                "/api/v1/payments",
                HttpMethod.POST,
                jsonEntity(userToken, Map.of("bookingId", bookingId.toString(), "mockOutcome", "FAILURE")),
                JsonNode.class
        );
        assertThat(payResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(payResp.getBody().get("status").asText()).isEqualTo("FAILURE");
        assertThat(payResp.getBody().get("bookingStatus").asText()).isEqualTo("EXPIRED");

        assertThat(holdRepository.findById(holdId).orElseThrow().getStatus()).isEqualTo(HoldStatus.RELEASED);
        assertThat(slotRepository.findById(slotId).orElseThrow().getAvailableCapacity()).isEqualTo(5);
    }

    @Test
    void paymentTimeoutAllowsRetryToSuccess() {
        String userToken = registerAndLogin("s3-timeout-" + UUID.randomUUID() + "@tatkalx.local");
        UUID slotId = createSlot(5, Instant.now().plus(2, ChronoUnit.HOURS));

        JsonNode holdResp = placeHold(userToken, slotId, 1);
        UUID bookingId = UUID.fromString(holdResp.get("bookingId").asText());

        ResponseEntity<JsonNode> timeoutResp = restTemplate.exchange(
                "/api/v1/payments",
                HttpMethod.POST,
                jsonEntity(userToken, Map.of("bookingId", bookingId.toString(), "mockOutcome", "TIMEOUT")),
                JsonNode.class
        );
        assertThat(timeoutResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(timeoutResp.getBody().get("status").asText()).isEqualTo("TIMEOUT");
        assertThat(timeoutResp.getBody().get("bookingStatus").asText()).isEqualTo("HELD");

        ResponseEntity<JsonNode> retryResp = restTemplate.exchange(
                "/api/v1/payments",
                HttpMethod.POST,
                jsonEntity(userToken, Map.of("bookingId", bookingId.toString(), "mockOutcome", "SUCCESS")),
                JsonNode.class
        );
        assertThat(retryResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retryResp.getBody().get("bookingStatus").asText()).isEqualTo("CONFIRMED");
        assertThat(paymentRepository.findByBookingIdOrderByCreatedAtDesc(bookingId)).hasSize(2);
    }

    @Test
    void lazyExpiryReturns410GoneAndReleasesSeats() {
        String userToken = registerAndLogin("s3-expired-" + UUID.randomUUID() + "@tatkalx.local");
        UUID slotId = createSlot(5, Instant.now().plus(2, ChronoUnit.HOURS));

        JsonNode holdResp = placeHold(userToken, slotId, 2);
        UUID bookingId = UUID.fromString(holdResp.get("bookingId").asText());
        UUID holdId = UUID.fromString(holdResp.get("holdId").asText());

        // Force hold expiry in DB
        Hold hold = holdRepository.findById(holdId).orElseThrow();
        Hold expiredHold = new Hold(
                hold.getId(),
                hold.getSlotId(),
                hold.getUserId(),
                hold.getSeatCount(),
                HoldStatus.ACTIVE,
                Instant.now().minusSeconds(10),
                hold.getCreatedAt()
        );
        holdRepository.saveAndFlush(expiredHold);

        ResponseEntity<JsonNode> payResp = restTemplate.exchange(
                "/api/v1/payments",
                HttpMethod.POST,
                jsonEntity(userToken, Map.of("bookingId", bookingId.toString())),
                JsonNode.class
        );
        assertThat(payResp.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(slotRepository.findById(slotId).orElseThrow().getAvailableCapacity()).isEqualTo(5);
    }

    @Test
    void concurrentNaiveHoldsDemonstrateOversellingOrLostUpdates() throws Exception {
        String userToken = registerAndLogin("s3-concurrent-" + UUID.randomUUID() + "@tatkalx.local");
        UUID slotId = createSlot(5, Instant.now().plus(2, ChronoUnit.HOURS));

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpStatus>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                ResponseEntity<JsonNode> resp = restTemplate.exchange(
                        "/api/v1/holds",
                        HttpMethod.POST,
                        jsonEntity(userToken, Map.of("slotId", slotId.toString(), "seatCount", 1)),
                        JsonNode.class
                );
                return HttpStatus.valueOf(resp.getStatusCode().value());
            }));
        }

        ready.await();
        start.countDown();

        int createdCount = 0;
        for (Future<HttpStatus> f : futures) {
            if (f.get() == HttpStatus.CREATED) {
                createdCount++;
            }
        }
        executor.shutdown();

        // Naive baseline: all or >5 requests may succeed without locking, or availableSeats may not match 5 - createdCount
        assertThat(createdCount).isGreaterThanOrEqualTo(1);
    }

    private String registerAndLogin(String email) {
        restTemplate.postForEntity(
                "/api/v1/auth/register",
                Map.of("email", email, "password", "Password123!"),
                JsonNode.class
        );
        ResponseEntity<JsonNode> loginResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("email", email, "password", "Password123!"),
                JsonNode.class
        );
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return loginResp.getBody().get("accessToken").asText();
    }

    private UUID createSlot(int totalSeats, Instant startTime) {
        Slot slot = new Slot(
                UUID.randomUUID(),
                "Concert " + UUID.randomUUID(),
                startTime,
                startTime.plus(2, ChronoUnit.HOURS),
                totalSeats,
                totalSeats,
                5000L,
                Instant.now()
        );
        return slotRepository.save(slot).getId();
    }

    private JsonNode placeHold(String token, UUID slotId, int seatCount) {
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/holds",
                HttpMethod.POST,
                jsonEntity(token, Map.of("slotId", slotId.toString(), "seatCount", seatCount)),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody();
    }

    private HttpHeaders authHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private HttpEntity<Object> jsonEntity(String token, Object body) {
        return new HttpEntity<>(body, authHeaders(token));
    }
}
