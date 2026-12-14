package org.ubee.beeflow.engine.security;

import java.util.function.Supplier;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Requires JWT scope {@code workflow:{workflowId}:execute} for execute endpoints.
 *
 * <p>Spring maps space-separated {@code scope}/{@code scp} claims to {@code SCOPE_*} authorities;
 * this manager accepts either the {@code SCOPE_} authority or a raw scope claim value.
 */
@Component
public class WorkflowRbacAuthorizationManager
    implements AuthorizationManager<RequestAuthorizationContext> {

  @Override
  public AuthorizationDecision check(
      Supplier<Authentication> authentication, RequestAuthorizationContext context) {
    Authentication auth = authentication.get();
    if (auth == null || !auth.isAuthenticated()) {
      return new AuthorizationDecision(false);
    }

    String workflowId = context.getVariables().get("workflowId");
    if (workflowId == null || workflowId.isBlank()) {
      return new AuthorizationDecision(false);
    }

    String requiredScope = "workflow:" + workflowId + ":execute";
    String requiredAuthority = "SCOPE_" + requiredScope;

    boolean granted =
        auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals(requiredAuthority) || a.equals(requiredScope))
            || hasScopeClaim(auth, requiredScope);

    return new AuthorizationDecision(granted);
  }

  private static boolean hasScopeClaim(Authentication auth, String requiredScope) {
    if (!(auth instanceof JwtAuthenticationToken jwtAuth)) {
      return false;
    }
    Jwt jwt = jwtAuth.getToken();
    String scope = jwt.getClaimAsString("scope");
    if (scope == null) {
      Object scp = jwt.getClaim("scp");
      if (scp instanceof String s) {
        scope = s;
      } else if (scp instanceof Iterable<?> values) {
        for (Object v : values) {
          if (requiredScope.equals(String.valueOf(v))) {
            return true;
          }
        }
        return false;
      }
    }
    if (scope == null) {
      return false;
    }
    for (String part : scope.split("\\s+")) {
      if (requiredScope.equals(part)) {
        return true;
      }
    }
    return false;
  }
}
