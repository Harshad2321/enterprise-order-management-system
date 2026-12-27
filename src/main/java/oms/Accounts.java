package oms;

import static oms.Db.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class Accounts {

  final Db db;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);
  final String dummy = encoder.encode(UUID.randomUUID().toString());

  Accounts(Db db) {
    this.db = db;
  }

  record Signup(
    @NotBlank @Size(max = 80) String name,
    @NotBlank @Email @Size(max = 160) String email,
    @NotBlank @Size(min = 12, max = 72) String password
  ) {}

  record Login(
    @NotBlank @Email @Size(max = 160) String email,
    @NotBlank @Size(max = 72) String password
  ) {}

  @PostMapping("/register")
  @Transactional
  @ResponseStatus(HttpStatus.CREATED)
  public long register(@Valid @RequestBody Signup s) {
    check(
      s.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
      "Password exceeds 72 bytes"
    );
    long id = db.id(
      "insert into accounts(name,email,password,role) values(?,?,?,'CUSTOMER') returning id",
      s.name,
      s.email.toLowerCase(Locale.ROOT),
      encoder.encode(s.password)
    );
    db.log(id, null, "REGISTER");
    return id;
  }

  @PostMapping("/login")
  @Transactional
  public Object login(@Valid @RequestBody Login l) {
    var users = db.rows(
      "select id,password,role,name from accounts where email=? and active for share",
      l.email.toLowerCase(Locale.ROOT)
    );
    if (
      l.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length >
        72 ||
      !encoder.matches(
        l.password,
        users.isEmpty() ? dummy : (String) users.getFirst().get("password")
      ) ||
      users.isEmpty()
    ) throw new ResponseStatusException(
      HttpStatus.UNAUTHORIZED,
      "Invalid credentials"
    );
    var u = users.getFirst();
    u.remove("password");
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    String token = HexFormat.of().formatHex(bytes);
    db.run(
      "insert into sessions values(?,?,now()+interval '8 hours')",
      hash(token),
      u.get("id")
    );
    db.log(num(u, "id"), null, "LOGIN");
    u.put("token", token);
    return u;
  }

  @PostMapping("/logout")
  public void logout(Authentication auth) {
    db.run("delete from sessions where digest=?", auth.getCredentials());
  }

  @GetMapping("/me")
  Object me(@AuthenticationPrincipal User user) {
    return db.one(
      "select id,name,email,role from accounts where id=?",
      user.id()
    );
  }
}

@RestControllerAdvice
class Errors {

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> business(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(
      Map.of("message", e.getReason(), "correlation", trace())
    );
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  Object invalid() {
    return Map.of(
      "message",
      "Duplicate record or invariant violation",
      "correlation",
      trace()
    );
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
    org.springframework.web.bind.MissingRequestHeaderException.class,
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Object bad() {
    return Map.of(
      "message",
      "Check required fields, formats and limits",
      "correlation",
      trace()
    );
  }
}
