package oms;

import static oms.Db.*;

import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;

@Service
class Orders {

  final Db db;
  final Inventory inventory;

  Orders(Db db, Inventory inventory) {
    this.db = db;
    this.inventory = inventory;
  }

  record Basket(
    @Positive long customer,
    @NotBlank @Size(max = 250) String address,
    @NotNull @Pattern(regexp = "STORE|WEB|PHONE") String channel,
    @NotEmpty
    @Size(max = 40)
    Map<
      @Pattern(regexp = "[A-Z0-9-]{1,32}") String,
      @NotNull @Min(1) @Max(1000) Integer
    > items
  ) {}

  long place(User user, Basket b) {
    user.owner(b.customer);
    allow(user.staff() || b.channel.equals("WEB"));
    check(
      db.id(
        "select count(*) from accounts where id=? and active",
        b.customer
      ) == 1,
      "Inactive account"
    );
    var picks = inventory.plan(b.items);
    long subtotal = 0,
      discount = 0,
      tax = 0;
    for (var p : picks) {
      subtotal += p.unit().price() * p.qty();
      discount += p.unit().discount() * p.qty();
      tax += p.unit().tax() * p.qty();
    }
    long id = db.id(
      "insert into orders(customer,address,channel,status,subtotal,discount,tax) values(?,?,?,'RESERVED',?,?,?) returning id",
      b.customer,
      b.address,
      b.channel,
      subtotal,
      discount,
      tax
    );
    for (var p : picks) {
      if (p.held()) inventory.recordMovement(
        user.id(),
        id,
        p.sku(),
        p.warehouse(),
        0,
        p.qty(),
        "HOLD"
      );
      else inventory.move(
        user.id(),
        id,
        p.sku(),
        p.warehouse(),
        0,
        p.qty(),
        "HOLD"
      );
      db.run(
        "insert into allocations(oid,sku,warehouse,title,price,net,qty) values(?,?,?,?,?,?,?)",
        id,
        p.sku(),
        p.warehouse(),
        p.title(),
        p.unit().price(),
        p.unit().net(),
        p.qty()
      );
    }
    db.log(user.id(), id, "RESERVED");
    return id;
  }

  Map<String, Object> lock(long id) {
    return db.one("select * from orders where id=? for update", id);
  }

  void state(Long actor, long id, String status) {
    db.run(
      "update orders set status=?,delivered=case when ?='DELIVERED' then now() else delivered end where id=?",
      status,
      status,
      id
    );
    db.log(actor, id, status);
  }

  void enqueue(String kind, long id, Long rid, long amount, String scenario) {
    db.run(
      "insert into outbox(oid,rid,amount,kind,scenario,correlation) values(?,?,?,?,?,?)",
      id,
      rid,
      amount,
      kind,
      scenario,
      trace()
    );
  }

  static void require(Map<String, Object> row, String... states) {
    check(
      Arrays.asList(states).contains(row.get("status")),
      "Invalid transition from " + row.get("status")
    );
  }

  void expire() {
    for (var o : db.rows(
      "select id from orders where status='RESERVED' and expires<=now() order by expires limit 1 for update skip locked"
    )) {
      long id = num(o, "id");
      inventory.release(null, id, "EXPIRED");
      state(null, id, "EXPIRED");
    }
  }

  enum Action {
    AMEND,
    CANCEL,
    PAY,
    SHIP,
    EXCEPTION,
    RESUME,
    DELIVER,
    REQUEST,
    APPROVE,
    REJECT,
    RECEIVE,
    REPLAY,
    RESOLVE,
  }

  record Change(
    @NotNull Action action,
    @Positive Long ref,
    @Min(1) @Max(1000) Integer qty,
    @Size(max = 250) String note,
    @Pattern(regexp = "SUCCESS|PENDING|FAIL|DECLINE|TIMEOUT") String scenario,
    @Pattern(regexp = "SCRAP|RESTOCK") String disposition
  ) {}

  void handle(User user, long id, Change c) {
    var o = lock(id);
    long actor = user.id();
    user.owner(num(o, "customer"));
    String mode = c.scenario == null ? "SUCCESS" : c.scenario;
    if (!user.staff()) allow(
      EnumSet.of(
        Action.AMEND,
        Action.CANCEL,
        Action.PAY,
        Action.REQUEST
      ).contains(c.action) && mode.equals("SUCCESS")
    );
    switch (c.action) {
      case AMEND -> {
        require(o, "RESERVED");
        check(c.note != null && !c.note.isBlank(), "Address required");
        db.run("update orders set address=? where id=?", c.note, id);
        db.log(actor, id, "ADDRESS UPDATED");
      }
      case CANCEL -> {
        require(o, "RESERVED", "PAID");
        inventory.release(actor, id, "CANCEL");
        if (o.get("status").equals("PAID")) {
          check(
            Set.of("SUCCESS", "TIMEOUT", "FAIL").contains(mode),
            "Invalid refund simulation"
          );
          enqueue("REFUND", id, null, num(o, "total"), mode);
          state(actor, id, "REFUNDING");
        } else state(actor, id, "CANCELLED");
      }
      case PAY -> {
        require(o, "RESERVED");
        check(
          db.id(
            "select count(*) from orders where id=? and expires>clock_timestamp()",
            id
          ) == 1,
          "Hold expired"
        );
        enqueue("CHARGE", id, null, num(o, "total"), mode);
        state(actor, id, "PENDING");
      }
      case SHIP, REQUEST -> {
        check(c.qty != null, "Quantity required");
        var a = db.one(
          "select * from allocations where id=? and oid=?",
          c.ref,
          id
        );
        if (c.action == Action.SHIP) {
          require(o, "PAID", "PARTIAL");
          check(
            num(a, "qty") - num(a, "shipped") >= c.qty,
            "Quantity exceeds remaining allocation"
          );
          inventory.move(
            actor,
            id,
            (String) a.get("sku"),
            (String) a.get("warehouse"),
            -c.qty,
            -c.qty,
            "SHIP"
          );
          db.run(
            "update allocations set shipped=shipped+? where id=?",
            c.qty,
            c.ref
          );
          String tracking = "MX-" + UUID.randomUUID();
          db.run(
            "insert into shipments(allocation,tracking,qty) values(?,?,?)",
            c.ref,
            tracking,
            c.qty
          );
          db.log(actor, id, "DISPATCH " + tracking + " × " + c.qty);
          state(
            actor,
            id,
            db.id(
              "select count(*) from allocations where oid=? and shipped<qty",
              id
            ) > 0
              ? "PARTIAL"
              : "SHIPPED"
          );
        } else {
          require(o, "DELIVERED");
          check(
            c.note != null && !c.note.isBlank() && c.note.length() <= 160,
            "Reason required (160 characters maximum)"
          );
          check(
            db.id(
              "select count(*) from orders where id=? and delivered>now()-interval '30 days'",
              id
            ) == 1,
            "Return window closed"
          );
          check(
            num(a, "claimed") + c.qty <= num(a, "qty"),
            "Quantity exceeds eligible units"
          );
          db.run(
            "update allocations set claimed=claimed+? where id=?",
            c.qty,
            c.ref
          );
          long rid = db.id(
            "insert into returns(allocation,qty,reason) values(?,?,?) returning id",
            c.ref,
            c.qty,
            c.note
          );
          db.log(actor, id, "RETURN REQUESTED #" + rid);
        }
      }
      case DELIVER, EXCEPTION, RESUME -> {
        require(o, "PARTIAL", "SHIPPED");
        var s = db.one(
          "select s.* from shipments s join allocations a on a.id=s.allocation where s.id=? and a.oid=?",
          c.ref,
          id
        );
        require(s, c.action == Action.RESUME ? "EXCEPTION" : "TRANSIT");
        String next = switch (c.action) {
          case RESUME -> "TRANSIT";
          case DELIVER -> "DELIVERED";
          default -> "EXCEPTION";
        };
        db.run("update shipments set status=? where id=?", next, c.ref);
        db.log(actor, id, "PACKAGE #" + c.ref + " " + next);
        if (
          o.get("status").equals("SHIPPED") &&
          db.id(
            "select count(*) from shipments s join allocations a on a.id=s.allocation where a.oid=? and s.status<>'DELIVERED'",
            id
          ) == 0
        ) state(actor, id, "DELIVERED");
      }
      case APPROVE, REJECT, RECEIVE -> {
        require(o, "DELIVERED");
        var r = db.one(
          "select r.*,a.sku,a.warehouse,a.net from returns r join allocations a on a.id=r.allocation where r.id=? and a.oid=?",
          c.ref,
          id
        );
        require(r, c.action == Action.RECEIVE ? "APPROVED" : "REQUESTED");
        int qty = (int) num(r, "qty");
        if (c.action == Action.REJECT) db.run(
          "update allocations set claimed=claimed-? where id=?",
          qty,
          r.get("allocation")
        );
        if (c.action == Action.RECEIVE) {
          check(
            c.disposition != null &&
              Set.of("SUCCESS", "FAIL", "TIMEOUT").contains(mode),
            "Select disposition and refund outcome"
          );
          if (c.disposition.equals("RESTOCK")) inventory.move(
            actor,
            id,
            (String) r.get("sku"),
            (String) r.get("warehouse"),
            qty,
            0,
            "RESTOCK"
          );
          enqueue("REFUND", id, c.ref, qty * num(r, "net"), mode);
        }
        String next = switch (c.action) {
          case RECEIVE -> "RECEIVED";
          case APPROVE -> "APPROVED";
          default -> "REJECTED";
        };
        db.run(
          "update returns set status=?,disposition=? where id=?",
          next,
          c.action == Action.RECEIVE ? c.disposition : null,
          c.ref
        );
        db.log(actor, id, "RETURN #" + c.ref + " " + next);
      }
      case RESOLVE, REPLAY -> {
        allow(user.admin());
        check(
          db.run(
            "update outbox set status='READY',scenario='SUCCESS',attempts=0,due=now(),error=null where oid=? and id=? and status=?",
            id,
            c.ref,
            c.action == Action.REPLAY ? "DEAD" : "WAITING"
          ) == 1,
          "Event unavailable"
        );
        db.log(actor, id, c.action + " #" + c.ref);
      }
    }
  }
}
