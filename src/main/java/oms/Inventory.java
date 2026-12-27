package oms;

import static oms.Db.*;

import java.util.*;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;

@Service
class Inventory {

  final Db db;

  Inventory(Db db) {
    this.db = db;
  }

  void move(
    Long actor,
    Long oid,
    String sku,
    String wh,
    int units,
    int reserved,
    String reason
  ) {
    check(
      db.run(
        "update stock set units=units+?,reserved=reserved+? where sku=? and warehouse=? and reserved+? between 0 and units+?",
        units,
        reserved,
        sku,
        wh,
        reserved,
        units
      ) == 1,
      "Insufficient available stock"
    );
    recordMovement(actor, oid, sku, wh, units, reserved, reason);
  }

  void recordMovement(
    Long actor,
    Long oid,
    String sku,
    String wh,
    int units,
    int reserved,
    String reason
  ) {
    db.run(
      "insert into movements(actor,oid,sku,warehouse,units,reserved,reason) values(?,?,?,?,?,?,?)",
      actor,
      oid,
      sku,
      wh,
      units,
      reserved,
      reason
    );
  }

  void release(Long actor, long oid, String reason) {
    for (var a : db.rows(
      "select * from allocations where oid=? order by sku,warehouse",
      oid
    )) {
      move(
        actor,
        oid,
        (String) a.get("sku"),
        (String) a.get("warehouse"),
        0,
        -((int) num(a, "qty")),
        reason
      );
    }
  }

  record Unit(long price, long discount, long tax) {
    long net() {
      return price - discount + tax;
    }

    static Unit quote(long price, int quantity) {
      long discount = quantity >= 10 ? (price * 5 + 50) / 100 : 0;
      return new Unit(price, discount, ((price - discount) * 12 + 50) / 100);
    }
  }

  record Pick(
    String sku,
    String warehouse,
    String title,
    Unit unit,
    int qty,
    boolean held
  ) {}

  List<Pick> plan(Map<String, Integer> basket) {
    List<Pick> picks = new ArrayList<>();
    for (var entry : new TreeMap<>(basket).entrySet()) {
      String sku = entry.getKey();
      int remaining = entry.getValue();
      var p = db.one(
        "select name,price from products where sku=? and active for share",
        sku
      );
      Unit unit = Unit.quote(num(p, "price"), remaining);
      // Fast path: a single site can cover the entire request. PostgreSQL
      // rechecks availability after any concurrent updater commits.
      var held = db.rows(
        """
        update stock set reserved=reserved+? where sku=? and available>=?
        and warehouse=(select warehouse from stock where sku=? and available>0 order by warehouse limit 1)
        returning warehouse
        """,
        remaining,
        sku,
        remaining,
        sku
      );
      if (!held.isEmpty()) {
        picks.add(
          new Pick(
            sku,
            (String) held.getFirst().get("warehouse"),
            (String) p.get("name"),
            unit,
            remaining,
            true
          )
        );
        continue;
      }
      // Replan a split or contested request under ordered locks.
      for (var s : db.rows(
        "select warehouse,available from stock where sku=? and available>0 order by warehouse for update",
        sku
      )) {
        int qty = Math.min(remaining, (int) num(s, "available"));
        picks.add(
          new Pick(
            sku,
            (String) s.get("warehouse"),
            (String) p.get("name"),
            unit,
            qty,
            false
          )
        );
        remaining -= qty;
        if (remaining == 0) break;
      }
      check(remaining == 0, "Insufficient stock for " + sku);
    }
    return picks;
  }
}
