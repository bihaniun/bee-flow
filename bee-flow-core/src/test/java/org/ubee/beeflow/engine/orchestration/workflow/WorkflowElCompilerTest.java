package org.ubee.beeflow.engine.orchestration.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class WorkflowElCompilerTest {

  private final WorkflowElCompiler compiler = new WorkflowElCompiler();

  @Test
  void compilesParallelThenMatrixToWhenAndNestedIf() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "parallel",
                    List.of(
                        new WorkflowUiModel.TaskRef(
                            "task_fetchBureauApi", "integration", "enrichedData.scores.bureau"),
                        new WorkflowUiModel.TaskRef(
                            "task_fetchCustomerDb",
                            "integration",
                            "enrichedData.scores.customerFit"))),
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.bureau", "gte", 650, "task_coreBankingRest"),
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.scores.bureau", "gte", 500, "task_review"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "task_ftpRejectNotice")))));

    String el = compiler.compile(model);

    assertThat(el).contains("WHEN(task_fetchBureauApi, task_fetchCustomerDb)");
    assertThat(el).contains("IF(rule.data('{\"expr\":\"enrichedData.scores.bureau >= 650\"}')");
    assertThat(el).contains("task_coreBankingRest");
    assertThat(el).contains("task_ftpRejectNotice");
    assertThat(el).startsWith("THEN(");
  }

  @Test
  void compilesSerialSingleTask() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "serial",
                    List.of(
                        new WorkflowUiModel.TaskRef(
                            "task_hello", "integration", null)))));

    String el = compiler.compile(model);

    assertThat(el).isEqualTo("THEN(task_hello)");
  }

  @Test
  void rejectsElInjectionInNodeIdOrGoto() {
    WorkflowUiModel badNode =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.TaskGroupStage(
                    "serial",
                    List.of(new WorkflowUiModel.TaskRef("task_a), evil(", "integration", null)))));

    assertThatThrownBy(() -> compiler.compile(badNode))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Invalid nodeId");

    WorkflowUiModel badGoto =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(null, "default", null, "a;THEN(evil)")))));

    assertThatThrownBy(() -> compiler.compile(badGoto))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Invalid goto");
  }

  @Test
  void escapesSingleQuotesSafelyInsideLiteFlowDataLiteral() {
    WorkflowUiModel model =
        new WorkflowUiModel(
            List.of(
                new WorkflowUiModel.MatrixStage(
                    List.of(
                        new WorkflowUiModel.MatrixRow(
                            "enrichedData.customer.name", "eq", "O'Brien", "task_ok"),
                        new WorkflowUiModel.MatrixRow(null, "default", null, "task_fail")))));

    String el = compiler.compile(model);

    assertThat(el).contains("\\u0027");
    assertThat(el).doesNotContain("O'Brien");
  }
}
