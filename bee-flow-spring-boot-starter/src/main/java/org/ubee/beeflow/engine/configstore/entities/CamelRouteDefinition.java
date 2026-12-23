package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "camel_route_definition")
public class CamelRouteDefinition {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "node_id", nullable = false, unique = true, length = 128)
  private String nodeId;

  @Column(name = "route_yaml", nullable = false, columnDefinition = "text")
  private String routeYaml;

  /** Non-secret outbound auth config JSON; non-null marks this node as an auth operation. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "auth_config", columnDefinition = "jsonb")
  private String authConfig;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected CamelRouteDefinition() {}

  public CamelRouteDefinition(String nodeId, String routeYaml) {
    this.nodeId = nodeId;
    this.routeYaml = routeYaml;
  }

  @PrePersist
  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
  }

  public Long getId() {
    return id;
  }

  public String getNodeId() {
    return nodeId;
  }

  public String getRouteYaml() {
    return routeYaml;
  }

  public void setRouteYaml(String routeYaml) {
    this.routeYaml = routeYaml;
  }

  public String getAuthConfig() {
    return authConfig;
  }

  public void setAuthConfig(String authConfig) {
    this.authConfig = authConfig;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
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
