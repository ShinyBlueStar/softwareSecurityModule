package com.sample.system.ssm.service.dataaccess.adapter.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sample.system.ssm.service.domain.exception.SsmDomainException;
import com.sample.system.ssm.service.domain.model.Card;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VaultRepositoryHttpTest {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final VaultRepositoryImpl adapter = new VaultRepositoryImpl(json);
    private final Card card = new Card();
    private HttpServer server;
    private volatile JsonNode body;
    private volatile String route;

    @BeforeEach
    void start() throws Exception {
        card.setCardId(UUID.randomUUID());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ReflectionTestUtils.setField(adapter, "vaultBaseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(adapter, "timeoutSeconds", 5);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void respond(int status, String data) {
        server.createContext("/", exchange -> {
            try (exchange) {
                route = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
                body = json.readTree(exchange.getRequestBody());
                var response = ("{\"success\":" + (status == 200) + ",\"data\":" + data + "}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
    }

    @ParameterizedTest
    @CsvSource({"otp,providedOtp,true", "pin,providedPin,false", "cvv,encryptedData,true"})
    void forwardsOpaqueInputAndUsesRemoteDecision(String type, String field, boolean decision) throws Exception {
        respond(200, "{\"valid\":" + decision + "}");
        card.setEncryptedOtp("opaque-otp");
        card.setEncryptedPin("opaque-pin");
        card.setHashedPin("digest");
        card.setHashedCvv("digest");
        card.setValue("opaque-cvv");
        boolean valid = switch (type) {
            case "otp" -> adapter.verifyOtp(card);
            case "pin" -> adapter.verifyPin(card);
            default -> adapter.verifyCvv2(card);
        };
        assertEquals(decision, valid);
        assertEquals("POST /api/v1/vault/" + type + "/verify", route);
        assertEquals(card.getCardId().toString(), body.path("cardId").asText());
        assertEquals("opaque-" + type, body.path(field).asText());
    }

    @Test
    void readsExpiryFromRemoteService() throws Exception {
        respond(200, """
                {"encryptedOtp":"opaque","hashOtp":"digest","expireAt":"2030-01-01T00:00:00Z"}
                """);
        var result = adapter.generateOtp(card);
        assertEquals(Instant.parse("2030-01-01T00:00:00Z"), result.expireAt());
        assertEquals("opaque", result.encryptedOtp());
        assertEquals("POST /api/v1/vault/otp/generate", route);
    }

    @Test
    void mapsPinResponse() throws Exception {
        respond(200, """
                {"encryptedPin":"opaque","hashPin":"digest"}
                """);
        var result = adapter.generatePin(card);
        assertEquals("opaque", result.encryptedPin());
        assertEquals("digest", result.hashPin());
        assertEquals("POST /api/v1/vault/pin/generate", route);
    }

    @Test
    void forwardsGenerationData() throws Exception {
        respond(200, """
                {"encryptedCvv":"opaque","hashCvv":"digest"}
                """);
        card.setEncryptedData("request");
        assertEquals("opaque", adapter.generateCvv2(card).encryptedCvv());
        assertEquals("request", body.path("encryptedData").asText());
        assertEquals("POST /api/v1/vault/cvv/generate", route);
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 503})
    void cannotGenerateFromEmptyOrUnavailableResponse(int status) {
        respond(status, "null");
        card.setEncryptedData("request");
        assertThrows(SsmDomainException.class, () -> adapter.generateOtp(card));
        assertThrows(SsmDomainException.class, () -> adapter.generatePin(card));
        assertThrows(SsmDomainException.class, () -> adapter.generateCvv2(card));
    }
}
