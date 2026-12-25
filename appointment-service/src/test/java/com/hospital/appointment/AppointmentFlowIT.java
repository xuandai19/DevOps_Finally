package com.hospital.appointment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.hospital.appointment.client.DoctorClient;
import com.hospital.appointment.client.PatientClient;
import com.hospital.appointment.dto.AppointmentResponse;
import com.hospital.appointment.dto.CreateAppointmentRequest;
import com.hospital.appointment.dto.SlotView;
import com.hospital.appointment.service.AppointmentWriter;
import com.hospital.common.idempotency.IdempotencyService;
import com.hospital.common.messaging.Topology;
import com.hospital.common.security.InternalAuth;
import com.hospital.common.security.Role;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Declarables;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test với PostgreSQL + RabbitMQ thật: chống đặt trùng khi đồng thời, idempotency key,
 * và outbox phát sự kiện thành công. Chạy bằng: ./gradlew :appointment-service:integrationTest
 */
@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.outbox.poll-interval-ms=200",
        "app.security.internal-secret=" + AppointmentFlowIT.SECRET})
class AppointmentFlowIT {

    static final String SECRET = "it-internal-secret-0123456789-abcdefgh";

    /** Queue giả lập consumer: nếu không có queue nào bind appointment.*, outbox phải giữ sự kiện lại. */
    @TestConfiguration
    static class TestQueues {
        @Bean
        Declarables appointmentEventSink() {
            return Topology.consumerQueue("it.appointment-events", "appointment.*");
        }
    }

    @Autowired
    private IdempotencyService idempotency;

    @Autowired
    private AppointmentWriter writer;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PatientClient patientClient;

    @MockitoBean
    private DoctorClient doctorClient;

    private final UUID doctorId = UUID.randomUUID();

    @BeforeEach
    void signRequestsAsAdmin() {
        InternalAuth auth = new InternalAuth(SECRET);
        UUID admin = UUID.randomUUID();
        rest.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
            auth.sign(request.getMethod().name(), request.getURI().getRawPath(),
                    request.getURI().getRawQuery(), body, admin, Role.ADMIN)
                    .forEach(request.getHeaders()::set);
            return execution.execute(request, body);
        }));
    }

    private Instant freshSlot() {
        // Mỗi test một ngày riêng: các khung 30 phút không được chồng lấn nhau.
        Instant start = Instant.now().plus(3 + ThreadLocalHolder.next(), ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.MINUTES);
        when(doctorClient.findWorkingSlot(eq(doctorId), eq(start)))
                .thenReturn(Optional.of(new SlotView(start, start.plus(30, ChronoUnit.MINUTES))));
        return start;
    }

    private ResponseEntity<AppointmentResponse> post(String key, UUID patientId, Instant start) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", key);
        headers.set("X-Correlation-Id", "it-" + key);
        return rest.exchange("/api/appointments", HttpMethod.POST,
                new HttpEntity<>(new CreateAppointmentRequest(patientId, doctorId, start, "IT"), headers),
                AppointmentResponse.class);
    }

    private HttpStatus postStatus(
            String key, UUID patientId, Instant start) {

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", key);
        headers.set("X-Correlation-Id", "it-" + key);

        ResponseEntity<String> response = rest.exchange(
                "/api/appointments",
                HttpMethod.POST,
                new HttpEntity<>(
                        new CreateAppointmentRequest(
                                patientId, doctorId, start, "IT"
                        ),
                        headers
                ),
                String.class
        );

        return HttpStatus.valueOf(response.getStatusCode().value());
    }

    @Test
    void sameIdempotencyKeyReturnsSameAppointment() {
        Instant start = freshSlot();
        UUID patient = UUID.randomUUID();
        String key = UUID.randomUUID().toString();

        ResponseEntity<AppointmentResponse> first = post(key, patient, start);
        ResponseEntity<AppointmentResponse> second = post(key, patient, start);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getBody().id()).isEqualTo(first.getBody().id());
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(first.getHeaders().getFirst("X-Correlation-Id")).isEqualTo("it-" + key);
        Integer rows = jdbc.queryForObject("select count(*) from appointments where doctor_id = ? "
                + "and slot_start = ?", Integer.class, doctorId, java.sql.Timestamp.from(start));
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void reusingKeyWithDifferentBodyIsRejected() {
        Instant start = freshSlot();
        String key = UUID.randomUUID().toString();
        post(key, UUID.randomUUID(), start);

        ResponseEntity<String> conflict = rest.exchange("/api/appointments", HttpMethod.POST,
                new HttpEntity<>(new CreateAppointmentRequest(UUID.randomUUID(), doctorId, start, "khac"),
                        keyHeader(key)), String.class);

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void concurrentBookingsOfSameSlotAllowExactlyOne() throws Exception {
        Instant start = freshSlot();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HttpStatus>> results = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<HttpStatus> task = () -> {
                ready.countDown();
                go.await();
                return postStatus(
                        UUID.randomUUID().toString(),
                        UUID.randomUUID(),
                        start
                );
            };
            results.add(pool.submit(task));
        }
        ready.await();
        go.countDown();

        long created = 0;
        long conflicts = 0;
        for (Future<HttpStatus> f : results) {
            HttpStatus status = f.get();
            if (status == HttpStatus.CREATED) {
                created++;
            } else if (status == HttpStatus.CONFLICT) {
                conflicts++;
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(conflicts).isEqualTo(threads - 1);
    }

    @Test
    void outboxEventsArePublishedToBroker() {
        Instant start = freshSlot();
        post(UUID.randomUUID().toString(), UUID.randomUUID(), start);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Integer pending = jdbc.queryForObject(
                    "select count(*) from outbox_events where published_at is null", Integer.class);
            assertThat(pending).isZero();
        });
    }

    @Test
    void overlappingIntervalsAreRejectedByServiceAndDatabase() {
        Instant eight = freshSlot();
        UUID patient = UUID.randomUUID();
        writer.create(patient, doctorId, eight, eight.plus(1, ChronoUnit.HOURS), null);
        Instant halfPast = eight.plus(30, ChronoUnit.MINUTES);
        Instant nine = eight.plus(1, ChronoUnit.HOURS);

        assertThatThrownBy(() -> writer.create(UUID.randomUUID(), doctorId, halfPast, nine, null))
                .hasMessageContaining("đã có người đặt");
        assertThatThrownBy(() -> writer.create(patient, UUID.randomUUID(), halfPast, nine, null))
                .hasMessageContaining("Bệnh nhân đã có lịch");
        // Ghi thẳng bằng SQL (bỏ qua tầng service): exclusion constraint vẫn chặn.
        assertThatThrownBy(() -> jdbc.update("insert into appointments (id, patient_id, doctor_id, slot_start, "
                        + "slot_end, status) values (?, ?, ?, ?, ?, 'BOOKED')", UUID.randomUUID(), UUID.randomUUID(),
                doctorId, Timestamp.from(halfPast), Timestamp.from(nine)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void crashedIdempotentRequestIsRetriedWithoutDuplicates() {
        String key = UUID.randomUUID().toString();
        Instant start = freshSlot();
        UUID patient = UUID.randomUUID();
        // Lỗi sau khi đã ghi lịch nhưng trước khi commit: lịch phải rollback cùng transaction.
        assertThatThrownBy(() -> idempotency.execute("it", key, "hash", String.class, () -> {
            writer.create(patient, doctorId, start, start.plus(30, ChronoUnit.MINUTES), null);
            throw new IllegalStateException("crash");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(countAt(start)).isZero();
        assertThat(statusOf(key)).isEqualTo("FAILED");

        // Giả lập process chết: khóa kẹt IN_PROGRESS quá hạn.
        jdbc.update("update idempotency_keys set status = 'IN_PROGRESS', updated_at = now() - interval '1 hour' "
                + "where idem_key = ?", key);
        idempotency.execute("it", key, "hash", String.class, () -> writer.create(patient, doctorId, start,
                start.plus(30, ChronoUnit.MINUTES), null).getId().toString());

        assertThat(countAt(start)).isEqualTo(1);
        assertThat(statusOf(key)).isEqualTo("COMPLETED");
    }

    @Test
    void eventWithoutBoundQueueIsNotMarkedPublished() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into outbox_events (id, aggregate_id, event_type, routing_key, payload) "
                + "values (?, 'x', 'Test', 'no.queue.bound', '{}')", id);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select last_error from outbox_events where id = ?", String.class, id)).contains("NO_ROUTE"));
        assertThat(jdbc.queryForObject("select published_at is null from outbox_events where id = ?",
                Boolean.class, id)).isTrue();
        jdbc.update("delete from outbox_events where id = ?", id);
    }

    private int countAt(Instant start) {
        return jdbc.queryForObject("select count(*) from appointments where doctor_id = ? and slot_start = ?",
                Integer.class, doctorId, Timestamp.from(start));
    }

    private String statusOf(String key) {
        return jdbc.queryForObject("select status from idempotency_keys where idem_key = ?", String.class, key);
    }

    private HttpHeaders keyHeader(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", key);
        return headers;
    }

    /** Sinh offset giây khác nhau cho mỗi test để các khung giờ không đụng nhau. */
    private static final class ThreadLocalHolder {
        private static final java.util.concurrent.atomic.AtomicInteger COUNTER =
                new java.util.concurrent.atomic.AtomicInteger();

        static long next() {
            return COUNTER.incrementAndGet();
        }
    }
}
