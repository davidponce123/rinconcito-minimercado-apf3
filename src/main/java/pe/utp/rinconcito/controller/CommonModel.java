package pe.utp.rinconcito.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.domain.SessionUser;

@ControllerAdvice(annotations = Controller.class)
public class CommonModel {
  @ModelAttribute("isAdmin")
  public boolean isAdmin(HttpServletRequest request) {
    return request.getUserPrincipal() instanceof SessionUser user && user.isAdmin();
  }

  @ModelAttribute("currentUser")
  public Object currentUser(HttpServletRequest request) {
    return request.getUserPrincipal();
  }

  @ModelAttribute("activePath")
  public String activePath(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }
}
