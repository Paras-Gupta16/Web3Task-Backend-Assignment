package com.example.Backend_Intern.service;

import com.example.Backend_Intern.BackendInternApplication;
import com.example.Backend_Intern.model.DeliveryRecord;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.InetSocketAddress;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DeliveryPersistenceRestartTest {
    private static MongoServer mongoServer;
    private static String mongoUri;

    @Autowired
    private DeliveryStore deliveryStore;

    @DynamicPropertySource
    static void configureMongo(DynamicPropertyRegistry registry) {
        try {
            mongoServer = new MongoServer(new MemoryBackend());
            InetSocketAddress address = mongoServer.bind();
            mongoUri = "mongodb://" + address.getHostString() + ":" + address.getPort() + "/delivery_restart_test";
        } catch (Exception ex) {
            throw new IllegalStateException("Could not start the in-memory MongoDB test server", ex);
        }
        registry.add("spring.data.mongodb.uri", () -> mongoUri);
    }

    @AfterAll
    static void stopMongoServer() {
        if (mongoServer != null) {
            mongoServer.shutdownNow();
        }
    }

    @Test
    void deliveryAndAttemptHistoryRemainAfterApplicationRestart() {
        DeliveryRecord record = new DeliveryRecord(
                "restart-job", "https://example.com/hook", "event-1", Map.of("value", 7));
        deliveryStore.save(record);
        deliveryStore.beginAttempt(record.getJobId(), 1);
        deliveryStore.completeAttempt(record.getJobId(), 1, "success", 200, "accepted", null);

        try (ConfigurableApplicationContext restarted = new SpringApplicationBuilder(BackendInternApplication.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.data.mongodb.uri=" + mongoUri,
                        "spring.main.banner-mode=off")
                .run()) {
            DeliveryRecord persisted = restarted.getBean(DeliveryStore.class)
                    .find(record.getJobId()).orElseThrow();

            assertEquals("success", persisted.getStatus());
            assertEquals(1, persisted.getAttempts().size());
            assertEquals(200, persisted.getAttempts().get(0).getResponseCode());
            assertEquals("accepted", persisted.getAttempts().get(0).getResponseBody());
            assertEquals(7, persisted.getPayload().get("value"));
        }
    }
}
