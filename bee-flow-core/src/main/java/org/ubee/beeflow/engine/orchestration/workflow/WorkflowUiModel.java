package org.ubee.beeflow.engine.orchestration.workflow;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;

/** Structured authoring model that compiles to LiteFlow EL. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkflowUiModel(List<Stage> stages) {

  public WorkflowUiModel {
    stages = stages == null ? List.of() : List.copyOf(stages);
  }

  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type", visible = true)
  @JsonSubTypes({
    @JsonSubTypes.Type(value = TaskGroupStage.class, name = "serial"),
    @JsonSubTypes.Type(value = TaskGroupStage.class, name = "parallel"),
    @JsonSubTypes.Type(value = MatrixStage.class, name = "matrix")
  })
  public sealed interface Stage permits TaskGroupStage, MatrixStage {
    String type();
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record TaskGroupStage(String type, List<TaskRef> tasks) implements Stage {
    public TaskGroupStage {
      type = type == null ? "serial" : type;
      tasks = tasks == null ? List.of() : List.copyOf(tasks);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record TaskRef(String nodeId, String type, String scoreOutputPath) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record MatrixStage(List<MatrixRow> rows) implements Stage {
    public MatrixStage {
      rows = rows == null ? List.of() : List.copyOf(rows);
    }

    @Override
    public String type() {
      return "matrix";
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record MatrixRow(
      String path, String op, Object value, @JsonProperty("goto") String gotoNode) {}
}
