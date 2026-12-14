package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "mapping_definition")
public class MappingDefinition {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "mapping_id", nullable = false, unique = true, length = 128)
  private String mappingId;

  @Enumerated(EnumType.STRING)
  @Column(name = "direction", nullable = false, length = 8)
  private MappingDirection direction;

  @Column(name = "engine", nullable = false, length = 32)
  private String engine;

  @Column(name = "spec", nullable = false, columnDefinition = "text")
  private String spec;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected MappingDefinition() {}

  public MappingDefinition(
      String mappingId, MappingDirection direction, String engine, String spec) {
    this.mappingId = mappingId;
    this.direction = direction;
    this.engine = engine;
    this.spec = spec;
  }

  @PrePersist
  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
  }

  public Long getId() {
    return id;
  }

  public String getMappingId() {
    return mappingId;
  }

  public MappingDirection getDirection() {
    return direction;
  }

  public void setDirection(MappingDirection direction) {
    this.direction = direction;
  }

  public String getEngine() {
    return engine;
  }

  public void setEngine(String engine) {
    this.engine = engine;
  }

  public String getSpec() {
    return spec;
  }

  public void setSpec(String spec) {
    this.spec = spec;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
