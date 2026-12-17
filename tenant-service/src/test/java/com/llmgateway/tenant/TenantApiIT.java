package com.llmgateway.tenant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.tenant.repository.ApiKeyRepository;
import com.llmgateway.tenant.security.JwtTokenService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TenantApiIT {

    @BeforeAll
    static void forceUtcTimeZone() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    );

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private ApiKeyRepository apiKeyRepository;

    private static final String STARTER_PLAN_ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void fullTenantAndApiKeyLifecycleWithRbac() throws Exception {
        String adminToken = jwtTokenService.issueToken("admin-user", List.of("ADMIN"));
        String viewerToken = jwtTokenService.issueToken("viewer-user", List.of("VIEWER"));

        // 1. Unauthenticated request is rejected
        mockMvc.perform(get("/api/v1/admin/plans"))
                .andExpect(status().isUnauthorized());

        // 2. VIEWER can read seeded plans, cannot create a tenant
        mockMvc.perform(get("/api/v1/admin/plans")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(post("/api/v1/admin/tenants")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"blocked-team","planId":"%s","promptLoggingEnabled":false}
                                """.formatted(STARTER_PLAN_ID)))
                .andExpect(status().isForbidden());

        // 3. ADMIN creates a tenant
        MvcResult tenantResult = mockMvc.perform(post("/api/v1/admin/tenants")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"payments-team","planId":"%s","promptLoggingEnabled":false}
                                """.formatted(STARTER_PLAN_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("payments-team"))
                .andReturn();

        String tenantId = objectMapper.readTree(tenantResult.getResponse().getContentAsString())
                .get("id").asText();

        // 4. ADMIN creates an API key -> rawKey returned once, DB stores hash only
        MvcResult keyResult = mockMvc.perform(post("/api/v1/admin/tenants/{id}/keys", tenantId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"gateway-client"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rawKey").isNotEmpty())
                .andReturn();

        JsonNode keyJson = objectMapper.readTree(keyResult.getResponse().getContentAsString());
        String keyId = keyJson.get("id").asText();
        String rawKey = keyJson.get("rawKey").asText();

        var storedKey = apiKeyRepository.findById(UUID.fromString(keyId)).orElseThrow();
        assertThat(storedKey.getKeyHash()).isNotEqualTo(rawKey).hasSize(64);

        // 5. Listing keys never exposes rawKey
        mockMvc.perform(get("/api/v1/admin/tenants/{id}/keys", tenantId)
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rawKey").doesNotExist());

        // 6. Internal validation succeeds
        mockMvc.perform(post("/internal/v1/keys/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rawKey":"%s"}
                                """.formatted(rawKey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.tenantName").value("payments-team"));

        // 7. Rotate key -> old key becomes invalid, new key valid
        MvcResult rotatedResult = mockMvc.perform(post("/api/v1/admin/tenants/{tId}/keys/{kId}/rotate", tenantId, keyId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode rotatedJson = objectMapper.readTree(rotatedResult.getResponse().getContentAsString());
        String newKeyId = rotatedJson.get("id").asText();
        String newRawKey = rotatedJson.get("rawKey").asText();

        mockMvc.perform(post("/internal/v1/keys/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rawKey":"%s"}
                                """.formatted(rawKey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));

        mockMvc.perform(post("/internal/v1/keys/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rawKey":"%s"}
                                """.formatted(newRawKey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // 8. Revoke new key -> becomes invalid
        mockMvc.perform(delete("/api/v1/admin/tenants/{tId}/keys/{kId}", tenantId, newKeyId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/internal/v1/keys/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rawKey":"%s"}
                                """.formatted(newRawKey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));
    }
}
