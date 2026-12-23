package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

public class DraftProposeService {

  private static final String LLM_REFINE_FAILED_WARNING = "LLM refine failed; using deterministic draft";
  private static final String NOOP_BACKEND_ID = "noop";

  private final OpenApiDocumentParser parser;
  private final DraftAssembler assembler;
  private final PromptStackBuilder promptStackBuilder;
  private final DraftBundleValidator validator;
  private final InferenceBackend inferenceBackend;
  private final boolean llmEnabled;
  private final String llmModel;
  private final String platformSystemPrompt;
  private final String draftBundleJsonSchema;
  private final Supplier<DraftAssistPrefs> prefsSupplier;
  private final ObjectMapper objectMapper;

  public DraftProposeService(
      OpenApiDocumentParser parser,
      DraftAssembler assembler,
      PromptStackBuilder promptStackBuilder,
      DraftBundleValidator validator,
      InferenceBackend inferenceBackend,
      boolean llmEnabled,
      String llmModel,
      String platformSystemPrompt,
      String draftBundleJsonSchema,
      Supplier<DraftAssistPrefs> prefsSupplier) {
    this.parser = Objects.requireNonNull(parser, "parser");
    this.assembler = Objects.requireNonNull(assembler, "assembler");
    this.promptStackBuilder = Objects.requireNonNull(promptStackBuilder, "promptStackBuilder");
    this.validator = Objects.requireNonNull(validator, "validator");
    this.inferenceBackend = Objects.requireNonNull(inferenceBackend, "inferenceBackend");
    this.llmEnabled = llmEnabled;
    this.llmModel = llmModel;
    this.platformSystemPrompt = platformSystemPrompt;
    this.draftBundleJsonSchema = draftBundleJsonSchema;
    this.prefsSupplier = Objects.requireNonNull(prefsSupplier, "prefsSupplier");
    this.objectMapper = new ObjectMapper();
  }

  public DraftBundle propose(
      String openApiJson,
      String method,
      String path,
      List<String> imfPaths,
      String operatorNotes)
      throws OpenApiParseException {
    OperationExtract extract = parser.extract(openApiJson, method, path);
    DraftAssistPrefs prefs = loadPrefs();
    List<String> catalogPaths = imfPaths == null ? List.of() : List.copyOf(imfPaths);

    DraftBundle assembled = assembler.assemble(extract, prefs, catalogPaths);
    DraftBundleValidator.Result assemblerResult = validator.validate(assembled);
    if (!assemblerResult.ok()) {
      throw new IllegalStateException(
          "Assembler produced an invalid draft bundle: " + assemblerResult.errors());
    }

    if (!llmEnabled || NOOP_BACKEND_ID.equals(inferenceBackend.id())) {
      return assembled;
    }

    return refineOrFallback(assembled, prefs, extract, catalogPaths, operatorNotes);
  }

  private DraftAssistPrefs loadPrefs() {
    DraftAssistPrefs prefs = prefsSupplier.get();
    return prefs == null ? DraftAssistPrefs.defaults() : prefs;
  }

  private DraftBundle refineOrFallback(
      DraftBundle assembled,
      DraftAssistPrefs prefs,
      OperationExtract extract,
      List<String> catalogPaths,
      String operatorNotes) {
    try {
      PromptStackBuilder.PromptMessages prompts =
          promptStackBuilder.build(
              platformSystemPrompt, prefs, extract, catalogPaths, operatorNotes);
      Optional<String> raw =
          inferenceBackend.completeJson(prompts.system(), prompts.user(), draftBundleJsonSchema);
      if (raw.isEmpty() || raw.get() == null || raw.get().isBlank()) {
        return fallback(assembled);
      }

      DraftBundle refined = objectMapper.readValue(raw.get(), DraftBundle.class);
      if (!validator.validate(refined).ok()
          || !DraftBundle.SCHEMA_VERSION.equals(refined.schemaVersion())) {
        return fallback(assembled);
      }

      return withWarningsAndLlm(
          refined,
          unionWarnings(assembled.warnings(), refined.warnings()),
          new DraftBundle.Llm(true, llmModel, inferenceBackend.id()));
    } catch (InferenceException | JsonProcessingException e) {
      return fallback(assembled);
    }
  }

  private static DraftBundle fallback(DraftBundle assembled) {
    List<String> warnings = new ArrayList<>(assembled.warnings());
    warnings.add(LLM_REFINE_FAILED_WARNING);
    return withWarningsAndLlm(assembled, warnings, assembled.llm());
  }

  private static List<String> unionWarnings(List<String> assembler, List<String> refined) {
    LinkedHashSet<String> union = new LinkedHashSet<>();
    if (assembler != null) {
      union.addAll(assembler);
    }
    if (refined != null) {
      union.addAll(refined);
    }
    return List.copyOf(union);
  }

  private static DraftBundle withWarningsAndLlm(
      DraftBundle bundle, List<String> warnings, DraftBundle.Llm llm) {
    return new DraftBundle(
        bundle.schemaVersion(),
        warnings,
        bundle.suggestedNodeId(),
        bundle.route(),
        bundle.credential(),
        bundle.toMapping(),
        bundle.fromMapping(),
        bundle.validation(),
        llm);
  }
}
