package oms;

import static oms.Db.*;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Component
class Db {

  final JdbcTemplate sql;

  Db(JdbcTemplate sql) {
    this.sql = sql;
  }

  List<Map<String, Object>> rows(String q, Object... args) {
    return sql.queryForList(q, args);
  }

  Map<String, Object> one(String q, Object... args) {
    var result = rows(q, args);
    if (result.isEmpty()) throw new ResponseStatusException(
      HttpStatus.NOT_FOUND,
      "Record unavailable"
    );
    return result.getFirst();
  }

  long id(String q, Object... args) {
    return sql.queryForObject(q, Long.class, args);
  }

  int run(String q, Object... args) {
    return sql.update(q, args);
  }

  static long num(Map<String, Object> m, String k) {
    return ((Number) m.get(k)).longValue();
  }

  static void check(boolean ok, String message) {
    if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT, message);
  }

  static void allow(boolean ok) {
    if (!ok) throw new ResponseStatusException(
      HttpStatus.FORBIDDEN,
      "Access denied"
    );
  }

  static String hash(String input) {
    try {
      return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(
          input.getBytes(StandardCharsets.UTF_8)
        )
      );
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String trace() {
    return Optional.ofNullable(MDC.get("correlation")).orElse("system");
  }

  void log(Long actor, Long oid, String action) {
    run(
      "insert into audit(actor,oid,action,correlation) values(?,?,?,?)",
      actor,
      oid,
      action,
      trace()
    );
  }

  record User(long id, String role) {
    boolean admin() {
      return role.equals("ADMIN");
    }

    boolean staff() {
      return !role.equals("CUSTOMER");
    }

    void owner(long customer) {
      allow(staff() || id == customer);
    }
  }
}
