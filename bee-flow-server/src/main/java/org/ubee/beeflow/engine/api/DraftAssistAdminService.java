package org.ubee.beeflow.engine.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.ubee.beeflow.engine.api.AdminDtos.DraftAssistSettingsRequest;
import org.ubee.beeflow.engine.api.AdminDtos.DraftAssistSettingsResponse;
import org.ubee.beeflow.engine.api.AdminDtos.DraftFromOpenApiRequest;
import org.ubee.beeflow.engine.api.AdminDtos.ImfFieldDto;
import org.ubee.beeflow.engine.api.AdminDtos.OpenApiParseRequest;
import org.ubee.beeflow.engine.api.AdminDtos.OpenApiParseResponse;
import org.ubee.beeflow.engine.draftassist.DraftAssistPrefs;
import org.ubee.beeflow.engine.draftassist.DraftAssistPrefs.FewShotExample;
import org.ubee.beeflow.engine.draftassist.DraftAssistSettingsService;
import org.ubee.beeflow.engine.draftassist.DraftBundle;
import org.ubee.beeflow.engine.draftassist.DraftProposeService;
import org.ubee.beeflow.engine.draftassist.DraftSecretScan;
import org.ubee.beeflow.engine.draftassist.OpenApiDocumentParser;
import org.ubee.beeflow.engine.draftassist.OpenApiDocumentParser.ListedOpenApi;
import org.ubee.beeflow.engine.draftassist.OpenApiOperationSummary;
import org.ubee.beeflow.engine.draftassist.OpenApiParseException;
import org.ubee.beeflow.engine.draftassist.SsrfSafeUrlFetcher;

@Service
public class DraftAssistAdminService {

  private final OpenApiDocumentParser parser;
  private final SsrfSafeUrlFetcher urlFetcher;
  private final DraftProposeService proposeService;
  private final DraftAssistSettingsService settingsService;
  private final AdminConfigService adminConfigService;
  private final ObjectMapper objectMapper;
  private final String platformPrompt;

  public DraftAssistAdminService(
      OpenApiDocumentParser parser,
      SsrfSafeUrlFetcher urlFetcher,
      DraftProposeService proposeService,
      DraftAssistSettingsService settingsService,
      AdminConfigService adminConfigService,
      ObjectMapper objectMapper) {
    this.parser = parser;
    this.urlFetcher = urlFetcher;
    this.proposeService = proposeService;
    this.settingsService = settingsService;
    this.adminConfigService = adminConfigService;
    this.objectMapper = objectMapper;
    this.platformPrompt = readPlatformPrompt();
  }

  public OpenApiParseResponse parseFile(MultipartFile file) throws OpenApiParseException {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("file is required");
    }
    try {
      return parseSpec(new String(file.getBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new IllegalArgumentException("Unable to read uploaded OpenAPI file", e);
    }
  }

  public OpenApiParseResponse parseJson(OpenApiParseRequest body) throws OpenApiParseException {
    if (body == null) {
      throw new IllegalArgumentException("url or spec is required");
    }
    return parseSpec(resolveSpec(body.spec(), body.url()));
  }

  public DraftBundle propose(DraftFromOpenApiRequest body) throws OpenApiParseException {
    if (body == null) {
      throw new IllegalArgumentException("spec or url is required");
    }
    String spec = resolveSpec(body.spec(), body.url());
    String method = body.method();
    String path = body.path();
    if (!StringUtils.hasText(method) || !StringUtils.hasText(path)) {
      OpenApiOperationSummary match = matchOperation(spec, body.operationId());
      method = match.method();
      path = match.path();
    }
    List<String> imfPaths =
        adminConfigService.listImfSchemaPaths().stream().map(ImfFieldDto::path).toList();
    return proposeService.propose(spec, method, path, imfPaths, body.instructions());
  }

  public DraftAssistSettingsResponse getSettings() {
    return toResponse(settingsService.load());
  }

  public DraftAssistSettingsResponse updateSettings(DraftAssistSettingsRequest body) {
    DraftAssistSettingsRequest incoming =
        body == null
            ? new DraftAssistSettingsRequest(null, null, null, null, List.of(), null)
            : body;
    rejectSecrets("systemOverlay", incoming.systemOverlay());
    rejectSecrets("fewShotExamples", serializeFewShots(incoming.fewShotExamples()));
    DraftAssistPrefs prefs =
        new DraftAssistPrefs(
            incoming.errorEnrichedPrefix(),
            incoming.aliasNamingPattern(),
            incoming.nodeIdNamingPattern(),
            incoming.systemOverlay(),
            incoming.fewShotExamples());
    return toResponse(settingsService.update(prefs, currentActor()));
  }

  private OpenApiParseResponse parseSpec(String spec) throws OpenApiParseException {
    ListedOpenApi listed = parser.listOpenApi(spec);
    return new OpenApiParseResponse(listed.operations(), listed.warnings());
  }

  private String resolveSpec(String spec, String url) {
    if (StringUtils.hasText(spec)) {
      return spec;
    }
    if (StringUtils.hasText(url)) {
      return urlFetcher.fetch(url);
    }
    throw new IllegalArgumentException("spec or url is required");
  }

  private OpenApiOperationSummary matchOperation(String spec, String operationId)
      throws OpenApiParseException {
    if (!StringUtils.hasText(operationId)) {
      throw new IllegalArgumentException("method and path, or operationId, is required");
    }
    return parser.listOperations(spec).stream()
        .filter(op -> operationId.equals(op.operationId()))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown operation: " + operationId));
  }

  private DraftAssistSettingsResponse toResponse(DraftAssistPrefs prefs) {
    return new DraftAssistSettingsResponse(
        prefs.errorEnrichedPrefix(),
        prefs.aliasNamingPattern(),
        prefs.nodeIdNamingPattern(),
        prefs.systemOverlay(),
        prefs.fewShotExamples(),
        platformPrompt);
  }

  private String serializeFewShots(List<FewShotExample> examples) {
    if (examples == null || examples.isEmpty()) {
      return "";
    }
    try {
      return objectMapper.writeValueAsString(examples);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("fewShotExamples is not serializable", e);
    }
  }

  private static void rejectSecrets(String field, String text) {
    if (DraftSecretScan.containsLiteralSecret(text)) {
      throw new IllegalArgumentException(field + " contains a secret-looking value");
    }
  }

  private static String currentActor() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null) {
      return "admin";
    }
    String name = auth.getName();
    return StringUtils.hasText(name) ? name : "admin";
  }

  private static String readPlatformPrompt() {
    try {
      return new ClassPathResource("draftassist/platform-system-prompt.txt")
          .getContentAsString(StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException("Missing draftassist/platform-system-prompt.txt", e);
    }
  }
}
