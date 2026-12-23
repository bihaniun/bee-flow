package org.ubee.beeflow.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class DraftAssistAdminIT {

  private static final String PARSE_PATH = "/api/v1/admin/integrations/openapi/parse";
  private static final String PROPOSE_PATH = "/api/v1/admin/integrations/draft-from-openapi";
  private static final String SETTINGS_PATH = "/api/v1/admin/draft-assist/settings";

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JdbcTemplate jdbc;

  private String petstoreSpec;

  @BeforeEach
  void loadFixture() throws Exception {
    petstoreSpec =
        new ClassPathResource("draftassist/petstore-lite.json")
            .getContentAsString(StandardCharsets.UTF_8);
    resetSettings();
  }

  @AfterEach
  void resetSettings() {
    jdbc.update(
        """
        UPDATE draft_assist_settings
        SET system_overlay = NULL,
            prefs_json = '{}'::jsonb,
            few_shots_json = NULL,
            updated_by = NULL
        WHERE id = 1
        """);
  }

  @Test
  void parseMultipartPetstoreReturnsOperations() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "petstore-lite.json",
            MediaType.APPLICATION_JSON_VALUE,
            petstoreSpec.getBytes(StandardCharsets.UTF_8));

    mockMvc
        .perform(multipart(PARSE_PATH).file(file).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.operations.length()").value(greaterThanOrEqualTo(2)))
        .andExpect(jsonPath("$.operations[*].operationId", hasItems("listPets", "createPet")))
        .andExpect(jsonPath("$.warnings").isArray());
  }

  @Test
  void parseJsonSpecReturnsOperations() throws Exception {
    ObjectNode body = objectMapper.createObjectNode();
    body.put("spec", petstoreSpec);

    mockMvc
        .perform(
            post(PARSE_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.operations.length()").value(greaterThanOrEqualTo(2)))
        .andExpect(jsonPath("$.operations[*].operationId", hasItems("listPets", "createPet")));
  }

  @Test
  void parseInvalidOpenApiReturns400() throws Exception {
    mockMvc
        .perform(
            post(PARSE_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"spec\":\"not-json\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString("Invalid JSON")));
  }

  @Test
  void parseLoopbackUrlReturns400() throws Exception {
    mockMvc
        .perform(
            post(PARSE_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"http://127.0.0.1/openapi.json\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void proposeCreatePetReturnsDraftBundleWithoutSecrets() throws Exception {
    ObjectNode body = objectMapper.createObjectNode();
    body.put("spec", petstoreSpec);
    body.putNull("url");
    body.put("method", "POST");
    body.put("path", "/pets");
    body.put("operationId", "createPet");
    body.put("instructions", "optional operator notes");

    MvcResult result =
        mockMvc
            .perform(
                post(PROPOSE_PATH)
                    .with(adminJwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.schemaVersion").value("draft_bundle_v1"))
            .andExpect(jsonPath("$.llm.used").value(false))
            .andExpect(jsonPath("$.route.routeYaml").isNotEmpty())
            .andReturn();

    String responseBody = result.getResponse().getContentAsString();
    assertThat(responseBody).doesNotContain("eyJ");
    JsonNode bundle = objectMapper.readTree(responseBody);
    JsonNode credential = bundle.get("credential");
    if (credential != null && !credential.isNull()) {
      assertThat(credential.path("placeholderOnly").asBoolean()).isTrue();
    }
  }

  @Test
  void settingsGetDefaultsAndPutOverlayRoundTrip() throws Exception {
    mockMvc
        .perform(get(SETTINGS_PATH).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.errorEnrichedPrefix").value("enrichedData.lastError"))
        .andExpect(jsonPath("$.aliasNamingPattern").value("{vendor}-{scheme}"))
        .andExpect(jsonPath("$.nodeIdNamingPattern").value("task_{vendor}_{operationId}"))
        .andExpect(jsonPath("$.systemOverlay").value(nullValue()))
        .andExpect(jsonPath("$.fewShotExamples").isArray())
        .andExpect(jsonPath("$.fewShotExamples.length()").value(0))
        .andExpect(jsonPath("$.platformPrompt").isNotEmpty());

    mockMvc
        .perform(
            put(SETTINGS_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "errorEnrichedPrefix": "enrichedData.lastError",
                      "aliasNamingPattern": "{vendor}-{scheme}",
                      "nodeIdNamingPattern": "task_{vendor}_{operationId}",
                      "systemOverlay": "Prefer snake_case IMF leaves",
                      "fewShotExamples": [],
                      "platformPrompt": "attacker-controlled prompt"
                    }
                    """))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(SETTINGS_PATH).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.systemOverlay").value("Prefer snake_case IMF leaves"))
        .andExpect(jsonPath("$.platformPrompt").value(not(containsString("attacker-controlled"))));
  }

  @Test
  void putSettingsRejectsSecretLookingOverlay() throws Exception {
    mockMvc
        .perform(
            put(SETTINGS_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "errorEnrichedPrefix": "enrichedData.lastError",
                      "aliasNamingPattern": "{vendor}-{scheme}",
                      "nodeIdNamingPattern": "task_{vendor}_{operationId}",
                      "systemOverlay": "token eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig",
                      "fewShotExamples": []
                    }
                    """))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(get(SETTINGS_PATH).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.systemOverlay").value(nullValue()));
  }

  @Test
  void putSettingsRejectsJsonPasswordSecretOverlay() throws Exception {
    mockMvc
        .perform(
            put(SETTINGS_PATH)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "errorEnrichedPrefix": "enrichedData.lastError",
                      "aliasNamingPattern": "{vendor}-{scheme}",
                      "nodeIdNamingPattern": "task_{vendor}_{operationId}",
                      "systemOverlay": "{\\"password\\":\\"s3cret\\"}",
                      "fewShotExamples": []
                    }
                    """))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(get(SETTINGS_PATH).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.systemOverlay").value(nullValue()));
  }

  @Test
  void unauthenticatedRequestsReturn401() throws Exception {
    mockMvc.perform(get(SETTINGS_PATH)).andExpect(status().isUnauthorized());
    mockMvc
        .perform(put(SETTINGS_PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(post(PARSE_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"spec\":\"{}\"}"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post(PROPOSE_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"GET\",\"path\":\"/pets\"}"))
        .andExpect(status().isUnauthorized());
  }

  private static RequestPostProcessor adminJwt() {
    return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  }
}
