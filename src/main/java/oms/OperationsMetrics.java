package oms;

import static oms.Db.num;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class OperationsMetrics {

  final Db db;
  final AtomicLong dead, waiting, ready, retries, oldest;

  OperationsMetrics(Db db, MeterRegistry registry) {
    this.db = db;
    dead = registry.gauge("oms.events.dead", new AtomicLong());
    waiting = registry.gauge("oms.events.waiting", new AtomicLong());
    ready = registry.gauge("oms.events.ready", new AtomicLong());
    retries = registry.gauge("oms.events.retrying", new AtomicLong());
    oldest = registry.gauge("oms.oldest.ready.seconds", new AtomicLong());
  }

  @Scheduled(fixedDelay = 15000)
  void sample() {
    var snapshot = db.one(
      """
      select count(*) filter(where status='DEAD') dead,
      count(*) filter(where status='WAITING') waiting,
      count(*) filter(where status='READY') ready,
      count(*) filter(where status='READY' and attempts>0) retrying,
      coalesce(extract(epoch from now()-min(created) filter(where status='READY')),0) age
      from outbox where status<>'DONE'
      """
    );
    dead.set(num(snapshot, "dead"));
    waiting.set(num(snapshot, "waiting"));
    ready.set(num(snapshot, "ready"));
    retries.set(num(snapshot, "retrying"));
    oldest.set(num(snapshot, "age"));
  }
}
