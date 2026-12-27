package oms;

import static oms.Db.*;

import java.util.*;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class Payments {

  final Db db;
  final Orders orders;
  final TransactionTemplate tx;

  Payments(Db db, Orders orders, TransactionTemplate tx) {
    this.db = db;
    this.orders = orders;
    this.tx = tx;
  }

  // Lease exactly one head of an order stream. Never hold business locks across provider I/O.
  boolean dispatch() {
    var batch = db.rows(
      """
      update outbox set due=now()+interval '30 seconds',attempts=attempts+1 where id=(
      select j.id from outbox j where status='READY' and due<=now()
      and not exists(select 1 from outbox h where h.oid=j.oid and h.id<j.id and h.status<>'DONE')
      order by due,id limit 1 for update skip locked) returning *
      """
    );
    if (batch.isEmpty()) return false;
    var job = batch.getFirst();
    long event = num(job, "id");
    try (
      var ctx = MDC.putCloseable("correlation", (String) job.get("correlation"))
    ) {
      try {
        String scenario = (String) job.get("scenario");
        if (scenario.equals("PENDING")) {
          db.run(
            "update outbox set status='WAITING' where id=? and status='READY' and scenario='PENDING'",
            event
          );
          return true;
        }
        gateway(job);
        tx.executeWithoutResult(t -> apply(event));
      } catch (RuntimeException e) {
        db.run(
          """
          update outbox set status=case when attempts>=3 then 'DEAD' else 'READY' end,
          due=now()+power(2,attempts)*interval '1 second',error=?
          where id=? and attempts=? and status='READY'
          """,
          e.getClass().getSimpleName(),
          event,
          job.get("attempts")
        );
        LoggerFactory.getLogger(Payments.class).warn(
          "Delivery failed event={} attempt={} type={}",
          event,
          job.get("attempts"),
          e.getClass().getSimpleName()
        );
      }
    }
    return true;
  }

  void gateway(Map<String, Object> job) {
    String mode = (String) job.get("scenario");
    if (mode.equals("FAIL")) throw new IllegalStateException(
      "Provider unavailable"
    );
    db.run(
      "insert into provider(reference,amount,outcome) values(?,?,?) on conflict do nothing",
      job.get("id"),
      job.get("amount"),
      mode.equals("DECLINE") ? "DECLINED" : "SUCCESS"
    );
    if (
      mode.equals("TIMEOUT") && num(job, "attempts") == 1
    ) throw new org.springframework.dao.QueryTimeoutException("Lost reply");
  }

  void apply(long event) {
    var j = db.one(
      "select j.*,p.outcome from outbox j join provider p on reference=j.id and p.amount=j.amount where j.id=?",
      event
    );
    long oid = num(j, "oid");
    var o = orders.lock(oid);
    if (
      db.run(
        "insert into inbox values(?,?,now()) on conflict do nothing",
        event,
        j.get("outcome")
      ) == 0
    ) return;
    long amount = num(j, "amount");
    if (j.get("kind").equals("CHARGE")) {
      Orders.require(o, "PENDING");
      if (j.get("outcome").equals("DECLINED")) {
        orders.inventory.release(null, oid, "DECLINE");
        orders.state(null, oid, "DECLINED");
      } else {
        db.run("update orders set captured=? where id=?", amount, oid);
        orders.state(null, oid, "PAID");
      }
    } else {
      Orders.require(o, "REFUNDING", "DELIVERED");
      check(j.get("outcome").equals("SUCCESS"), "Refund unsuccessful");
      db.run("update orders set refunded=refunded+? where id=?", amount, oid);
      if (j.get("rid") != null) db.run(
        "update returns set status='REFUNDED' where id=?",
        j.get("rid")
      );
      db.log(null, oid, "REFUND #" + event + " · " + amount + " paise");
      if (num(o, "refunded") + amount == num(o, "captured")) orders.state(
        null,
        oid,
        "REFUNDED"
      );
    }
    db.run("update outbox set status='DONE',error=null where id=?", event);
  }
}

@Component
@ConditionalOnProperty(name = "worker", matchIfMissing = true)
class Worker {

  final Payments payments;

  Worker(Payments payments) {
    this.payments = payments;
  }

  @Scheduled(fixedDelay = 500)
  void drain() {
    for (int i = 0; i < 32 && payments.dispatch(); i++) {}
  }

  @Scheduled(fixedDelay = 5000)
  void sweep() {
    for (int i = 0; i < 10; i++) {
      boolean found = payments.tx.execute(t -> {
        if (
          payments.db.id(
            "select count(*) from (select 1 from orders where status='RESERVED' and expires<=now() limit 1) x"
          ) == 0
        ) return false;
        payments.orders.expire();
        return true;
      });
      if (!found) break;
    }
  }

  @Scheduled(fixedDelay = 3600000)
  void purge() {
    payments.db.run(
      "delete from auth_window where bucket<now()-interval '1 hour'"
    );
    payments.db.run("delete from sessions where expires<=now()");
  }
}
