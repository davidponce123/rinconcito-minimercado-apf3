package pe.utp.rinconcito.config;

import java.sql.SQLException;
import org.slf4j.LoggerFactory;

/** Diagnóstico SQL sin parámetros, contraseñas ni el DETAIL con valores de registros. */
public final class DatabaseDiagnostics {
  private DatabaseDiagnostics() {}

  public static void log(String operation, Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
    String state = cause instanceof SQLException sql ? sql.getSQLState() : "sin SQLState";
    String message = String.valueOf(cause.getMessage()).split("[\\r\\n]", 2)[0];
    LoggerFactory.getLogger(DatabaseDiagnostics.class)
        .error(
            "{}: {} SQLState={} causa={}",
            operation,
            error.getClass().getSimpleName(),
            state,
            message);
  }
}
