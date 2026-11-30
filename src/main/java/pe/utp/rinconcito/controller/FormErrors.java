package pe.utp.rinconcito.controller;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

/** Mensajes controlados: nunca devuelve SQL ni detalles de infraestructura al navegador. */
@ControllerAdvice
public class FormErrors {
  @ExceptionHandler({
    IllegalArgumentException.class,
    ArithmeticException.class,
    java.time.format.DateTimeParseException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public String invalid(Exception error, Model model) {
    model.addAttribute("message", error.getMessage());
    return "operation-error";
  }

  @ExceptionHandler(DataAccessException.class)
  public String data(
      DataAccessException error,
      Model model,
      jakarta.servlet.http.HttpServletRequest request,
      jakarta.servlet.http.HttpServletResponse response) {
    String reference = java.util.UUID.randomUUID().toString().substring(0, 8);
    pe.utp.rinconcito.config.DatabaseDiagnostics.log(
        "Referencia " + reference + " " + request.getMethod() + " " + request.getRequestURI(),
        error);
    response.setStatus(
        error instanceof org.springframework.dao.DataIntegrityViolationException ? 409 : 500);
    model.addAttribute(
        "message",
        "No se pudo completar la operación. Contacta al administrador e indica la referencia "
            + reference
            + ".");
    return "operation-error";
  }
}
