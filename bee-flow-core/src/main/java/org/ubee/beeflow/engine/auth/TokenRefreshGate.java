package org.ubee.beeflow.engine.auth;

import java.util.concurrent.Callable;

/** Per-key single-flight gate for token mint/refresh. */
public interface TokenRefreshGate {

  <T> T runSingleFlight(String key, Callable<T> action) throws Exception;
}
