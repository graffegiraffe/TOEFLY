package com.toefly.classroom.adapter.out.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.toefly.classroom.application.port.in.DependencyUnavailableException;
import com.toefly.classroom.application.port.out.TutorSeatsPort.Seats;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** billing-service {@code GET /internal/v1/tutors/{tutorId}/seats} (docs/05 §9.3.5) against WireMock. */
class BillingSeatsAdapterTest {

    static final WireMockServer BILLING = new WireMockServer(options().dynamicPort());
    static final UUID TUTOR = UUID.fromString("6f1d2c3b-4a5e-4f60-8a71-92b3c4d5e6f7");

    BillingSeatsAdapter adapter;

    @BeforeAll
    static void startServer() {
        BILLING.start();
    }

    @AfterAll
    static void stopServer() {
        BILLING.stop();
    }

    @BeforeEach
    void setUp() {
        BILLING.resetAll();
        adapter = new BillingSeatsAdapter(RestClient.builder()
                .baseUrl(BILLING.baseUrl())
                .requestFactory(new SimpleClientHttpRequestFactory())
                .build());
    }

    @Test
    @DisplayName("docs/04 §5.8: the seats of the tutor's plan are read before an acceptance")
    void readsSeats() {
        BILLING.stubFor(get(urlPathEqualTo("/internal/v1/tutors/" + TUTOR + "/seats"))
                .willReturn(
                        okJson("{\"tutorId\":\"" + TUTOR + "\",\"seatLimit\":10,\"seatsUsed\":4,\"seatsFree\":6}")));

        assertThat(adapter.seats(TUTOR)).isEqualTo(new Seats(10, 4, 6));
    }

    @Test
    @DisplayName("docs/04 §3.13: any failure of billing-service fails the acceptance closed")
    void failsClosed() {
        BILLING.stubFor(get(urlPathEqualTo("/internal/v1/tutors/" + TUTOR + "/seats"))
                .willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> adapter.seats(TUTOR))
                .isInstanceOf(DependencyUnavailableException.class)
                .extracting("dependency")
                .isEqualTo("billing-service");
    }
}
