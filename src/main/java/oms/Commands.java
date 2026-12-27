package oms;

import static oms.Db.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.function.LongSupplier;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Commands {

  private static final com.fasterxml.jackson.databind.ObjectMapper canonical =
    new com.fasterxml.jackson.databind.ObjectMapper().enable(
      com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS
    );
  final Db db;
  final Orders orders;

  Commands(Db db, Orders orders) {
    this.db = db;
    this.orders = orders;
  }

  long once(User user, String key, Object payload, LongSupplier command) {
    check(
      key.matches("[A-Za-z0-9_-]{8,100}"),
      "Use an 8-100 character idempotency key"
    );
    String fp;
    try {
      fp = hash(
        payload.getClass().getName() +
          ":" +
          canonical.writeValueAsString(payload)
      );
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalArgumentException("Cannot serialize command", e);
    }
    if (
      db.run(
        "insert into commands(actor,token,fingerprint) values(?,?,?) on conflict do nothing",
        user.id(),
        key,
        fp
      ) == 0
    ) {
      var previous = db.one(
        "select * from commands where actor=? and token=?",
        user.id(),
        key
      );
      check(
        fp.equals(previous.get("fingerprint")),
        "Key already used for another request"
      );
      return num(previous, "result");
    }
    long result = command.getAsLong();
    db.run(
      "update commands set result=? where actor=? and token=?",
      result,
      user.id(),
      key
    );
    return result;
  }

  @PostMapping("/orders")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public long place(
    @AuthenticationPrincipal User u,
    @RequestHeader("Idempotency-Key") String key,
    @Valid @RequestBody Orders.Basket basket
  ) {
    return once(u, key, basket, () -> orders.place(u, basket));
  }

  @PostMapping("/orders/{id}/actions")
  @Transactional
  public long action(
    @AuthenticationPrincipal User u,
    @RequestHeader("Idempotency-Key") String key,
    @PathVariable long id,
    @Valid @RequestBody Orders.Change change
  ) {
    return once(u, key, List.of(id, change), () -> {
      orders.handle(u, id, change);
      return id;
    });
  }

  record Product(
    @NotBlank @Pattern(regexp = "[A-Z0-9-]{1,32}") String sku,
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Size(max = 50) String category,
    @Positive @Max(100000000) long price,
    @NotNull Boolean active
  ) {}

  @PutMapping("/products")
  @Transactional
  public void product(
    @AuthenticationPrincipal User u,
    @Valid @RequestBody Product p
  ) {
    allow(u.admin());
    db.run(
      """
      insert into products values(?,?,?,?,?) on conflict(sku) do update set
      name=excluded.name,category=excluded.category,price=excluded.price,active=excluded.active
      """,
      p.sku,
      p.name,
      p.category,
      p.price,
      p.active
    );
    db.run("insert into prices(sku,price) values(?,?)", p.sku, p.price);
    db.log(
      u.id(),
      null,
      "PRODUCT " + p.sku + " · " + p.price + " active=" + p.active
    );
  }

  record Site(
    @NotBlank @Pattern(regexp = "[A-Z0-9-]{1,32}") String code,
    @NotBlank @Size(max = 100) String name
  ) {}

  @PostMapping("/warehouses")
  @Transactional
  public void site(
    @AuthenticationPrincipal User u,
    @Valid @RequestBody Site s
  ) {
    allow(u.admin());
    db.run("insert into warehouses values(?,?)", s.code, s.name);
    db.log(u.id(), null, "OPEN " + s.code);
  }

  record Adjustment(
    @NotBlank @Size(max = 32) String sku,
    @NotBlank @Size(max = 32) String warehouse,
    @Min(-1000000) @Max(1000000) int units,
    @NotBlank @Size(max = 160) String reason
  ) {}

  @PostMapping("/stock")
  @Transactional
  public long stock(
    @AuthenticationPrincipal User u,
    @RequestHeader("Idempotency-Key") String key,
    @Valid @RequestBody Adjustment a
  ) {
    allow(u.staff());
    check(a.units != 0, "Use a non-zero adjustment");
    return once(u, key, a, () -> {
      db.run(
        "insert into stock(sku,warehouse) values(?,?) on conflict do nothing",
        a.sku,
        a.warehouse
      );
      orders.inventory.move(
        u.id(),
        null,
        a.sku,
        a.warehouse,
        a.units,
        0,
        a.reason
      );
      db.log(
        u.id(),
        null,
        "ADJUST " + a.sku + " " + a.warehouse + " " + a.units
      );
      return a.units;
    });
  }

  record Access(
    @NotNull @Pattern(regexp = "CUSTOMER|OPS|ADMIN") String role,
    @NotNull Boolean active
  ) {}

  @PutMapping("/accounts/{id}")
  @Transactional
  public void access(
    @AuthenticationPrincipal User u,
    @PathVariable long id,
    @Valid @RequestBody Access a
  ) {
    allow(u.admin() && id != u.id());
    check(
      db.run(
        "update accounts set role=?,active=? where id=?",
        a.role,
        a.active,
        id
      ) == 1,
      "Unknown user"
    );
    db.run("delete from sessions where account=?", id);
    db.log(
      u.id(),
      null,
      "ACCOUNT #" + id + " " + a.role + " active=" + a.active
    );
  }

  record Address(@NotBlank @Size(max = 250) String address) {}

  @PostMapping("/addresses")
  @Transactional
  public long save(
    @AuthenticationPrincipal User u,
    @Valid @RequestBody Address a
  ) {
    db.log(u.id(), null, "SAVE ADDRESS");
    return db.id(
      "insert into addresses(customer,address) values(?,?) returning id",
      u.id(),
      a.address
    );
  }

  @DeleteMapping("/addresses/{id}")
  @Transactional
  public void remove(@AuthenticationPrincipal User u, @PathVariable long id) {
    allow(
      db.run("delete from addresses where id=? and customer=?", id, u.id()) == 1
    );
    db.log(u.id(), null, "REMOVE ADDRESS");
  }
}
