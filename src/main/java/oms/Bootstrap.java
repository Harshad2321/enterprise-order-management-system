package oms;

import static oms.Db.*;
import static oms.Orders.*;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;

@Component
class Bootstrap implements ApplicationRunner {

  final Db db;
  final Orders orders;
  final Payments payments;
  final Commands commands;

  Bootstrap(Db db, Orders orders, Payments payments, Commands commands) {
    this.db = db;
    this.orders = orders;
    this.payments = payments;
    this.commands = commands;
  }

  @Value("${ADMIN_PASSWORD}")
  String password;

  @Value("${DEMO:false}")
  boolean demo;

  @Transactional
  public void run(ApplicationArguments args) {
    db.rows("select pg_advisory_xact_lock(42017)");
    if (db.id("select count(*) from accounts") > 0) return;
    check(
      password.length() >= 12 &&
        password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
      "Set ADMIN_PASSWORD (12-72 characters)"
    );
    long admin = db.id(
      "insert into accounts(name,email,password,role) values('Operations Lead','admin@meridian.example',?,'ADMIN') returning id",
      new BCryptPasswordEncoder(11).encode(password)
    );
    if (!demo) return;
    User u = new User(admin, "ADMIN");
    String[] sites = {
      "BLR Bengaluru South",
      "DEL Delhi Central",
      "PUN Pune West",
    };
    for (String site : sites)
      commands.site(
        u,
        new Commands.Site(site.substring(0, 3), site.substring(4))
      );
    String[] items = {
      "Monitor arm",
      "Docking station",
      "Task light",
      "Felt desk mat",
      "Laptop stand",
      "Cable tray",
      "Conference speaker",
      "Wireless keyboard",
      "Mesh chair",
      "Web camera",
      "Standing desk",
      "Document shelf",
    };
    Random rng = new Random(47);
    for (int i = 0; i < items.length; i++) {
      String sku = "MR-" + (100 + i);
      commands.product(
        u,
        new Commands.Product(
          sku,
          items[i],
          List.of("Furniture", "Electronics", "Lighting", "Accessories").get(
            i % 4
          ),
          (500 + rng.nextInt(95) * 100) * 100L,
          true
        )
      );
      for (String site : sites)
        commands.stock(
          u,
          UUID.randomUUID().toString(),
          new Commands.Adjustment(
            sku,
            site.substring(0, 3),
            site.startsWith("BLR")
              ? 5 + rng.nextInt(17)
              : site.startsWith("DEL")
                ? 8 + rng.nextInt(22)
                : 56 + rng.nextInt(40),
            "Opening count"
          )
        );
    }
    var customers = new ArrayList<Long>();
    for (String name : List.of(
      "Arcway Studio",
      "Birch & Co",
      "Kora Design",
      "Ember Works",
      "Folio Labs",
      "Aster Office",
      "Ridge Supply",
      "Orchid Media",
      "Clove Retail",
      "Kite Partners"
    )) {
      customers.add(
        db.id(
          "insert into accounts(name,email,password,role) values(?,?,'!','CUSTOMER') returning id",
          name,
          "buyer" + customers.size() + "@example.invalid"
        )
      );
    }
    db.run("update movements set at=at-interval '14 days' where oid is null");
    for (int i = 0; i < 96; i++) {
      long oid = orders.place(
        u,
        new Basket(
          customers.get(rng.nextInt(10)),
          "Demo campus, Block " + ((i % 9) + 1) + ", Pune",
          List.of("STORE", "WEB", "PHONE").get(rng.nextInt(3)),
          Map.of("MR-" + (100 + rng.nextInt(12)), 1 + rng.nextInt(5))
        )
      );
      int stage = i % 10;
      if (stage == 5) {
        orders.handle(
          u,
          oid,
          new Change(Action.CANCEL, null, null, null, null, null)
        );
      } else if (i != 94) {
        orders.handle(
          u,
          oid,
          new Change(
            Action.PAY,
            null,
            null,
            null,
            i == 93 ? "PENDING" : stage == 6 ? "DECLINE" : "SUCCESS",
            null
          )
        );
        if (i == 93) db.run(
          "update outbox set status='WAITING' where oid=?",
          oid
        );
        else {
          var job = db.one("select * from outbox where oid=?", oid);
          payments.gateway(job);
          payments.apply(num(job, "id"));
          if (stage != 6 && stage != 1 && stage != 2) {
            for (var line : db.rows(
              "select * from allocations where oid=?",
              oid
            )) {
              orders.handle(
                u,
                oid,
                new Change(
                  Action.SHIP,
                  num(line, "id"),
                  (int) num(line, "qty"),
                  null,
                  null,
                  null
                )
              );
              long sid = db.id(
                "select id from shipments where allocation=?",
                line.get("id")
              );
              if (stage != 0) orders.handle(
                u,
                oid,
                new Change(
                  i == 89 ? Action.EXCEPTION : Action.DELIVER,
                  sid,
                  null,
                  null,
                  null,
                  null
                )
              );
            }
            if (stage == 8) orders.handle(
              u,
              oid,
              new Change(
                Action.REQUEST,
                db.id("select min(id) from allocations where oid=?", oid),
                1,
                "Packaging damage",
                null,
                null
              )
            );
          }
        }
      }
      // Synthetic history with varying daily volumes. Keep current reservations fresh.
      int[] daily = { 4, 7, 3, 9, 6, 4, 8, 11, 5, 6, 10, 4, 13, 6 };
      int days = 13,
        index = i;
      while (days > 0 && index >= daily[13 - days]) index -= daily[13 - days--];
      db.run(
        "update orders set created=created-?*interval '1 day',expires=expires-?*interval '1 day',delivered=delivered-?*interval '1 day' where id=?",
        days,
        days,
        days,
        oid
      );
      for (String table : List.of("audit", "movements", "outbox")) {
        String col = table.equals("outbox") ? "created" : "at";
        db.run(
          "update " +
            table +
            " set " +
            col +
            "=" +
            col +
            "-?*interval '1 day' where oid=?",
          days,
          oid
        );
      }
      for (String table : List.of("shipments", "returns"))
        db.run(
          "update " +
            table +
            " set created=created-?*interval '1 day' where allocation in(select id from allocations where oid=?)",
          days,
          oid
        );
    }
  }
}
