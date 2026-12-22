# VCell messaging

How VCell moves messages today, across two broker technologies and two client stacks, and what
that implies for consolidating onto Artemis.

Written 2026-08-08. Everything marked **(measured)** was verified against a running broker
rather than inferred; the distinction matters, because several long-held beliefs about this
subsystem turned out to be wrong when tested.

**RPC is gone (2026-12-19, plan §5.1.2 item 3, D-26).** No request/reply traffic runs over JMS any more:
vcell-api's `/rpc`, the data and db services' consumers, sched's `simReq` consumer, the `dataReq`, `dbReq` and
`simReq` queues, `sendRpcMessage`, `VCRpcMessageHandler`, the temporary reply queues and the RPC wire gate are
removed. What remains is one-way messaging: `simJob`, `workerEvent`, the client-status and service-control topics,
exports and the optimization bridge. The temporary-queue and correlation-id material below (§5, §6, §7) is kept as
history; none of it is exercised now.

---

## 1. The short version

There are **three brokers** and **two client stacks**, and they overlap:

| broker | image / kind | port | protocol(s) | carries |
|---|---|---|---|---|
| `activemqint` | ActiveMQ **Classic** | 61616 | OpenWire | nothing by default since `vcell.jms.int.broker` (§2a); `simJob` and `clientStatus` if a site sets it to `activemq`. To be deleted after a dev soak |
| `activemqsim` | ActiveMQ **Classic** | 61616 (NodePort 31617 external) | OpenWire | `workerEvent`, topic `serviceControl` |
| `artemismq` | **Artemis** `apache/activemq-artemis:2.42.0` | 61616 | **all protocols on one acceptor** | `opt-request`, `opt-status`, `export.request.queue`, `client.status.topic`; `export.request.v2`; **sched and submit's int traffic by default: `simJob`, `clientStatus`, sched's stop messages on `serviceControl`** (all auto-created, not in `broker.xml`) |

| client stack | where | talks to |
|---|---|---|
| `VCMessagingService` — the legacy IoC wrapper | `vcell-core` API, `vcell-server` JMS impl | Classic (`activemqsim`; `activemqint` only if configured) **and Artemis** |
| Quarkus / SmallRye Reactive Messaging (AMQP 1.0) | `vcell-rest` | **Artemis** |

The single most surprising fact, and the one that makes migration tractable: **Artemis exposes
one acceptor that multiplexes every protocol**, so an OpenWire client and an AMQP client talk to
the same broker on the same port.

```xml
<!-- vcell-fluxcd/kustomize/config/shared/broker.xml -->
<acceptor name="artemis">tcp://0.0.0.0:61616</acceptor>
<!-- <acceptor name="amqp">amqp://0.0.0.0:5672?protocols=AMQP</acceptor>  (commented out) -->
```

That is why `%prod.amqp-port` resolves to `61616` rather than AMQP's usual `5672`.

---

## 2. The legacy IoC wrapper (`VCMessagingService`)

A thin inversion-of-control layer over JMS 1.1, so callers never touch `javax.jms` directly.

**Interfaces (`vcell-core`, `cbit.vcell.message`)**

| type | role |
|---|---|
| `VCMessagingService` | entry point; `createProducerSession()`, `addMessageConsumer()`, `removeMessageConsumer()` |
| `VCMessageSession` | send side: `sendQueueMessage`, `sendTopicMessage`, `createObjectMessage` |
| `VCQueueConsumer` / `VCTopicConsumer` | a destination + a listener + a thread name + a prefetch limit |
| `VCPooledQueueConsumer` | wraps a listener in a fixed thread pool |
| `VCMessagingDelegate` | observability hook (`onMessageSent`, `onException`, …) |
| `VCellQueue` / `VCellTopic` | destination constants, names overridable by property |

**JMS implementation (`vcell-server`, `cbit.vcell.message.jms`)**

| class | role |
|---|---|
| `VCMessagingServiceJms` | abstract base: consumer registry, producer-session registry, blob GC timer |
| `VCMessagingServiceActiveMQ` | Classic impl — builds `failover:(tcp://host:port)`, `setTrustAllPackages(true)` |
| `VCMessagingServiceArtemis` | Artemis impl — same OpenWire client and failover policy; prefetch on the connection rather than in the destination name (see §4) |
| `MessageProducerSessionJms` | the send side; owns a connection and a session (and a temporary reply queue until RPC was removed) |
| `ConsumerContextJms` | one polling thread per consumer: `receive(2000)` in a loop |
| `VCMessageJms` | `VCMessage` over a `javax.jms.Message`, including BLOB offload |
| `JmsFailoverWatchdog` | `TransportListener` that can exit the JVM when failover gives up |

**Destinations** (`VCellQueue` / `VCellTopic`, names overridable via `vcell.jms.queue.*` /
`vcell.jms.topic.*`): `simJob`, `workerEvent`, `clientStatus`, `serviceControl`. (`simReq`, `dataReq` and
`dbReq` went with RPC.)

### Who owns which session

This is the part that has caused real bugs, so it is worth stating plainly:

| holder | session | lifetime |
|---|---|---|
| `RpcService` (vcell-api) | removed with RPC; it held **one session shared by every HTTP request thread** | — |
| `HtcSimulationWorker` (and `SimDataServer`, `DatabaseServer` until RPC was removed) | one shared, handed to a `VCPooledQueueConsumer` | process lifetime |
| `SimulationDispatcher` | several long-lived (dispatcher queue, client-status topic, sim monitor) | process lifetime |
| `RestDatabaseService` | none since plan §5.1.2 (D-26): job status from the database, results in-process, v0 start/stop `410`. Before, **a fresh session per request** | — |
| `ConsumerContextJms` | one per received message, handed to the listener | one message |

Two rules follow, and violating either has produced an incident:

- a **shared** session must never be closed while callers are using it, and
- a `javax.jms.Session` is **not thread-safe**, so shared sessions need per-call sessions
  underneath (see §5).

### 2a. sched and submit's int broker (`vcell.jms.int.broker`)

sched and submit each hold two connections: **sim** (`activemqsim`: worker events from the solvers, which reach it
from the cluster nodes) and **int** (`simJob`: sched dispatches a job, submit takes it with its job selector and runs
sbatch; and what sched publishes on the same connection, `clientStatus` and its stop messages on `serviceControl`).

`cbit.vcell.message.jms.InternalBroker` is the one place that builds the int connection, from
`vcell.jms.int.broker` (`VCELL_JMS_INT_BROKER`):

| value | broker | host / port properties |
|---|---|---|
| `artemis` (**default**, from the RC) | `artemismq`, `VCMessagingServiceArtemis` | `vcell.jms.artemis.host.internal` / `.port.internal` |
| `activemq` (rollback, no rebuild) | `activemqint`, `VCMessagingServiceActiveMQ` | `vcell.jms.int.host.internal` / `.port.internal` |

Each service requires only the chosen broker's host and port and logs the choice at startup
(`sched: int broker (vcell.jms.int.broker) is artemis at artemismq:61616`). Every site's `shared.env` already has
both pairs. The sim connection does not change.

**On Artemis**, measured by `InternalBrokerArtemisTest` (and locally against `apache/activemq-artemis:2.42.0` with the
sites' `broker.xml`): the addresses are auto-created (anycast `simJob`, multicast `clientStatus`/`serviceControl`),
`broker.xml` needs no entry, security is off so no credentials are needed, submit's selector filters, a 4 MB task
(an Artemis large message) arrives intact, and the BLOB offload works unchanged. The BLOB offload is not
broker-specific: an object over `vcell.jms.blobMessageMinSize` (100000 in the image) is stored in MongoDB GridFS
(`vcell.jms.blobMessageUseMongo=true`, set by the service entrypoint) and the message carries only `mongoObjectId`;
the consumer reads it back and deletes it after its commit. `simJob` itself carries the task as XML **text**, so it
never takes that path; the ObjectMessages (job status on `clientStatus`) do.

**Differences from `activemqint` that matter:**

- **Redelivery.** A `simJob` message whose consumer keeps failing is retried broker-side by Artemis's default
  (10 delivery attempts, no dead-letter address: then dropped with a broker warning), not by the Classic client's
  `RedeliveryPolicy` (6, then `ActiveMQ.DLQ`). Either way sched's record stays `DISPATCHED` (below).
- **Nobody reads `clientStatus` or `serviceControl` on Artemis.** Its last reader went with vcell-api (D-27); solvers
  listen for stops on `activemqsim`, so sched's stop messages reached no solver on `activemqint` either. The
  ZombieKiller remains how a stopped job's batch job dies. Removing `clientStatus` publishing is January's.

**Rollout: sched and submit move together.** A job sched dispatches on one broker is never seen by a submit
listening on the other. A job dispatched to `activemqint` by the old sched while the new submit is already on
Artemis stays on `activemqint`'s `simJob` queue, and sched keeps it `DISPATCHED` with no batch job id. The
ZombieKiller cannot see such a job (it starts from SLURM's running jobs), and the 365-day dispatched/running timeout
was the only backstop. Since 2026-12-22 the queue flusher fails a `DISPATCHED` job that still has no batch job id
after `INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS` (**1 hour**) with "not submitted to the
compute cluster within an hour; please run it again". The same covers a `simJob` message lost with a broker
restart (Artemis keeps its journal in the container). A job with a batch job id may wait in SLURM's queue for hours
and keeps the 365-day rule. The dispatch message itself expires after 50 minutes (`SimulationTaskMessage.TIME_TO_LIVE_MS`, the
hour minus 10 minutes), so the broker drops it before sched fails the job, and a submit that comes back late can
never sbatch a failed job. Checking `activemqint`'s `simJob` queue after the rollout
(`kubectl exec deploy/activemqint -- bin/activemq dstat queues`) is still worthwhile: a job found there can be
restarted at once instead of failing an hour later.
Jobs sched dispatches to Artemis before the new submit starts are not lost: they wait on
Artemis's `simJob` queue.

**Retiring `activemqint`.** With the default, nothing connects to it (the api, data and db services that also used
it are gone, D-26/D-27). After a clean dev soak, delete its Deployment, Service and `activemqint-config` from
vcell-fluxcd, and the `VCELL_JMS_INT_*` values and `activemq` rollback with it.

### 2b. Worker events without `activemqsim`: the worker-event proxy

Batch jobs report on `workerEvent` from the cluster nodes, outside Kubernetes, which is why `activemqsim` is reachable
through NodePorts. The **native solvers** (vcell-messaging's `CurlProxy::sendStatus`, and the batch entrypoint's
`SendErrorMsg`) never subscribe to anything: each event is one `POST /api/message/workerEvent?type=queue&...` to
ActiveMQ Classic's REST servlet, with an empty body, the event in the query and a hard-coded `admin:admin`. Stopping a
solver does not use messaging (sched kills the batch job through SLURM, §2a). The **Java side** of a batch job (the
preprocessor, Java solvers, the postprocessor) uses OpenWire and sends a serialized `WorkerEvent` object.

Artemis cannot simply take `activemqsim`'s NodePort: its clients connect without credentials, so exposing its acceptor
would let anything on the network put a message on `simJob`, which submit would sbatch. Instead:

- **`WorkerEventProxy`** (`cbit.vcell.message.server.workerevent`, service image arg `workerevent`) accepts the
  solvers' exact POST and puts the event on Artemis's `workerEvent` queue as a message with no body whose properties
  are the event's, as strings (what the REST servlet made of them). It forwards only the worker-event properties
  (`WorkerEventForm.PROPERTIES`), refuses anything that is not a worker event (400), ignores the credentials, and can
  read nothing back. A send waits at most 10 s for the broker (503 after that). It logs a count every 10 minutes.
- **The Java side posts too**, with `vcell.jms.sim.transport=http` (`BatchJobMessaging`): `VCMessagingServiceWorkerEventHttp`
  sends the event's fields as a form, the `SimulationMessage` serialized in `WorkerEvent_StatusMsg`, and retries twice.
  submit writes its own setting into every SLURM script (`jms_sim_transport=jms|http`); the batch scripts pass it to
  Java and assume `jms` for a script that predates it. A batch job no longer sends a serialized Java object to anything.
- **sched and submit** read `workerEvent` (and submit writes its accepted/starting events) over OpenWire inside the
  cluster. The client is unchanged (`VCMessagingServiceActiveMQ`, measured against Artemis by
  `WorkerEventProxyArtemisTest`); pointing `vcell.jms.sim.host.internal` / `.port.internal` at `artemismq:61616` moves them.

Measured by `WorkerEventProxyArtemisTest` on Artemis: a solver-shaped POST (progress, and a failure with
`curl_easy_escape`d text) and the Java sender's events (a failure with a newline, `|`, `&`, `=` and non-ASCII text, and
a completion) arrive and decode through `WorkerEventMessage` as sched decodes them; extra parameters are dropped;
refused requests queue nothing.

**Settings for a site that switches** (sched, submit, and the proxy roll out together):

| setting | value |
|---|---|
| `VCELL_JMS_SIM_HOST_INTERNAL` / `_PORT_INTERNAL` (sched, submit) | `artemismq` / `61616` |
| `VCELL_JMS_SIM_RESTPORT_EXTERNAL` (submit) | the proxy's NodePort; it goes into every solver input file and SLURM script |
| `VCELL_JMS_SIM_TRANSPORT` (submit) | `http` |
| `VCELL_JMS_SIM_HOST_EXTERNAL` (submit) | unchanged: a node name, now the proxy's |

Rolling back is the same four values. **Switch when the site has no batch jobs running.** A job submitted before the
switch keeps posting to the old endpoint until it ends (SpringSaLaD may run 20 days), and after the switch nothing reads
`activemqsim`'s `workerEvent` queue, so sched never hears from it. One that SLURM reports failed or stopped is settled by
the terminal-state reporter, but one that **completes normally stays RUNNING** under the 365-day rule (the ZombieKiller
starts from `squeue`, where a finished job no longer is), counting against its owner's running jobs, although its
results are written. Check the site's jobs in `squeue` (job names carry the site, `V_<SITE>_`) before switching, and
keep `activemqsim` until none of its jobs is left.

---

## 3. The Quarkus stack (`vcell-rest`)

Declarative SmallRye Reactive Messaging over **AMQP 1.0** — annotations instead of the wrapper:

```java
@Channel("publisher-opt-request") Emitter<String> optRequestEmitter;   // send
@Incoming("subscriber-opt-status") void onStatus(String json) { … }    // receive
```

Channels are bound to Artemis addresses in `application.properties`:

| channel | address | enabled in |
|---|---|---|
| `publisher-opt-request` | `opt-request` (queue) | **prod** |
| `subscriber-opt-status` | `opt-status` (queue) | **prod** |
| `publisher-export-request` / `subscriber-export-request` | `export-request` | `%test` only |
| `publisher-export-request-v2` (rest-data's v2 exports, `ExportRequestPublisher`) | `export.request.v2` (queue; `%test`: `export-request-v2`) | **every build**; sends only while `vcell.api.data.exports.enabled` is on |
| `subscriber-export-request-v2` (the export pod, `ExportRequestListenerMQ`) | `export.request.v2` (queue; `%test`: `export-request-v2`) | configured on every build, consumed only by the exporter build |
| `publisher-client-status` / `subscriber-client-status` | `client-status` | `%test` only |

Connection settings: `%prod.amqp-host=${jmshost_artemis_internal}`,
`%prod.amqp-port=${jmsport_artemis_internal}` → `artemismq:61616`.

Two things to check before relying on this (flagged, not diagnosed):

- the two `%test` client-status lines use `.connect=` where every other line uses
  `.connector=`. If that is a typo, those channels are silently in-memory rather than AMQP.
- `broker.xml` declares `export.request.queue` and `client.status.topic`, while the Quarkus
  channels address `export-request` and `client-status`. The dotted names and the hyphenated
  names do not match; whether that is intentional (different generations of wiring) is worth
  confirming before either is treated as live.

---

## 4. How the legacy stack talks to Artemis

Through `VCMessagingServiceArtemis`, the Artemis implementation of the IoC wrapper. Callers see
no difference from the Classic implementation — the interface is broker-agnostic, so a
destination moves broker by constructing a different service, not by changing producers or
consumers.

The one caller today is `OptimizationBatchServer.initOptimizationQueue(host, port)`, called from
`HtcSimulationWorker`. It exchanges **JSON text messages** on `opt-request` / `opt-status` with
`vcell-rest`, which addresses the same queues over **AMQP 1.0**. Artemis performs the protocol
translation; neither side knows the other's protocol.

Two implementation notes that matter if you write another Artemis caller:

- **Prefetch is set on the connection, not appended to the destination name.** ActiveMQ's
  `?consumer.prefetchSize=N` suffix does work against Artemis, but only because the OpenWire
  *client* strips it before the broker sees the address (measured in
  `VCMessagingServiceArtemisTest`). An AMQP client would take it as part of the address and sit
  on a queue nobody publishes to, so the name is kept portable.
- **The client is OpenWire, not AMQP**, despite AMQP being the parity choice with the Quarkus
  side. qpid-jms 2.x implements *Jakarta* Messaging while this wrapper is `javax.jms` throughout;
  adopting it means migrating the namespace first. Switching later is a change to
  `createConnectionFactory()` alone.

**This is the template for migration**: it proves the legacy OpenWire client can drive Artemis
unchanged, so destinations can move broker-by-broker without rewriting client code first.

*Before this was ported, the bridge was a raw `ActiveMQConnectionFactory` on a plain
`tcp://host:port` URL with its own polling thread — so no bounded failover and no
`JmsFailoverWatchdog`. Worth remembering as the failure mode of going around the framework: the
gap was never a decision, just an unrouted path.*

---

## 5. Measured behaviour (don't re-derive this)

Probed against embedded brokers on 2026-08-08 while diagnosing the export-progress incident.
Several results contradicted what the team (and this author) believed.

**Poison messages, Classic (measured).** There is *no* unbounded redelivery loop:

| listener throws | result |
|---|---|
| any generic exception | delivered **once**, never redelivered, never dead-lettered — **silently dropped** |
| `RollbackException` | 1 delivery + 6 redeliveries, then the message lands in `ActiveMQ.DLQ` |

`ConsumerContextJms` only calls `jmsSession.rollback()` for `RollbackException`; every other
failure is logged and the message is simply never committed. ActiveMQ's default
`maximumRedeliveries=6` already bounds the rollback path, so **adding a `RedeliveryPolicy` to the
Classic side would protect against a loop that does not exist.**

Consequence for the 2026-08-06 incident narrative: the ~4,900 errors/minute were **not** one
poisoned message retrying forever. They were many distinct progress events from one long-running
export, each dividing by zero.

**Temporary queues (measured).** A temporary queue is owned by the **connection**, not the
session. It survives:

- the session that created it being closed (3 s+ later, still publishable),
- repeated create/close cycles of consumer sessions on it,
- a *different* connection publishing to it and then closing.

It is removed by `MessageProducerSessionJms.close()` calling `delete()`, or by its owning
connection closing. This matters because a temp queue deleted while an RPC is in flight makes
that RPC wait out its full timeout — the shape of issue #1863.

**Reply routing depends on a name prefix.** `VCMessageJms.getReplyTo()` returns a plain
`VCellQueue` holding the temporary queue's *name*. It reaches the temporary queue only because
ActiveMQ's `createQueue(name)` special-cases names beginning with `ID:` and returns an
`ActiveMQTempQueue`. **Artemis does not share this convention** — see §7.

**"Cannot publish to a deleted Destination" may be a false negative (Classic client).**
`ActiveMQConnection.isDeleted(dest)` does not ask the broker. It answers
`!activeTempDestinations.contains(dest)`, and that set is populated by the connection's own
**advisory consumer**. A connection that has not yet learned about *another* connection's
temporary queue will therefore refuse to publish to it, reporting it as deleted when it is
alive. `ConsumerContextJms` opens a connection per message, so an RPC reply is published from a
connection that may be seconds old — the exposure is real, though unproven (a 25-iteration probe
could not reproduce it locally, where propagation is instant).

Practical consequences when debugging:

- treat that exception as "this connection does not know about the queue", not as proof of
  deletion — confirm with a temp-queue advisory before concluding;
- `ActiveMQConnectionFactory.setWatchTopicAdvisories(false)` disables the client-side check
  entirely (`isDeleted()` then always returns false), which is the one-line lever if this is ever
  confirmed;
- it is **Classic-client behaviour**, not JMS. It does not exist for AMQP or Artemis core
  clients, so it disappears with the migration rather than needing to be ported.

**Temp-queue advisories, and how fast they arrive (measured).** Subscribing to
`ActiveMQ.Advisory.TempQueue` yields a `DestinationInfo` per create/destroy carrying the
**connection id that requested it** — which is how to tell "the owner tore down its own queue"
from "something else deleted it". Measured latency on a healthy local run is about **1 ms**, so
an advisory arriving seconds after the event it should describe is itself evidence. The
recorder lives in `MessageProducerSessionJmsTest` (test-only, deliberately — see §7).

**Artemis already dead-letters.** Contrary to "we don't use DLQs", `broker.xml` configures it for
the export path:

```xml
<address-setting match="export.request.queue">
  <dead-letter-address>export.request.deadLetterQueue</dead-letter-address>
  <max-delivery-attempts>3</max-delivery-attempts>
  <redelivery-delay>5000</redelivery-delay>
  <redelivery-delay-multiplier>2</redelivery-delay-multiplier>
  <expiry-address>export.request.expiryQueue</expiry-address>
</address-setting>
```

`ActiveMQ.DLQ` on the Classic side also exists and already receives messages. **Nobody watches
either.** A dead-letter queue without an alert is a silent leak, not a safety net.

**`export.request.queue` loses requests nobody takes at once (measured 2026-12-11).** On
`apache/activemq-artemis:2.42.0` with vcell-fluxcd's `config/shared/broker.xml`, AMQP sends, no
TTL on the messages:

- **Expiry.** The address-setting's `max-expiry-delay=100` gives every message without an
  expiration a 100 ms life. A message no consumer has taken is gone at the next expiry scan
  (30 s default), and it is not kept: the expiry address `export.request.expiryQueue` does not
  exist as an address (it is a *queue* on `export.request.queue`), so expired messages are
  dropped. The same happens to whatever sits in the dead-letter and expiry queues.
- **Three queues on one anycast address.** `export.request.deadLetterQueue` and
  `export.request.expiryQueue` are declared on the address `export.request.queue`, so with no
  consumer attached Artemis shares sends out across all three (6 sends: 2/2/2). With a consumer
  attached every send reaches it (9 of 9).
- `last-value-queue=true` has no effect on these messages, which carry no last-value key.

The v1 N5 path is barely exposed: the export pod both publishes and consumes, so a consumer is
attached whenever a producer is. v2 requests come from rest-data, which runs while the export pod
restarts, so they have an address of their own, `export.request.v2`, with no address-setting
(broker defaults: no expiry), anycast through `capabilities=queue` on a **named** sender
(`use-anonymous-sender=false`). Measured on the same broker with vertx-amqp-client 4.4.6, the AMQP
client SmallRye uses:

- messages sent there with no consumer were all still queued after 45 s, and a queue the export
  pod had left stayed (no auto-delete) through a 45 s window, its messages delivered when it
  came back;
- **SmallRye's default anonymous sender is unsafe here.** Artemis offers ANONYMOUS-RELAY, so
  SmallRye sends anonymously and the `capabilities` setting never reaches the broker. An anonymous
  send to an address the broker has not seen (after any broker restart: it keeps no volume)
  creates the address **multicast with no queue**: the request is accepted and dropped, and the
  export pod's queue receiver is refused from then on ("Address export.request.v2 is not
  configured for queue support"). A named sender with `capabilities=queue` creates the anycast
  queue when it attaches. `opt-request` uses the anonymous sender safely only because
  `broker.xml` declares it. Fixing the
`export.request.queue` settings themselves (dead-letter and expiry queues on addresses of their
own, no `max-expiry-delay`) is a vcell-fluxcd change that touches the v1 path.

---

## 6. Fixes already made (context for anyone reading the code)

The 2026-08-06 export-progress incident exposed a chain of messaging defects, all now on master:

| what | PR |
|---|---|
| non-finite export progress clamped; the divisions producing `Infinity` guarded | #1837, #1838 |
| `transportResumed` logged at INFO only after a real interruption | #1839 |
| producer session opens its connection on **first use** — five of seven consumers never used the session handed to them, so each message opened a connection, session and temp queue for nothing | #1842 |
| RPC request message built without a second connection | #1844 |
| **one JMS session per RPC call** — all request threads shared one session, so one caller's `commit()` committed another's in-flight send (`Transaction 'TX:…' has not been started`) | #1845 |
| `removeMessageConsumer` actually closes the consumer; poll loop exits cleanly when closed (`bProcessing` made `volatile`) | #1847 |
| `sendTopicMessage` closes its `MessageProducer` | #1850 |

---

## 7. What migration to Artemis-only has to deal with

Ordered roughly by risk.

1. **Temporary-queue reply routing.** *Moot since RPC was removed (2026-12-19); kept as history.* The RPC pattern round-trips a temporary queue through a
   *string*: `getReplyTo()` returns its name, and `sendQueueMessage()` turns that name back into
   a destination — which only works because the ActiveMQ Classic client special-cases names
   beginning with `ID:`. That behaviour belongs to the **client library and broker pairing**, not
   to JMS. **Measured: it survives an OpenWire client pointed at Artemis** — Artemis emulates
   OpenWire temp destinations, and `VCMessagingServiceArtemisTest` drove a full round trip
   through `VCRpcMessageHandler` to prove it. That removes the risk from a broker migration
   (Classic → Artemis, same client). It does **not** clear a *client-stack* change to AMQP or
   Artemis core, where the reply address is modelled differently — that remains untested and is
   still the piece most likely to fail quietly, since every RPC depends on it.
2. **Dead-lettering and redelivery move from client to broker.** Classic bounds redelivery
   client-side (`RedeliveryPolicy`, default 6 → `ActiveMQ.DLQ`). Artemis does it broker-side via
   `address-settings`. Anything relying on the Classic default gets *different* behaviour on
   Artemis unless a matching `address-setting` exists — today only `export.request.queue` has
   one.
3. **Advisories have no equivalent.** Classic publishes `ActiveMQ.Advisory.*`; Artemis publishes
   `activemq.notifications`. Any diagnostic built on advisories must be rewritten, which argues
   for not building one on the Classic side at all. Note this cuts both ways: the client-side
   temp-destination tracking described in §5 — and the spurious "deleted Destination" errors it
   can produce — is a property of the Classic *client*, so it goes away with the migration
   instead of needing to be carried across.
4. **Selectors and correlation IDs.** *Correlation IDs are moot since RPC was removed; the submit service's job
   selector still needs selectors (`VCMessagingServiceArtemisTest.selectorsFilterOnArtemis`).* RPC replies were matched with
   `JMSCorrelationID='<id>'` selectors on a shared reply queue. Artemis supports selectors, but
   this is worth an explicit test rather than an assumption, given it is how every RPC completes.
5. **Address semantics.** Classic distinguishes queue vs topic by object type; Artemis models
   both as *addresses* with `anycast` (queue) or `multicast` (topic) routing, and the two are
   configured, not implied. `clientStatus` is a topic with multiple independent subscribers, so
   it needs `multicast` with a queue per subscriber — `broker.xml` already shows that shape for
   `client.status.topic` with an `export.sub` queue.
6. **The external NodePort.** `activemqsim` is reachable from solvers outside the cluster
   (`jmshost_sim_external=k8s-wn-01.cam.uchc.edu`, port 31617). Any migration of `workerEvent`
   must keep an externally reachable acceptor, and solvers may be running versions built against
   the old endpoint.
   *Answered by the worker-event proxy (§2b): the solvers keep their endpoint shape and only the port changes.*
7. **Two things that are *not* obstacles.** The wrapper's abstraction means callers do not touch
   `javax.jms`, so most code changes nothing. And OpenWire-against-Artemis already works in
   production (§4), so destinations can be migrated one at a time with the existing client
   library — a broker swap first, a client-stack rewrite later, if ever.

### A pragmatic order

1. Point one low-risk Classic destination at Artemis by constructing `VCMessagingServiceArtemis`
   instead of `VCMessagingServiceActiveMQ`, and confirm send/receive. *Done: the optimization queues, then sched and
   submit's whole int connection (`simJob`, `clientStatus`), §2a.*
2. Then `clientStatus`, to flush out item 5 (multiple subscribers). (An RPC destination was step 2; RPC is gone.)
   *Moved with the int connection (§2a); it has no subscriber left.*
3. Leave `workerEvent` until last, because of the external NodePort and out-of-cluster solvers. *In progress: the worker-event proxy (§2b), on dev first.*
4. Only after all destinations move, retire `VCMessagingServiceActiveMQ` / the OpenWire client.

Because Artemis is the destination, **do not invest further in Classic-side machinery** —
redelivery policies, advisory watchdogs, DLQ tooling. Effort there has a shelf life.

---

## 8. Operational notes

- Broker pods run **supervisord as PID 1**, so `kubectl logs deployment/activemqint` shows only
  supervisord lifecycle, and promtail does not scrape them. Broker-side events need
  `kubectl exec … tail /var/log/activemq/activemq.log`, which rotates after ~14 h.
  Making these brokers log to stdout is an easy, worthwhile fix.
- `VCMessagingServiceActiveMQ` uses a **bounded** failover URL so a wedged transport cannot
  retry forever; `JmsFailoverWatchdog` runs a terminal action when failover gives up. The four
  long-lived consumer services (submit, sched, data, db) build theirs with
  `createForLongLivedConsumerService()`, which sets that action to JVM exit so K8s recycles the
  pod. Everything else — short-lived batch processes, the API server — keeps the `logOnly()`
  default. Getting this wiring wrong is silent: for two releases every service was on
  `logOnly()`, so the terminal condition was detected, logged at FATAL, and then ignored
  (issue #2031).
- A consumer can also lose its session without the transport noticing. `ConsumerContextJms`
  routes that through `JmsFailoverWatchdog.onTerminalFailure(…)` rather than ending its poll
  loop, because a consumer thread that exits leaves a process which consumes nothing and still
  reports healthy. Note that `attach()` installs its `TransportListener` only for an
  `ActiveMQConnection`. Both impls use the OpenWire client today so both are covered, but a move
  to an AMQP client would leave this caller-side route as the *only* path to the terminal action.
- `transportResumed` fires on a *first connect* as well as after an interruption. A resumed
  count with zero interruptions means new connections, not reconnects — a distinction that once
  cost a misdiagnosis.
- `VCMessagingServiceJms.close()` sleeps two polling intervals (4 s) unconditionally and does not
  cancel its blob GC timer. Harmless at shutdown; surprising in tests.
