package pe.utp.rinconcito.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {
  @Test
  void hashIsSaltedAndVerifiesOnlyTheCorrectPassword() {
    var hasher = new PasswordHasher();
    String first = hasher.encode("UnaClaveDePrueba12");
    assertNotEquals(first, hasher.encode("UnaClaveDePrueba12"));
    assertTrue(hasher.matches("UnaClaveDePrueba12", first));
    assertFalse(hasher.matches("Incorrecta", first));
    assertFalse(hasher.matches("UnaClaveDePrueba12", "invalid"));
  }

  @Test
  void refusesSilentTruncationOfNewPasswords() {
    assertThrows(IllegalArgumentException.class, () -> new PasswordHasher().encode("ñ".repeat(37)));
  }
}
