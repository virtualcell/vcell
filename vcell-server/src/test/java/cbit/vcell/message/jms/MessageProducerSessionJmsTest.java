package cbit.vcell.message.jms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.jms.Connection;
import javax.jms.ConnectionFactory;
import javax.jms.Destination;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageConsumer;
import javax.jms.MessageProducer;
import javax.jms.Session;

import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import cbit.vcell.message.VCDestination;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSelector;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.VCQueueConsumer;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.VCellTopic;


/**
 * Pins the cost of a {@link MessageProducerSessionJms}: it opens a JMS connection when it is
 * first used to send something, not when it is constructed.
 *
 * This matters because ConsumerContextJms constructs one for every message it receives and
 * hands it to the listener, and most listeners never send through it.
 */
@Tag("Fast")
@ResourceLock("activemqBrokerRegistry")
public class MessageProducerSessionJmsTest {

	private static final String BROKER_NAME = "MessageProducerSessionJmsTestBroker";
	private static final VCellQueue TEST_QUEUE = new VCellQueue("MessageProducerSessionJmsTestQueue");

	private static CountingMessagingService service;

	@BeforeAll
	public static void startBroker() throws Exception {
		service = new CountingMessagingService();
		service.startBroker();
	}

	@AfterAll
	public static void stopBroker() throws Exception {
		if (service != null) {
			try {
				service.close();
			} finally {
				service.stopBroker();
			}
		}
	}

	@Test
	public void producerSessionOpensNoConnectionUntilItIsUsed() throws Exception {
		int before = service.connectionsOpened.get();
		MessageProducerSessionJms producerSession = new MessageProducerSessionJms(service);
		try {
			assertEquals(before, service.connectionsOpened.get(),
					"constructing a producer session must not open a JMS connection");

			producerSession.createTextMessage("first use");
			assertEquals(before + 1, service.connectionsOpened.get(),
					"the first use should open exactly one connection");

			producerSession.createTextMessage("second use");
			assertEquals(before + 1, service.connectionsOpened.get(),
					"later uses should reuse the connection already open");
		} finally {
			producerSession.close();
		}
	}

	/** commit/rollback/close on a session that was never used must not open one to do nothing with. */
	@Test
	public void anUnusedProducerSessionCostsNothing() throws Exception {
		int before = service.connectionsOpened.get();
		MessageProducerSessionJms producerSession = new MessageProducerSessionJms(service);
		producerSession.commit();
		producerSession.rollback();
		producerSession.close();
		assertEquals(before, service.connectionsOpened.get(),
				"an unused producer session must never open a connection");
	}

	/** Long-lived sessions are always used, so they still open up front. */
	@Test
	public void createProducerSessionOpensEagerly() throws Exception {
		int before = service.connectionsOpened.get();
		VCMessageSession producerSession = service.createProducerSession();
		try {
			assertEquals(before + 1, service.connectionsOpened.get(),
					"a long-lived producer session should open at creation, so a broker problem surfaces there");
		} finally {
			producerSession.close();
		}
	}

	/**
	 * The regression this was written for: delivering messages to a listener that never sends
	 * anything used to cost one connection (and one temporary queue) per message.
	 */
	@Test
	public void consumerOpensNoConnectionPerMessage() throws Exception {
		int messageCount = 5;
		CountDownLatch delivered = new CountDownLatch(messageCount);

		VCQueueConsumer consumer = new VCQueueConsumer(TEST_QUEUE,
				(vcMessage, session) -> delivered.countDown(),
				null, "MessageProducerSessionJmsTest consumer", 1);
		service.addMessageConsumer(consumer);

		VCMessageSession producerSession = service.createProducerSession();
		try {
			int afterSetup = service.connectionsOpened.get();

			for (int i = 0; i < messageCount; i++) {
				producerSession.sendQueueMessage(TEST_QUEUE,
						producerSession.createTextMessage("message " + i), Boolean.FALSE, 60000L);
			}
			assertTrue(delivered.await(30, TimeUnit.SECONDS),
					"all " + messageCount + " messages should reach the listener");

			assertEquals(afterSetup, service.connectionsOpened.get(),
					"a listener that never sends must not cost a connection per message");
		} finally {
			// the consumer is left registered so service.close() shuts it down and closes its
			// connection; removeMessageConsumer only stops the thread and leaks the connection
			producerSession.close();
		}
	}

	/**
	 * Deferring the connection moved the point where a broker problem is noticed from the
	 * constructor into the send. It must still be noticed: a listener told that its send
	 * succeeded would let ConsumerContextJms commit the message it was handling.
	 */
	@Test
	public void aSendThatCannotOpenAConnectionThrows() throws Exception {
		// Its own service instance, sharing only the broker. This test deliberately breaks
		// connection creation, and doing that to the service every other test shares tore down
		// connections their temporary reply destinations live on -- a later RPC then published
		// to a deleted temp queue and waited out its whole timeout (issue #1855). failConnections
		// is per-instance, so an isolated service cannot reach the shared one.
		CountingMessagingService isolated = new CountingMessagingService();
		VCMessageSession messageBuilder = isolated.createProducerSession();
		MessageProducerSessionJms producerSession = new MessageProducerSessionJms(isolated);
		try {
			VCMessage message = messageBuilder.createTextMessage("never sent");
			isolated.failConnections = true;
			assertThrows(VCMessagingException.class,
					() -> producerSession.sendQueueMessage(TEST_QUEUE, message, Boolean.FALSE, 60000L),
					"a send that cannot open its connection must not report success");
		} finally {
			isolated.failConnections = false;
			producerSession.close();  // never opened a connection -- the send failed at createConnection
			messageBuilder.close();   // was leaked into the shared service before
			// `isolated` itself is deliberately not close()d: both its sessions are closed above and
			// it has no consumers, so close() would reclaim nothing -- it would only add its
			// unconditional 4s Thread.sleep. The one thing an instance does leave behind, the daemon
			// Timer built in the VCMessagingServiceJms constructor, is not cancelled by close() either.
		}

		// The actual regression from #1855: simulating the outage must leave the shared service
		// untouched. A send through it needs a live connection; asserting it here pins it
		// deterministically instead of relying on a later test happening to run afterwards.
		VCMessageSession sharedSession = service.createProducerSession();
		try {
			sharedSession.sendQueueMessage(new VCellQueue("MessageProducerSessionJmsTestQueue-afterOutage"),
					sharedSession.createTextMessage("still alive"), Boolean.FALSE, 60000L);
		} finally {
			sharedSession.close();
		}
	}

	/**
	 * removeMessageConsumer used to stop the polling thread without closing the consumer, so the
	 * broker went on dispatching to it: with prefetchLimit=1 a message would sit in a consumer
	 * nobody was reading and was not redelivered until the connection died.
	 */
	@Test
	public void removingAConsumerDoesNotStrandMessages() throws Exception {
		VCellQueue queue = new VCellQueue("MessageProducerSessionJmsTestStrandedQueue");
		VCQueueConsumer discarded = new VCQueueConsumer(queue, (m, s) -> { }, null, "discarded consumer", 1);
		service.addMessageConsumer(discarded);
		service.removeMessageConsumer(discarded);

		int messageCount = 3;
		CountDownLatch delivered = new CountDownLatch(messageCount);
		VCQueueConsumer replacement = new VCQueueConsumer(queue, (m, s) -> delivered.countDown(),
				null, "replacement consumer", 1);

		VCMessageSession producerSession = service.createProducerSession();
		try {
			// sent while only the removed consumer could still be registered -- with a prefetch
			// limit of one, a leaked consumer takes one of these and never gives it back
			for (int i = 0; i < messageCount; i++) {
				producerSession.sendQueueMessage(queue,
						producerSession.createTextMessage("message " + i), Boolean.FALSE, 60000L);
			}
			service.addMessageConsumer(replacement);

			assertTrue(delivered.await(20, TimeUnit.SECONDS),
					"all " + messageCount + " messages should reach the replacement consumer; a removed "
							+ "consumer must not still be holding one");
		} finally {
			producerSession.close();
		}
	}

	/**
	 * sendQueueMessage has always closed its producer in a finally; sendTopicMessage did not, so
	 * every publish left one behind. The sessions that publish (SimDataServer's data and export
	 * events, SimulationStateMachine, StatusMessage) live as long as the server, so the producers
	 * accumulated for the whole run.
	 */
	@Test
	public void sendTopicMessageDoesNotLeakProducers() throws Exception {
		ProducerCountingService counting = new ProducerCountingService();
		VCellTopic topic = new VCellTopic("MessageProducerSessionJmsTestTopic");
		VCMessageSession producerSession = counting.createProducerSession();
		try {
			for (int i = 0; i < 5; i++) {
				producerSession.sendTopicMessage(topic, producerSession.createTextMessage("message " + i));
			}
			assertEquals(0, counting.producersOpen.get(),
					"every publish must close the producer it created");
		} finally {
			producerSession.close();
		}
	}

	/**
	 * Wraps the JMS objects in proxies so producers opened and closed can be counted in-process --
	 * no broker bookkeeping, no timing, so the count is exact.
	 */
	private static final class ProducerCountingService extends VCMessagingServiceJms {
		final AtomicInteger producersOpen = new AtomicInteger();

		@Override
		public ConnectionFactory createConnectionFactory() {
			ActiveMQConnectionFactory factory =
					new ActiveMQConnectionFactory("vm://" + BROKER_NAME + "?create=false") {
				@Override
				public Connection createConnection() throws JMSException {
					return (Connection) countingProxy(Connection.class, super.createConnection());
				}
			};
			// Mirror production (VCMessagingServiceActiveMQ): without this the client answers
			// "is this temp queue deleted?" from its own advisory state and can refuse to
			// publish to a live reply queue it has not heard about yet -- issue #1863. The test
			// harness has to carry the same setting, or it exercises a configuration that no
			// longer ships. Explicitly subscribing to the advisory topic (below) still works.
			factory.setWatchTopicAdvisories(false);
			return factory;
		}

		@Override
		public MessageConsumer createConsumer(Session jmsSession, VCDestination vcDestination,
				VCMessageSelector vcSelector, int prefetchLimit) {
			throw new UnsupportedOperationException("this service only produces");
		}

		private Object countingProxy(Class<?> iface, Object target) {
			return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { iface },
					(proxy, method, args) -> {
						Object result;
						try {
							result = method.invoke(target, args);
						} catch (InvocationTargetException e) {
							throw e.getCause();
						}
						if ("createSession".equals(method.getName())) {
							return countingProxy(Session.class, result);
						}
						if ("createProducer".equals(method.getName())) {
							producersOpen.incrementAndGet();
							return countingProxy(MessageProducer.class, result);
						}
						if ("close".equals(method.getName()) && target instanceof MessageProducer) {
							producersOpen.decrementAndGet();
						}
						return result;
					});
		}
	}

	/**
	 * A producer session reused for many sends costs ONE connection, however many messages go
	 * through it (the data service relied on this until it was removed with RPC).
	 *
	 * It used to build a producer session per data event instead, and the contrast measured here
	 * is why that mattered -- createProducerSession() opens eagerly, so each event cost a whole
	 * connection. On the dev site that was 209 connections in one minute for a single user
	 * browsing simulation data.
	 */
	@Test
	public void manySendsOnOneProducerSessionCostOneConnection() throws Exception {
		VCellTopic topic = new VCellTopic("MessageProducerSessionJmsTestReuseTopic");
		int before = service.connectionsOpened.get();
		MessageProducerSessionJms shared = new MessageProducerSessionJms(service);
		try {
			for (int i = 0; i < 25; i++) {
				shared.sendTopicMessage(topic, shared.createTextMessage("event-" + i));
			}
			assertEquals(before + 1, service.connectionsOpened.get(),
					"25 sends through one producer session must open exactly one connection");
		} finally {
			shared.close();
		}

		// the pattern it replaced, for contrast: a producer session per event
		int beforePerEvent = service.connectionsOpened.get();
		for (int i = 0; i < 5; i++) {
			VCMessageSession perEvent = service.createProducerSession();
			perEvent.sendTopicMessage(topic, perEvent.createTextMessage("per-event-" + i));
			perEvent.close();
		}
		assertEquals(beforePerEvent + 5, service.connectionsOpened.get(),
				"a producer session per event costs a connection per event -- this is what was fixed");
	}

	/**
	 * A producer session is shared across threads by design -- VCPooledQueueConsumer hands one to
	 * every worker thread in SimDataServer, DatabaseServer and HtcSimulationWorker -- so its send
	 * path must tolerate that. javax.jms.Session does not: concurrent createProducer/send/commit
	 * on one session is what produced "Transaction 'TX:<id>' has not been started" (#1845), and
	 * the same shape applies to plain sends, not just RPC.
	 *
	 * Every message must arrive exactly once, and no send may fail.
	 */
	@Test
	public void concurrentSendsOnOneSharedProducerSessionAllSucceed() throws Exception {
		VCellQueue queue = new VCellQueue("MessageProducerSessionJmsTestConcurrentSend");
		int threads = 8;
		int perThread = 10;
		MessageProducerSessionJms shared = new MessageProducerSessionJms(service);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		List<String> failures = Collections.synchronizedList(new ArrayList<>());
		Set<String> delivered = Collections.synchronizedSet(new java.util.HashSet<>());
		CountDownLatch allArrived = new CountDownLatch(threads * perThread);

		VCQueueConsumer collector = new VCQueueConsumer(queue, (vcMessage, ignored) -> {
			delivered.add(vcMessage.getTextContent());
			allArrived.countDown();
		}, null, "concurrent send collector", 1);
		service.addMessageConsumer(collector);

		try {
			CountDownLatch startTogether = new CountDownLatch(1);
			List<Future<?>> done = new ArrayList<>();
			for (int t = 0; t < threads; t++) {
				final int threadIndex = t;
				done.add(pool.submit(() -> {
					try {
						startTogether.await();
						for (int i = 0; i < perThread; i++) {
							shared.sendQueueMessage(queue,
									shared.createTextMessage("t" + threadIndex + "-m" + i),
									Boolean.FALSE, 60000L);
						}
					} catch (Exception e) {
						failures.add(e.toString());
					}
					return null;
				}));
			}
			startTogether.countDown();
			for (Future<?> f : done) {
				f.get(90, TimeUnit.SECONDS);
			}

			assertTrue(failures.isEmpty(), "no concurrent send should fail, but got: " + failures);
			assertTrue(allArrived.await(60, TimeUnit.SECONDS),
					"every message must be delivered; missing " + allArrived.getCount()
							+ " of " + (threads * perThread));
			assertEquals(threads * perThread, delivered.size(),
					"each message must arrive exactly once and unmangled");
		} finally {
			pool.shutdownNow();
			service.removeMessageConsumer(collector);
			shared.close();
		}
	}

	/** An embedded-broker messaging service that counts every JMS connection opened through it. */
	private static final class CountingMessagingService extends VCMessagingServiceJms {
		final AtomicInteger connectionsOpened = new AtomicInteger();
		volatile boolean failConnections = false;
		private BrokerService broker = null;

		void startBroker() throws Exception {
			broker = new BrokerService();
			broker.setBrokerName(BROKER_NAME);   // not "localhost" -- other tests run their own vm:// broker
			broker.setPersistent(false);
			broker.setUseJmx(false);
			broker.setUseShutdownHook(false);
			broker.start();
			broker.waitUntilStarted();
		}

		void stopBroker() throws Exception {
			if (broker != null) {
				broker.stop();
				broker.waitUntilStopped();
			}
		}

		@Override
		public ConnectionFactory createConnectionFactory() {
			ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("vm://" + BROKER_NAME + "?create=false") {
				@Override
				public Connection createConnection() throws JMSException {
					if (failConnections) {
						throw new JMSException("simulated broker outage");
					}
					connectionsOpened.incrementAndGet();
					return super.createConnection();
				}
			};
			// Object messages are Java-serialized, and ActiveMQ refuses to deserialize
			// classes outside its allowlist. Only the packages this test actually puts on the
			// wire are listed -- trusting everything is what production does, and it is what
			// the standing java/unsafe-deserialization alert on VCMessageJms is about.
			factory.setTrustedPackages(Arrays.asList("java.lang", "java.util", "java.math", "cbit.vcell", "org.vcell"));
			// Mirror production (VCMessagingServiceActiveMQ): without this the client answers
			// "is this temp queue deleted?" from its own advisory state and can refuse to
			// publish to a live reply queue it has not heard about yet -- issue #1863. The test
			// harness has to carry the same setting, or it exercises a configuration that no
			// longer ships. Explicitly subscribing to the advisory topic (below) still works.
			factory.setWatchTopicAdvisories(false);
			return factory;
		}

		@Override
		public MessageConsumer createConsumer(Session jmsSession, VCDestination vcDestination,
				VCMessageSelector vcSelector, int prefetchLimit) throws JMSException {
			Destination destination = (vcDestination instanceof VCellQueue)
					? jmsSession.createQueue(vcDestination.getName())
					: jmsSession.createTopic(vcDestination.getName());
			return (vcSelector == null)
					? jmsSession.createConsumer(destination)
					: jmsSession.createConsumer(destination, vcSelector.getSelectionString());
		}
	}
}
