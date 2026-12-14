package org.ubee.beeflow.engine.autoconfigure;

import org.ubee.beeflow.engine.camel.auth.CredentialService;
import org.ubee.beeflow.engine.camel.transform.JavaBeanMappingEngine;
import org.ubee.beeflow.engine.camel.transform.JoltMappingEngine;
import org.ubee.beeflow.engine.configstore.JpaAuditSink;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowExecutionAuditRepository;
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
import java.util.Map;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Spring Boot auto-configuration for BeeFlow Engine.
 *
 * <p>Registers default SPI implementations ({@link MappingEngine}, {@link RuleEvaluator}, {@link
 * AuditSink}) with {@link ConditionalOnMissingBean} so framework adopters can plug in custom
 * engines, secret providers, or audit sinks without forking.
 */
@AutoConfiguration
@ComponentScan(
    basePackages = {
      "org.ubee.beeflow.engine.camel",
      "org.ubee.beeflow.engine.configstore",
      "org.ubee.beeflow.engine.orchestration",
      "org.ubee.beeflow.engine.observability",
      "org.ubee.beeflow.engine.security"
    })
@EntityScan(basePackages = "org.ubee.beeflow.engine.configstore.entities")
@EnableJpaRepositories(basePackages = "org.ubee.beeflow.engine.configstore.repos")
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
}
