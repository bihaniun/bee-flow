package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.draftassist.OpenApiParseException;
import org.ubee.beeflow.engine.draftassist.SsrfSafeUrlFetcher;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutionException;
import org.ubee.beeflow.engine.security.PayloadValidationException;
import org.ubee.beeflow.engine.security.SchemaConfigurationException;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * RFC 7807 {@link ProblemDetail} exception handler. Includes a {@code message} extension property
 * alongside {@code detail} for backwards compatibility with existing JSON clients.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ProblemDetail handleBeanValidation(MethodArgumentNotValidException ex) {
    String msg =
        ex.getBindingResult().getFieldErrors().stream()
            .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
            .collect(Collectors.joining("; "));
    if (msg.isBlank()) {
      msg = "Validation failed";
    }
    return problem(HttpStatus.BAD_REQUEST, "Validation Failed", msg);
  }

  @ExceptionHandler(PayloadValidationException.class)
  public ProblemDetail handlePayloadValidation(PayloadValidationException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Payload Validation Failed", ex.getMessage());
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid Request", ex.getMessage());
  }

  @ExceptionHandler(OpenApiParseException.class)
  public ProblemDetail handleOpenApiParse(OpenApiParseException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid OpenAPI", ex.getMessage());
  }

  @ExceptionHandler(SsrfSafeUrlFetcher.FetchException.class)
  public ProblemDetail handleFetch(SsrfSafeUrlFetcher.FetchException ex) {
    return problem(HttpStatus.BAD_REQUEST, "OpenAPI Fetch Failed", ex.getMessage());
  }

  @ExceptionHandler(WorkflowNotFoundException.class)
  public ProblemDetail handleNotFound(WorkflowNotFoundException ex) {
    return problem(HttpStatus.NOT_FOUND, "Workflow Not Found", ex.getMessage());
  }

  @ExceptionHandler(SchemaConfigurationException.class)
  public ProblemDetail handleSchemaConfig(SchemaConfigurationException ex) {
    log.error("Workflow JSON Schema configuration error", ex);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Schema Configuration Error",
        "Workflow schema configuration error");
  }

  @ExceptionHandler(RejectedExecutionException.class)
  public ProblemDetail handleRejected(RejectedExecutionException ex) {
    log.warn("Workflow executor pool saturated: {}", ex.getMessage());
    return problem(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Service Saturated",
        "Workflow executor saturated, please retry");
  }

  @ExceptionHandler(WorkflowExecutionException.class)
  public ProblemDetail handleExecution(WorkflowExecutionException ex) {
    log.error("Workflow execution failed for chain '{}'", ex.getChainId(), ex);
    return problem(HttpStatus.BAD_GATEWAY, "Workflow Execution Failed", "Workflow execution failed");
  }

  private static ProblemDetail problem(HttpStatus status, String title, String detail) {
    ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
    pd.setTitle(title);
    pd.setProperty("message", detail);
    return pd;
  }
}
