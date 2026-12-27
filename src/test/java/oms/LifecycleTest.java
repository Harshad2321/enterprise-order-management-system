package oms;

import static oms.Db.*;
import static oms.Orders.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = { "worker=false", "DEMO=false" })
class LifecycleTest {

  @Autowired
  Db db;

  @Autowired
  Commands api;

  @Autowired
  Payments queue;

  @Autowired
  Orders orders;

  @Autowired
  Views views;

  User admin = new User(1, "ADMIN");
  String sku;

  static String key() {
    return UUID.randomUUID().toString();
  }

  @BeforeEach
  void fixture() {
    assertEquals(
      "verification",
      db.sql.queryForObject("select current_database()", String.class)
    );
    sku = "T-" + key().substring(0, 10);
    db.run(
      "insert into warehouses values('A','North'),('B','South') on conflict do nothing"
    );
    api.product(admin, new Commands.Product(sku, "Seat", "Home", 1299, true));
    for (String site : List.of("A", "B"))
      api.stock(admin, key(), new Commands.Adjustment(sku, site, 5, "opening"));
  }

  long place(int qty, String token) {
    return api.place(
      admin,
      token,
      new Basket(1, "Pune", "WEB", Map.of(sku, qty))
    );
  }

  long count(String field) {
    return db.id("select sum(" + field + ") from stock where sku=?", sku);
  }

  void act(long id, Action a, Long ref, Integer qty, String scenario) {
    api.action(
      admin,
      key(),
      id,
      new Change(a, ref, qty, "Test", scenario, "RESTOCK")
    );
  }

  void pay(long id, String scenario) {
    act(id, Action.PAY, null, null, scenario);
    drain();
  }

  void drain() {
    while (queue.dispatch()) {}
  }

  void status(long id, String state) {
    assertEquals(
      state,
      db.one("select status from orders where id=?", id).get("status")
    );
  }

  void parallel(int n, Runnable job) throws Exception {
    try (var pool = Executors.newFixedThreadPool(12)) {
      var start = new CountDownLatch(1);
      List<Future<?>> jobs = new ArrayList<>();
      for (int i = 0; i < n; i++) jobs.add(
        pool.submit(() -> {
          start.await();
          job.run();
          return null;
        })
      );
      start.countDown();
      for (var task : jobs) task.get(30, TimeUnit.SECONDS);
    }
  }

  @Test
  void atomicFastPathRollsBackOnFailedSplit() {
    String key = key();
    assertThrows(ResponseStatusException.class, () ->
      api.place(
        admin,
        key,
        new Basket(1, "Pune", "WEB", Map.of(sku, 2, "ZZ-UNKNOWN", 3))
      )
    );
    assertEquals(0, count("reserved"));
    assertEquals(0, db.id("select count(*) from commands where token=?", key));
    assertEquals(
      0,
      db.id("select count(*) from movements where sku=? and reason='HOLD'", sku)
    );
  }

  @Test
  void competingCheckoutsAndExpiry() throws Exception {
    long id = place(4, key());
    AtomicInteger started = new AtomicInteger();
    parallel(12, () -> {
      if (started.getAndIncrement() % 2 == 0) queue.tx.executeWithoutResult(t ->
        orders.expire()
      );
      else try {
        act(id, Action.PAY, null, null, "SUCCESS");
      } catch (ResponseStatusException expected) {
        assertEquals(409, expected.getStatusCode().value());
      }
    });
    assertEquals(1, db.id("select count(*) from outbox where oid=?", id));
    parallel(8, () -> queue.dispatch());
    db.run(
      "update orders set expires=now()-interval '10 seconds' where id=?",
      id
    );
    queue.tx.executeWithoutResult(t -> orders.expire());
    status(id, "PAID");
    assertEquals(4, count("reserved"));
    assertEquals(
      1,
      db.id("select count(*) from audit where oid=? and action='PAID'", id)
    );
  }

  @Test
  void returnsSerializeAndRejectFreesEligibility() throws Exception {
    long id = place(2, key());
    pay(id, "SUCCESS");
    long line = db.id("select id from allocations where oid=?", id);
    act(id, Action.SHIP, line, 2, null);
    act(
      id,
      Action.DELIVER,
      db.id("select id from shipments where allocation=?", line),
      null,
      null
    );
    parallel(8, () -> {
      try {
        act(id, Action.REQUEST, line, 2, null);
      } catch (ResponseStatusException e) {
        assertEquals(409, e.getStatusCode().value());
      }
    });
    long rid = db.id("select id from returns where allocation=?", line);
    act(id, Action.REJECT, rid, null, null);
    act(id, Action.REQUEST, line, 2, null);
    rid = db.id(
      "select id from returns where allocation=? and status='REQUESTED'",
      line
    );
    act(id, Action.APPROVE, rid, null, null);
    api.action(
      admin,
      key(),
      id,
      new Change(Action.RECEIVE, rid, null, null, "TIMEOUT", "SCRAP")
    );
    drain();
    db.run("update outbox set due=now() where rid=?", rid);
    drain();
    status(id, "REFUNDED");
    assertEquals(8, count("units"));
    assertEquals(2910, db.id("select refunded from orders where id=?", id));
  }

  @Test
  void roundPerUnit() {
    assertEquals(1398, Inventory.Unit.quote(1314, 10).net());
    assertEquals(1455, Inventory.Unit.quote(1299, 1).net());
  }

  @Test
  void oneWinnerPerUnit() throws Exception {
    AtomicInteger wins = new AtomicInteger();
    parallel(36, () -> {
      try {
        place(1, key());
        wins.incrementAndGet();
      } catch (ResponseStatusException e) {
        assertEquals(409, e.getStatusCode().value());
      }
    });
    assertEquals(10, wins.get());
    assertEquals(0, count("available"));
  }

  @Test
  void duplicateRequestsAndMismatch() throws Exception {
    String k = key();
    Set<Long> ids = ConcurrentHashMap.newKeySet();
    parallel(16, () -> ids.add(place(3, k)));
    assertEquals(1, ids.size());
    assertEquals(3, count("reserved"));
    assertThrows(ResponseStatusException.class, () -> place(2, k));
    long id = ids.iterator().next();
    assertThrows(ResponseStatusException.class, () ->
      act(id, Action.DELIVER, 1L, null, null)
    );
    act(id, Action.CANCEL, null, null, null);
    assertEquals(0, count("reserved"));
    assertThrows(ResponseStatusException.class, () -> pay(id, "SUCCESS"));
  }

  @Test
  void timeoutAndDuplicateCallback() throws Exception {
    long id = place(2, key());
    pay(id, "TIMEOUT");
    status(id, "PENDING");
    long event = db.id("select id from outbox where oid=?", id);
    assertEquals(
      1,
      db.id("select count(*) from provider where reference=?", event)
    );
    db.run("update outbox set due=now() where id=?", event);
    drain();
    parallel(6, () -> queue.tx.executeWithoutResult(t -> queue.apply(event)));
    assertEquals(1, db.id("select count(*) from inbox where event=?", event));
    status(id, "PAID");
    assertEquals(2, count("reserved"));
    act(id, Action.CANCEL, null, null, null);
    drain();
    status(id, "REFUNDED");
    assertEquals(0, count("reserved"));
  }

  @Test
  void expirationAndPayment() throws Exception {
    long id = place(3, key());
    pay(id, "PENDING");
    db.run("update orders set expires=now() where id=?", id);
    parallel(2, () -> queue.tx.executeWithoutResult(t -> orders.expire()));
    assertEquals(3, count("reserved"));
    act(
      id,
      Action.RESOLVE,
      db.id("select id from outbox where oid=?", id),
      null,
      null
    );
    drain();
    status(id, "PAID");
    long expired = place(2, key());
    db.run("update orders set expires=now() where id=?", expired);
    queue.tx.executeWithoutResult(t -> orders.expire());
    status(expired, "EXPIRED");
    assertEquals(3, count("reserved"));
  }

  @Test
  void declineAndOwner() {
    long id = place(3, key());
    assertThrows(ResponseStatusException.class, () ->
      views.detail(new User(999, "CUSTOMER"), id)
    );
    pay(id, "DECLINE");
    status(id, "DECLINED");
    assertEquals(0, count("reserved"));
  }

  @Test
  void partialDeliveryReturnAndReplay() {
    long id = place(7, key());
    pay(id, "SUCCESS");
    api.product(admin, new Commands.Product(sku, "New", "Home", 99999, true));
    var lines = db.rows(
      "select * from allocations where oid=? order by id",
      id
    );
    assertEquals(2, lines.size());
    long a = num(lines.getFirst(), "id"),
      b = num(lines.getLast(), "id");
    assertEquals(1299, num(lines.getFirst(), "price"));
    act(id, Action.SHIP, a, 2, null);
    status(id, "PARTIAL");
    assertThrows(ResponseStatusException.class, () ->
      act(id, Action.SHIP, a, 4, null)
    );
    act(id, Action.SHIP, a, 3, null);
    act(id, Action.SHIP, b, 2, null);
    status(id, "SHIPPED");
    for (var s : db.rows(
      "select id from shipments where allocation in (?,?)",
      a,
      b
    )) {
      long sid = num(s, "id");
      act(id, Action.EXCEPTION, sid, null, null);
      assertThrows(ResponseStatusException.class, () ->
        act(id, Action.DELIVER, sid, null, null)
      );
      act(id, Action.RESUME, sid, null, null);
      act(id, Action.DELIVER, sid, null, null);
    }
    status(id, "DELIVERED");
    assertEquals(3, count("units"));
    assertEquals(0, count("reserved"));
    act(id, Action.REQUEST, a, 2, null);
    assertThrows(ResponseStatusException.class, () ->
      act(id, Action.REQUEST, a, 4, null)
    );
    long rid = db.id("select id from returns where allocation=?", a);
    act(id, Action.APPROVE, rid, null, null);
    act(id, Action.RECEIVE, rid, null, "FAIL");
    assertThrows(ResponseStatusException.class, () ->
      act(id, Action.RECEIVE, rid, null, "SUCCESS")
    );
    for (int i = 0; i < 3; i++) {
      db.run("update outbox set due=now() where rid=?", rid);
      drain();
    }
    long event = db.id(
      "select id from outbox where rid=? and status='DEAD'",
      rid
    );
    act(id, Action.REPLAY, event, null, null);
    drain();
    queue.tx.executeWithoutResult(t -> queue.apply(event));
    assertEquals(2910, db.id("select refunded from orders where id=?", id));
    assertEquals(5, count("units"));
    assertThrows(
      org.springframework.dao.DataIntegrityViolationException.class,
      () -> db.run("update orders set refunded=captured+1 where id=?", id)
    );
  }
}
