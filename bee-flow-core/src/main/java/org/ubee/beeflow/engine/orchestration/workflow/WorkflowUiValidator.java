package org.ubee.beeflow.engine.orchestration.workflow;

import org.ubee.beeflow.engine.imf.ImfFieldDescriptor;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;
import org.ubee.beeflow.engine.orchestration.ImfRuleExpression;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.MatrixRow;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.MatrixStage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.Stage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.TaskGroupStage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.TaskRef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Validates a {@link WorkflowUiModel} before compile/publish. */
public class WorkflowUiValidator {

  private static final Set<String> ORDERING_OPS = Set.of("gt", "gte", "lt", "lte");

  public List<String> validate(WorkflowUiModel model) {
    return validate(model, ImfSchemaCatalog.empty());
  }

  public List<String> validate(WorkflowUiModel model, ImfSchemaCatalog catalog) {
    List<String> errors = new ArrayList<>();
    if (model == null || model.stages().isEmpty()) {
      errors.add("ui_model stages must not be empty");
      return errors;
    }
    ImfSchemaCatalog effectiveCatalog = catalog == null ? ImfSchemaCatalog.empty() : catalog;
    for (int i = 0; i < model.stages().size(); i++) {
      Stage stage = model.stages().get(i);
      if (stage instanceof TaskGroupStage group) {
        validateTaskGroup(group, i, errors);
      } else if (stage instanceof MatrixStage matrix) {
        validateMatrix(matrix, i, effectiveCatalog, errors);
      } else {
        errors.add("stage[" + i + "]: unknown type");
      }
    }
    return errors;
  }

  private void validateTaskGroup(TaskGroupStage group, int index, List<String> errors) {
    if (group.tasks().isEmpty()) {
      errors.add("stage[" + index + "]: task group has no tasks");
      return;
    }
    for (TaskRef task : group.tasks()) {
      if (!hasText(task.nodeId())) {
        errors.add("stage[" + index + "]: task missing nodeId");
      } else if (!WorkflowElCompiler.NODE_ID_PATTERN.matcher(task.nodeId()).matches()) {
        errors.add("stage[" + index + "]: invalid nodeId '" + task.nodeId() + "'");
      }
    }
    if ("parallel".equalsIgnoreCase(group.type())) {
      Set<String> seen = new HashSet<>();
      for (TaskRef task : group.tasks()) {
        String path = task.scoreOutputPath();
        if (!hasText(path)) {
          continue;
        }
        if (!seen.add(path)) {
          errors.add(
              "stage[" + index + "]: duplicate scoreOutputPath in parallel group: " + path);
        }
      }
    }
  }

  private void validateMatrix(
      MatrixStage matrix, int index, ImfSchemaCatalog catalog, List<String> errors) {
    if (matrix.rows().isEmpty()) {
      errors.add("stage[" + index + "]: matrix has no rows");
      return;
    }
    int defaultCount = 0;
    for (int r = 0; r < matrix.rows().size(); r++) {
      MatrixRow row = matrix.rows().get(r);
      if (!hasText(row.gotoNode())) {
        errors.add("stage[" + index + "] row[" + r + "]: missing goto");
      } else if (!WorkflowElCompiler.NODE_ID_PATTERN.matcher(row.gotoNode()).matches()) {
        errors.add(
            "stage[" + index + "] row[" + r + "]: invalid goto '" + row.gotoNode() + "'");
      }
      if (row.op() != null && "default".equalsIgnoreCase(row.op())) {
        defaultCount++;
        if (defaultCount > 1) {
          errors.add("stage[" + index + "] row[" + r + "]: duplicate default row");
        }
        continue;
      }
      try {
        String expr = WorkflowElCompiler.toExpr(row);
        ImfRuleExpression.parse(expr);
      } catch (RuntimeException ex) {
        errors.add(
            "stage[" + index + "] row[" + r + "]: invalid expression: " + ex.getMessage());
      }
      if (!catalog.isEmpty() && hasText(row.path()) && hasText(row.op())) {
        String opLower = row.op().trim().toLowerCase(Locale.ROOT);
        if (ORDERING_OPS.contains(opLower)) {
          Optional<ImfFieldDescriptor> field = catalog.find(row.path().trim());
          if (field.isPresent() && !field.get().isNumeric()) {
            errors.add(
                "stage["
                    + index
                    + "] row["
                    + r
                    + "]: operator '"
                    + row.op()
                    + "' requires a numeric field, but '"
                    + row.path()
                    + "' has type '"
                    + field.get().type()
                    + "'");
          }
        }
      }
    }
    if (defaultCount == 0) {
      errors.add("stage[" + index + "]: matrix requires a default row");
    }
  }

  private static boolean hasText(String s) {
    return s != null && !s.isBlank();
  }
}
