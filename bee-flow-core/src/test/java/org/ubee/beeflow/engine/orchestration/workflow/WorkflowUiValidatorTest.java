package org.ubee.beeflow.engine.orchestration.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;

class WorkflowUiValidatorTest {

  private final WorkflowUiValidator validator = new WorkflowUiValidator();

  @Test
  void rejectsDuplicateScorePathsInParallelGroup() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "parallel",
                    List.of(
                        new WorkflowUiModel.TaskRef(
                            "a", "integration", "enrichedData.scores.x"),
                        new WorkflowUiModel.TaskRef(
                            "b", "integration", "enrichedData.scores.x"))),
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.x", "gte", 1, "a"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "b")))));

    List<String> errors = validator.validate(model);

    assertThat(errors).anyMatch(e -> e.toLowerCase().contains("duplicate"));
  }

  @Test
  void rejectsMatrixWithoutDefault() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "serial",
                    List.of(new WorkflowUiModel.TaskRef("a", "integration", null))),
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.x", "gte", 1, "a")))));

    List<String> errors = validator.validate(model);

    assertThat(errors).anyMatch(e -> e.toLowerCase().contains("default"));
  }

  @Test
  void rejectsBadExpressionPath() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow("notAPath", "gte", 1, "a"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "b")))));

    List<String> errors = validator.validate(model);

    assertThat(errors).isNotEmpty();
  }

  @Test
  void rejectsEmptyStages() {
    List<String> errors = validator.validate(new WorkflowUiModel(List.of()));

    assertThat(errors).anyMatch(e -> e.toLowerCase().contains("empty") || e.toLowerCase().contains("stage"));
  }

  @Test
  void acceptsValidModel() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "serial",
                    List.of(
                        new WorkflowUiModel.TaskRef(
                            "task_a", "integration", "enrichedData.scores.a"))),
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.a", "gte", 10, "task_b"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "task_c")))));

    assertThat(validator.validate(model)).isEmpty();
  }

  @Test
  void rejectsOrderingOperatorOnNonNumericSchemaField() {
    String schemaJson =
        """
        {
          "type": "object",
          "properties": {
            "enrichedData": {
              "type": "object",
              "properties": {
                "customer": {
                  "type": "object",
                  "properties": {
                    "name": { "type": "string" }
                  }
                },
                "scores": {
                  "type": "object",
                  "properties": {
                    "bureau": { "type": "integer" }
                  }
                }
              }
            }
          }
        }
        """;
    ImfSchemaCatalog catalog = ImfSchemaCatalog.fromSchemaJson(schemaJson, new ObjectMapper());

    WorkflowUiModel invalidModel =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.customer.name", "gte", 100, "task_a"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "task_b")))));

    List<String> errors = validator.validate(invalidModel, catalog);
    assertThat(errors).anyMatch(e -> e.contains("enrichedData.customer.name") && e.contains("string"));

    WorkflowUiModel validModel =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.bureau", "gte", 700, "task_a"),
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.customer.name", "eq", "Ada", "task_c"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "task_b")))));

    assertThat(validator.validate(validModel, catalog)).isEmpty();
  }
}
