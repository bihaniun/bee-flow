package org.ubee.beeflow.engine.orchestration.workflow;

import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.MatrixRow;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.MatrixStage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.Stage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.TaskGroupStage;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel.TaskRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Compiles a {@link WorkflowUiModel} into a LiteFlow EL chain string. */
public class WorkflowElCompiler {

  /** Strict identifier pattern for LiteFlow node IDs to prevent EL injection. */
  public static final Pattern NODE_ID_PATTERN = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

  public String compile(WorkflowUiModel model) {
    if (model == null || model.stages().isEmpty()) {
      throw new IllegalArgumentException("ui_model stages must not be empty");
    }
    List<String> parts = new ArrayList<>();
    for (Stage stage : model.stages()) {
      parts.add(compileStage(stage));
    }
    if (parts.size() == 1 && parts.get(0).startsWith("THEN(")) {
      return parts.get(0);
    }
    return "THEN(" + String.join(", ", parts) + ")";
  }

  private String compileStage(Stage stage) {
    if (stage instanceof TaskGroupStage group) {
      return compileTaskGroup(group);
    }
    if (stage instanceof MatrixStage matrix) {
      return compileMatrix(matrix.rows());
    }
    throw new IllegalArgumentException("Unknown stage type: " + stage);
  }

  private String compileTaskGroup(TaskGroupStage group) {
    List<String> ids = new ArrayList<>();
    for (TaskRef task : group.tasks()) {
      String id = task.nodeId();
      if (id == null || id.isBlank()) {
        continue;
      }
      requireValidNodeId(id, "nodeId");
      ids.add(id);
    }
    if (ids.isEmpty()) {
      throw new IllegalArgumentException("task group has no nodeIds");
    }
    if ("parallel".equalsIgnoreCase(group.type())) {
      return "WHEN(" + String.join(", ", ids) + ")";
    }
    if (ids.size() == 1) {
      return ids.get(0);
    }
    return "THEN(" + String.join(", ", ids) + ")";
  }

  private String compileMatrix(List<MatrixRow> rows) {
    MatrixRow defaultRow = null;
    List<MatrixRow> predicates = new ArrayList<>();
    for (MatrixRow row : rows) {
      if (row.op() != null && "default".equalsIgnoreCase(row.op())) {
        if (defaultRow != null) {
          throw new IllegalArgumentException("matrix must have at most one default row");
        }
        defaultRow = row;
      } else {
        predicates.add(row);
      }
    }
    if (defaultRow == null || defaultRow.gotoNode() == null || defaultRow.gotoNode().isBlank()) {
      throw new IllegalArgumentException("matrix requires a default row with goto");
    }
    requireValidNodeId(defaultRow.gotoNode(), "goto");
    String expr = defaultRow.gotoNode();
    for (int i = predicates.size() - 1; i >= 0; i--) {
      MatrixRow row = predicates.get(i);
      requireValidNodeId(row.gotoNode(), "goto");
      expr =
          "IF(rule.data('"
              + escapeJson(toExpr(row))
              + "'), "
              + row.gotoNode()
              + ", "
              + expr
              + ")";
    }
    return expr;
  }

  static void requireValidNodeId(String id, String field) {
    if (id == null || !NODE_ID_PATTERN.matcher(id).matches()) {
      throw new IllegalArgumentException(
          "Invalid " + field + " '" + id + "': must match " + NODE_ID_PATTERN.pattern());
    }
  }

  static String toExpr(MatrixRow row) {
    String op = mapOp(row.op());
    String literal = formatLiteral(row.value());
    return row.path() + " " + op + " " + literal;
  }

  private static String mapOp(String op) {
    if (op == null) {
      throw new IllegalArgumentException("matrix row op required");
    }
    return switch (op.toLowerCase(Locale.ROOT)) {
      case "gte", ">=" -> ">=";
      case "gt", ">" -> ">";
      case "lte", "<=" -> "<=";
      case "lt", "<" -> "<";
      case "eq", "==" -> "==";
      case "ne", "!=" -> "!=";
      default -> throw new IllegalArgumentException("unsupported matrix op: " + op);
    };
  }

  private static String formatLiteral(Object value) {
    if (value == null) {
      return "null";
    }
    if (value instanceof Boolean || value instanceof Number) {
      return value.toString();
    }
    String s = value.toString();
    if ("true".equals(s) || "false".equals(s) || "null".equals(s)) {
      return s;
    }
    if (s.matches("-?\\d+(?:\\.\\d+)?")) {
      return s;
    }
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  /**
   * Escapes {@code expr} for embedding inside a single-quoted JSON string in LiteFlow EL
   * ({@code rule.data('{"expr":"..."}')}). Single quotes are Unicode-escaped ({@code \u0027}) so
   * they never terminate the outer LiteFlow single-quoted string literal.
   */
  private static String escapeJson(String expr) {
    String escaped =
        expr.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("'", "\\u0027");
    return "{\"expr\":\"" + escaped + "\"}";
  }
}
