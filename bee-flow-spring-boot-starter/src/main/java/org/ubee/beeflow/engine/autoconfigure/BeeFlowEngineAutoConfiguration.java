package org.ubee.beeflow.engine.autoconfigure;

import org.ubee.beeflow.engine.camel.auth.CredentialService;
import org.ubee.beeflow.engine.camel.transform.JavaBeanMappingEngine;
import org.ubee.beeflow.engine.camel.transform.JoltMappingEngine;
import org.ubee.beeflow.engine.configstore.JpaAuditSink;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowExecutionAuditRepository;
import org.ubee.beeflow.engine.draftassist.DraftAssembler;
import org.ubee.beeflow.engine.draftassist.DraftAssistSettingsService;
import org.ubee.beeflow.engine.draftassist.DraftBundleValidator;
import org.ubee.beeflow.engine.draftassist.DraftProposeService;
import org.ubee.beeflow.engine.draftassist.HttpInferenceBackend;
import org.ubee.beeflow.engine.draftassist.InferenceBackend;
import org.ubee.beeflow.engine.draftassist.NoopInferenceBackend;
import org.ubee.beeflow.engine.draftassist.OpenApiDocumentParser;
import org.ubee.beeflow.engine.draftassist.PromptStackBuilder;
import org.ubee.beeflow.engine.draftassist.SsrfSafeUrlFetcher;
import org.ubee.beeflow.engine.imf.ImfSliceReader;
import org.ubee.beeflow.engine.orchestration.CompositeRuleEvaluator;
import org.ubee.beeflow.engine.orchestration.ImfRuleExpression;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowElCompiler;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiValidator;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;
import org.ubee.beeflow.engine.spi.AuditSink;
import org.ubee.beeflow.engine.spi.ImfPredicate;
import org.ubee.beeflow.engine.spi.ImfTransformer;
import org.ubee.beeflow.engine.spi.MappingEngine;
import org.ubee.beeflow.engine.spi.RuleEvaluator;
import org.ubee.beeflow.engine.spi.SecretProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Spring Boot auto-configuration for BeeFlow Engine.
 *
 * <p>Registers default SPI implementations ({@link MappingEngine}, {@link RuleEvaluator}, {@link
 * AuditSink}) with {@link ConditionalOnMissingBean} so framework adopters can plug in custom
 * engines, secret providers, or audit sinks without forking.
 */
@AutoConfiguration
@EnableConfigurationProperties(DraftAssistProperties.class)
@ComponentScan(
    basePackages = {
      "org.ubee.beeflow.engine.camel",
      "org.ubee.beeflow.engine.configstore",
      "org.ubee.beeflow.engine.draftassist",
      "org.ubee.beeflow.engine.orchestration",
      "org.ubee.beeflow.engine.observability",
      "org.ubee.beeflow.engine.security"
    })
@EntityScan(
    basePackages = {
      "org.ubee.beeflow.engine.configstore.entities",
      "org.ubee.beeflow.engine.draftassist.entities"
    })
@EnableJpaRepositories(
    basePackages = {
      "org.ubee.beeflow.engine.configstore.repos",
      "org.ubee.beeflow.engine.draftassist.repos"
    })
public class BeeFlowEngineAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(SecretProvider.class)
  public CredentialService credentialService(
      ExternalCredentialRepository credentials, StringEncryptor encryptor) {
    return new CredentialService(credentials, encryptor);
  }

  @Bean
  @ConditionalOnMissingBean(name = "joltMappingEngine")
  public MappingEngine joltMappingEngine(ObjectMapper objectMapper) {
    return new JoltMappingEngine(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(name = "javaBeanMappingEngine")
  public JavaBeanMappingEngine javaBeanMappingEngine(
      ObjectMapper objectMapper, Map<String, ImfTransformer> transformers) {
    return new JavaBeanMappingEngine(objectMapper, transformers);
  }

  @Bean
  @ConditionalOnMissingBean(RuleEvaluator.class)
  public RuleEvaluator ruleEvaluator(Map<String, ImfPredicate> predicates) {
    return new CompositeRuleEvaluator(predicates, ImfRuleExpression.evaluator());
  }

  @Bean
  @ConditionalOnMissingBean(ImfSliceReader.class)
  public ImfSliceReader imfSliceReader(ObjectMapper objectMapper) {
    return new ImfSliceReader(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(AuditSink.class)
  @ConditionalOnProperty(name = "beeflow.audit.persist", havingValue = "true", matchIfMissing = true)
  public AuditSink jpaAuditSink(
      WorkflowExecutionAuditRepository auditRepository, ObjectMapper objectMapper) {
    return new JpaAuditSink(auditRepository, objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(AuditSink.class)
  public AuditSink noopAuditSink() {
    return AuditSink.noop();
  }

  @Bean
  @ConditionalOnMissingBean(JsonSchemaValidationService.class)
  public JsonSchemaValidationService jsonSchemaValidationService(ObjectMapper objectMapper) {
    return new JsonSchemaValidationService(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(WorkflowElCompiler.class)
  public WorkflowElCompiler workflowElCompiler() {
    return new WorkflowElCompiler();
  }

  @Bean
  @ConditionalOnMissingBean(WorkflowUiValidator.class)
  public WorkflowUiValidator workflowUiValidator() {
    return new WorkflowUiValidator();
  }

  @Bean
  @ConditionalOnMissingBean(OpenApiDocumentParser.class)
  public OpenApiDocumentParser openApiDocumentParser(ObjectMapper objectMapper) {
    return new OpenApiDocumentParser(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(DraftAssembler.class)
  public DraftAssembler draftAssembler(ObjectMapper objectMapper) {
    return new DraftAssembler(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(PromptStackBuilder.class)
  public PromptStackBuilder promptStackBuilder(ObjectMapper objectMapper) {
    return new PromptStackBuilder(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(DraftBundleValidator.class)
  public DraftBundleValidator draftBundleValidator(ObjectMapper objectMapper) {
    return new DraftBundleValidator(objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean(SsrfSafeUrlFetcher.class)
  public SsrfSafeUrlFetcher ssrfSafeUrlFetcher(DraftAssistProperties properties) {
    return new SsrfSafeUrlFetcher(properties.getFetchTimeout(), properties.getFetchMaxBodyBytes());
  }

  @Bean
  @ConditionalOnMissingBean(InferenceBackend.class)
  public InferenceBackend inferenceBackend(DraftAssistProperties properties) {
    DraftAssistProperties.Llm llm = properties.getLlm();
    if (llm.isEnabled()) {
      return new HttpInferenceBackend(llm.getBaseUrl(), llm.getModel(), llm.getTimeout());
    }
    return new NoopInferenceBackend();
  }

  @Bean
  @ConditionalOnMissingBean(DraftProposeService.class)
  public DraftProposeService draftProposeService(
      OpenApiDocumentParser parser,
      DraftAssembler assembler,
      PromptStackBuilder promptStackBuilder,
      DraftBundleValidator validator,
      InferenceBackend inferenceBackend,
      DraftAssistProperties properties,
      DraftAssistSettingsService settingsService) {
    return new DraftProposeService(
        parser,
        assembler,
        promptStackBuilder,
        validator,
        inferenceBackend,
        properties.getLlm().isEnabled(),
        properties.getLlm().getModel(),
        classpathText("draftassist/platform-system-prompt.txt"),
        classpathText("draftassist/draft-bundle-v1.schema.json"),
        settingsService::load);
  }

  private static String classpathText(String path) {
    try {
      return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException("Missing classpath resource: " + path, e);
    }
  }
}
