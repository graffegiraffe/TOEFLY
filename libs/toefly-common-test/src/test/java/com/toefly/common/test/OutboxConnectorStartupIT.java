package com.toefly.common.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.toefly.common.events.CloudEventAttributes;
import com.toefly.common.events.EventPayloadSerializer.SerializedPayload;
import com.toefly.common.observability.TraceparentProvider;
import com.toefly.common.outbox.IntegrationEvent;
import com.toefly.common.outbox.JdbcOutboxWriter;
import com.toefly.common.outbox.OutboxIntegrationEventPublisher;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * A fresh local stand (docs/09-infrastructure.md §2): {@code connect-init} registers the outbox connector of
 * {@code infra/compose/connect} before the service ran Flyway, so its task fails on the missing publication. Once the
 * service migrates and writes an event, the script restarts the task and the event written before the replication slot
 * existed still reaches Kafka, followed by later events.
 */
@Testcontainers(disabledWithoutDocker = true)
class OutboxConnectorStartupIT {

    private static final String TOPIC = "toefly.demo.item-created.v1";
    private static final String CONNECTOR = "outbox-demo-service";
    private static final String DEBEZIUM_PASSWORD = "debezium-test";
    private static final Path COMPOSE_CONNECT = Path.of("../../infra/compose/connect");
    private static final Network NETWORK = Network.newNetwork();
    private static final PostgreSQLContainer POSTGRES = PostgresTestcontainersConfiguration.newPostgres()
            .withNetwork(NETWORK)
            .withNetworkAliases("postgres");
    private static final KafkaContainer KAFKA =
            new KafkaContainer(ToeflyTestImages.KAFKA).withNetwork(NETWORK).withListener("kafka:19092");
    private static final GenericContainer<?> CONNECT = new GenericContainer<>(ToeflyTestImages.DEBEZIUM_CONNECT)
            .withNetwork(NETWORK)
            .withNetworkAliases("kafka-connect")
            .withEnv("BOOTSTRAP_SERVERS", "kafka:19092")
            .withEnv("GROUP_ID", "toefly-connect")
            .withEnv("CONFIG_STORAGE_TOPIC", "toefly-connect-configs")
            .withEnv("OFFSET_STORAGE_TOPIC", "toefly-connect-offsets")
            .withEnv("STATUS_STORAGE_TOPIC", "toefly-connect-status")
            .withExposedPorts(8083)
            .waitingFor(Wait.forHttp("/connectors").forPort(8083).withStartupTimeout(Duration.ofMinutes(3)));
    private static GenericContainer<?> connectInit;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static JdbcClient jdbc;
    private static TransactionTemplate transactions;

    @BeforeAll
    static void startStand() throws Exception {
        POSTGRES.start();
        KAFKA.start();
        CONNECT.dependsOn(KAFKA, POSTGRES).start();
        var dataSource =
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = JdbcClient.create(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        // infra/compose/postgres/init: the role exists before any service starts.
        jdbc.sql("CREATE ROLE debezium LOGIN REPLICATION PASSWORD '" + DEBEZIUM_PASSWORD + "'")
                .update();
        String connector = Files.readString(COMPOSE_CONNECT.resolve("outbox-connector.json.template"))
                .replace("__DB__", POSTGRES.getDatabaseName())
                .replace("__SHORT__", "demo")
                .replace("__SLOT__", "demo");
        connectInit = new GenericContainer<>("curlimages/curl:8.23.0")
                .withNetwork(NETWORK)
                .withEnv("CONNECT_URL", "http://kafka-connect:8083")
                .withEnv("DEBEZIUM_PASSWORD", DEBEZIUM_PASSWORD)
                .withEnv("INTERVAL", "2")
                .withCopyFileToContainer(
                        MountableFile.forHostPath(COMPOSE_CONNECT.resolve("register-connectors.sh")),
                        "/scripts/register-connectors.sh")
                .withCopyToContainer(Transferable.of(connector), "/connectors/" + CONNECTOR + ".json")
                .withCreateContainerCmdModifier(
                        cmd -> cmd.withEntrypoint("/bin/sh", "/scripts/register-connectors.sh"));
        connectInit.start();
    }

    @AfterAll
    static void stopStand() {
        connectInit.stop();
        CONNECT.stop();
        KAFKA.stop();
        POSTGRES.stop();
        NETWORK.close();
    }

    @Test
    void connectorStartsAfterFlywayAndSendsEarlierOutboxRows() throws Exception {
        await().atMost(Duration.ofMinutes(1)).until(() -> status().contains("Publication autocreation is disabled"));

        // The service writes an event before the publication and hence the replication slot exist.
        migrate("1000.4");
        UUID beforeSlot = publish();
        migrate("latest");

        try (var consumer = consumer()) {
            Set<UUID> received = new HashSet<>();
            await().atMost(Duration.ofMinutes(2)).until(() -> {
                consumer.poll(Duration.ofMillis(500))
                        .forEach(record -> received.add(CloudEventAttributes.fromHeaders(record.headers())
                                .id()));
                return received.contains(beforeSlot);
            });
            assertThat(status()).doesNotContain("\"state\":\"FAILED\"");

            UUID afterSlot = publish();
            await().atMost(Duration.ofMinutes(1)).until(() -> {
                consumer.poll(Duration.ofMillis(500))
                        .forEach(record -> received.add(CloudEventAttributes.fromHeaders(record.headers())
                                .id()));
                return received.contains(afterSlot);
            });
        }
        assertThat(connectInit.getLogs()).contains(CONNECTOR + ": failed, restarting");
        await().atMost(Duration.ofSeconds(30)).until(() -> connectInit.getLogs().contains(CONNECTOR + ": running"));
    }

    private static void migrate(String target) {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/common")
                .target(target)
                .load()
                .migrate();
    }

    private static UUID publish() {
        var publisher = new OutboxIntegrationEventPublisher(
                new JdbcOutboxWriter(jdbc),
                (topic, record) ->
                        new SerializedPayload(new byte[] {0, 1, 2}, "apicurio://toefly/" + topic + "-value/1"),
                new TraceparentProvider(new SimpleTracer()),
                "demo-service");
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        transactions.executeWithoutResult(status -> publisher.publish(new IntegrationEvent(
                eventId,
                TOPIC,
                "Item",
                "42",
                userId.toString(),
                "items/42",
                Instant.now(),
                userId,
                null,
                null,
                emptyRecord())));
        return eventId;
    }

    private static String status() throws Exception {
        return HTTP.send(
                        HttpRequest.newBuilder(URI.create("http://" + CONNECT.getHost() + ":"
                                        + CONNECT.getMappedPort(8083) + "/connectors/" + CONNECTOR + "/status"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString())
                .body();
    }

    private static KafkaConsumer<String, byte[]> consumer() {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "demo-consumer",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new ByteArrayDeserializer());
        consumer.subscribe(List.of(TOPIC));
        return consumer;
    }

    private static SpecificRecord emptyRecord() {
        class Empty extends GenericData.Record implements SpecificRecord {
            Empty() {
                super(SchemaBuilder.record("Empty").fields().endRecord());
            }
        }
        return new Empty();
    }
}
