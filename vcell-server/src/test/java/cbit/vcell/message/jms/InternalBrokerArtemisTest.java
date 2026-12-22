package cbit.vcell.message.jms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import cbit.vcell.message.SimpleMessagingDelegate;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCQueueConsumer;
import cbit.vcell.message.VCTopicConsumer;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.messages.SimulationTaskMessage;
import cbit.vcell.message.server.batch.sim.HtcSimulationWorker;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XmlHelper;

/**
 * sched and submit's int traffic on the broker {@link InternalBroker} picks by default, Artemis, against a real
 * broker: the {@code simJob} queue as sched sends it ({@link SimulationTaskMessage#sendSimulationTask}) and submit
 * consumes it ({@link HtcSimulationWorker#jobSelector()}), and the serialized objects sched publishes on
 * {@code clientStatus}, including the BLOB offload for a large one.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class InternalBrokerArtemisTest {

	private static final String IMAGE = "quay.io/artemiscloud/activemq-artemis-broker:1.0.25";
	private static final String SIMTASK_FIXTURE = "slurm_fixtures/cvode/SimID_274630682_0__0.simtask.xml";

	private static final String MONGO_IMAGE = "mongo:6.0.5";   // the sites run MongoDB 6.0.5
	private static final String MONGO_DB = "vcell_jms_blob_test";

	private static GenericContainer<?> artemis;
	private static GenericContainer<?> mongo;
	/** sched's side and submit's side: separate services, as in the two pods. */
	private static VCMessagingServiceJms sched;
	private static VCMessagingServiceJms submit;
	private static java.io.File blobDir;

	private final List<Runnable> cleanup = new CopyOnWriteArrayList<>();

	@BeforeAll
	public static void startBroker() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
				"needs Docker for the Artemis broker container");
		artemis = new GenericContainer<>(IMAGE)
				.withExposedPorts(61616)
				.withEnv("AMQ_USER", "guest")
				.withEnv("AMQ_PASSWORD", "guest")
				.waitingFor(Wait.forListeningPort());
		artemis.start();
		mongo = new GenericContainer<>(MONGO_IMAGE)
				.withExposedPorts(27017)
				.waitingFor(Wait.forListeningPort());
		mongo.start();
		System.setProperty(PropertyLoader.mongodbHostInternal, mongo.getHost());
		System.setProperty(PropertyLoader.mongodbPortInternal, String.valueOf(mongo.getMappedPort(27017)));
		System.setProperty(PropertyLoader.mongodbDatabase, MONGO_DB);
		resetMongoDriver();   // the driver is a singleton that reads these once

		blobDir = Files.createTempDirectory("jms-blob").toFile();
		System.clearProperty(PropertyLoader.jmsIntBroker);   // the default
		System.setProperty(PropertyLoader.jmsArtemisHostInternal, artemis.getHost());
		System.setProperty(PropertyLoader.jmsArtemisPortInternal, String.valueOf(artemis.getMappedPort(61616)));
		System.setProperty(PropertyLoader.jmsBlobMessageUseMongo, "false");
		System.setProperty(PropertyLoader.jmsBlobMessageTempDir, blobDir.getAbsolutePath());

		// not long-lived: a test must not exit the JVM when the container stops
		sched = InternalBroker.create(InternalBroker.configured(), "sched", new SimpleMessagingDelegate(), false);
		submit = InternalBroker.create(InternalBroker.configured(), "submit", new SimpleMessagingDelegate(), false);
	}

	@AfterAll
	public static void stopBroker() {
		for (VCMessagingServiceJms s : new VCMessagingServiceJms[] { sched, submit }) {
			try {
				if (s != null) s.close();
			} catch (Exception e) {
				// closing on the way out
			}
		}
		if (artemis != null) {
			artemis.stop();
		}
		if (mongo != null) {
			mongo.stop();
		}
		resetMongoDriver();
		for (String p : new String[] { PropertyLoader.jmsArtemisHostInternal, PropertyLoader.jmsArtemisPortInternal,
				PropertyLoader.jmsBlobMessageUseMongo, PropertyLoader.jmsBlobMessageTempDir, PropertyLoader.jmsBlobMessageMinSize,
				PropertyLoader.mongodbHostInternal, PropertyLoader.mongodbPortInternal, PropertyLoader.mongodbDatabase }) {
			System.clearProperty(p);
		}
	}

	@AfterEach
	public void runCleanup() {
		cleanup.forEach(Runnable::run);
		cleanup.clear();
		System.clearProperty(PropertyLoader.jmsBlobMessageMinSize);
		System.setProperty(PropertyLoader.jmsBlobMessageUseMongo, "false");
	}

	@Test
	public void theDefaultIsArtemis() {
		assertTrue(sched instanceof cbit.vcell.message.jms.artemis.VCMessagingServiceArtemis);
		assertTrue(submit instanceof cbit.vcell.message.jms.artemis.VCMessagingServiceArtemis);
	}

	/** A job sched dispatches reaches submit's simJob consumer, and its task parses back the same. */
	@Test
	public void aDispatchedSimulationTaskReachesSubmit() throws Exception {
		String xml = fixture();
		SimulationTask sent = XmlHelper.XMLToSimTask(xml);
		BlockingQueue<SimulationTask> received = consumeSimJobs(HtcSimulationWorker.jobSelector());

		send(new SimulationTaskMessage(sent));

		SimulationTask got = received.poll(30, TimeUnit.SECONDS);
		assertNotNull(got, "submit's consumer should receive the task sched dispatched");
		assertEquals(sent.getSimKey(), got.getSimKey());
		assertEquals(sent.getSimulationJob().getJobIndex(), got.getSimulationJob().getJobIndex());
		assertEquals(sent.getTaskID(), got.getTaskID());
		assertEquals(XmlHelper.simTaskToXML(sent), XmlHelper.simTaskToXML(got), "the task round-trips unchanged");
	}

	/** sched's dispatch message carries the 50-minute time to live, so the broker drops it before sched fails the job. */
	@Test
	public void aDispatchedSimulationTaskExpiresBeforeSchedFailsIt() throws Exception {
		long ttl = SimulationTaskMessage.TIME_TO_LIVE_MS;
		assertEquals(50L * MessageConstants.MINUTE_IN_MS, ttl);
		assertTrue(ttl <= MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS - 10L * MessageConstants.MINUTE_IN_MS,
				"at least 10 minutes before sched's never-submitted timeout");

		BlockingQueue<Long> expirations = new LinkedBlockingQueue<>();
		VCQueueConsumer consumer = new VCQueueConsumer(VCellQueue.SimJobQueue, (m, s) -> {
			try {
				javax.jms.Message jms = ((VCMessageJms) m).getJmsMessage();
				expirations.add(jms.getJMSExpiration() - jms.getJMSTimestamp());
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}, submit.createSelector(HtcSimulationWorker.jobSelector()), "test simJob ttl", MessageConstants.PREFETCH_LIMIT_SIM_JOB_HTC);
		submit.addMessageConsumer(consumer);
		cleanup.add(() -> submit.removeMessageConsumer(consumer));

		send(new SimulationTaskMessage(XmlHelper.XMLToSimTask(fixture())));

		Long lifetime = expirations.poll(30, TimeUnit.SECONDS);
		assertNotNull(lifetime, "the job should arrive");
		assertEquals(ttl, lifetime.longValue(), "expiration = send time + TIME_TO_LIVE_MS");
	}

	/** A dispatch message nobody took before it expired is never delivered: a late submit cannot sbatch a failed job. */
	@Test
	public void anExpiredDispatchIsNeverDelivered() throws Exception {
		VCMessageSession session = sched.createProducerSession();
		try {
			new SimulationTaskMessage(XmlHelper.XMLToSimTask(fixture())).sendSimulationTask(session, 1_000L);
		} finally {
			session.close();
		}
		Thread.sleep(3_000);   // no consumer yet: it expires on the queue

		BlockingQueue<SimulationTask> received = consumeSimJobs(HtcSimulationWorker.jobSelector());
		assertEquals(null, received.poll(5, TimeUnit.SECONDS), "an expired dispatch must not reach submit");
	}

	/** The selector filters on Artemis: a consumer selecting another message type does not take the job. */
	@Test
	public void aConsumerWithAnotherSelectorDoesNotTakeTheJob() throws Exception {
		BlockingQueue<SimulationTask> other = consumeSimJobs(
				"(" + VCMessagingConstants.MESSAGE_TYPE_PROPERTY + "='" + MessageConstants.MESSAGE_TYPE_STOPSIMULATION_VALUE + "')");

		send(new SimulationTaskMessage(XmlHelper.XMLToSimTask(fixture())));

		assertEquals(null, other.poll(3, TimeUnit.SECONDS), "a non-matching selector must not receive the job");
		// the job is still on the queue: submit's real selector takes it (and leaves the queue empty for the next test)
		BlockingQueue<SimulationTask> real = consumeSimJobs(HtcSimulationWorker.jobSelector());
		assertNotNull(real.poll(30, TimeUnit.SECONDS), "the job waited on simJob for a matching consumer");
	}

	/** A large task (Artemis stores messages over ~100 KB as large messages) arrives intact. */
	@Test
	public void aLargeTaskArrivesIntact() throws Exception {
		StringBuilder big = new StringBuilder(fixture());
		// pad inside a comment so the XML still parses: about 4 MB
		String pad = "<!-- " + "x".repeat(4 * 1024 * 1024) + " -->";
		big.insert(big.indexOf("?>") + 2, pad);
		BlockingQueue<String> received = new LinkedBlockingQueue<>();
		VCQueueConsumer consumer = new VCQueueConsumer(VCellQueue.SimJobQueue,
				(m, s) -> received.add(m.getTextContent()), submit.createSelector(HtcSimulationWorker.jobSelector()),
				"test large simJob", MessageConstants.PREFETCH_LIMIT_SIM_JOB_HTC);
		submit.addMessageConsumer(consumer);
		cleanup.add(() -> submit.removeMessageConsumer(consumer));

		VCMessageSession session = sched.createProducerSession();
		cleanup.add(session::close);
		VCMessage message = session.createTextMessage(big.toString());
		message.setStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY, MessageConstants.MESSAGE_TYPE_SIMULATION_JOB_VALUE);
		session.sendQueueMessage(VCellQueue.SimJobQueue, message, true, null);

		String got = received.poll(60, TimeUnit.SECONDS);
		assertNotNull(got, "a 4 MB task should arrive");
		assertEquals(big.length(), got.length());
		assertEquals(big.toString(), got);
	}

	/**
	 * sched publishes serialized objects on clientStatus; they cross Artemis over OpenWire and deserialize, both
	 * inline and through the BLOB offload a large one takes (the body in a file, only properties on the broker).
	 */
	@Test
	public void serializedObjectsCrossArtemisInlineAndAsBlobs() throws Exception {
		SimulationTask task = XmlHelper.XMLToSimTask(fixture());
		BlockingQueue<Object> received = new LinkedBlockingQueue<>();
		VCTopicConsumer subscriber = new VCTopicConsumer(VCellTopic.ClientStatusTopic,
				(m, s) -> received.add(m.getObjectContent()), null, "test clientStatus", 1);
		submit.addMessageConsumer(subscriber);
		cleanup.add(() -> submit.removeMessageConsumer(subscriber));
		Thread.sleep(1000);   // a topic delivers only to subscribers already registered

		VCMessageSession session = sched.createProducerSession();
		cleanup.add(session::close);

		System.setProperty(PropertyLoader.jmsBlobMessageMinSize, String.valueOf(100_000_000));   // inline
		session.sendTopicMessage(VCellTopic.ClientStatusTopic, session.createObjectMessage(task));
		Object inline = received.poll(30, TimeUnit.SECONDS);
		assertTrue(inline instanceof SimulationTask, "inline: " + inline);
		assertEquals(task.getSimKey(), ((SimulationTask) inline).getSimKey());

		System.setProperty(PropertyLoader.jmsBlobMessageMinSize, "1");   // every object through the BLOB file
		session.sendTopicMessage(VCellTopic.ClientStatusTopic, session.createObjectMessage(task));
		Object blob = received.poll(30, TimeUnit.SECONDS);
		assertTrue(blob instanceof SimulationTask, "blob: " + blob);
		assertEquals(task.getSimKey(), ((SimulationTask) blob).getSimKey());
	}

	/**
	 * The production BLOB path on Artemis: an object over {@code vcell.jms.blobMessageMinSize} (100000 in the image)
	 * with {@code vcell.jms.blobMessageUseMongo=true} (set by the service entrypoint) goes to MongoDB GridFS, and the
	 * message on the broker carries only its object id. The consumer reads it back and, once its transaction commits,
	 * deletes it from GridFS ({@link VCMessageJms#removeBlobFile()}).
	 *
	 * <p>On the real {@code simJob} path sched sends the task as XML text ({@link SimulationTaskMessage}), which never
	 * takes this path; ObjectMessages (clientStatus's job status, worker events) do. This sends a SimulationTask
	 * object on simJob so the offload is exercised on the queue and broker sched and submit now share.
	 */
	@Test
	public void aLargeObjectGoesThroughGridFsAndIsRemovedAfterTheRead() throws Exception {
		System.setProperty(PropertyLoader.jmsBlobMessageUseMongo, "true");
		System.setProperty(PropertyLoader.jmsBlobMessageMinSize, "100000");
		SimulationTask task = XmlHelper.XMLToSimTask(fixture());
		java.io.Serializable payload = new java.util.ArrayList<Object>(java.util.List.of(task, "y".repeat(300_000)));   // over the threshold

		VCMessageSession session = sched.createProducerSession();
		cleanup.add(session::close);
		VCMessage message = session.createObjectMessage(payload);
		message.setStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY, MessageConstants.MESSAGE_TYPE_SIMULATION_JOB_VALUE);
		session.sendQueueMessage(VCellQueue.SimJobQueue, message, true, null);

		// (a) on the broker: the object id and no payload; the payload is in GridFS
		javax.jms.Message onBroker = ((VCMessageJms) message).getJmsMessage();
		String objectIdHex = onBroker.getStringProperty(VCMessageJms.BLOB_MESSAGE_MONGODB_OBJECTID);
		assertNotNull(objectIdHex, "the message names its GridFS object");
		assertEquals(VCMessageJms.BLOB_MESSAGE_PERSISTENCE_TYPE_MONGODB, onBroker.getStringProperty(VCMessageJms.BLOB_MESSAGE_PERSISTENCE_TYPE));
		assertEquals("emptyObject", ((javax.jms.ObjectMessage) onBroker).getObject(), "no payload on the broker");
		org.bson.types.ObjectId objectId = new org.bson.types.ObjectId(objectIdHex);
		assertTrue(inGridFs(objectId), "stored in GridFS before anyone reads it");

		// (b) the consumer reads it back whole
		BlockingQueue<Object> received = new LinkedBlockingQueue<>();
		BlockingQueue<String> receivedIds = new LinkedBlockingQueue<>();
		VCQueueConsumer consumer = new VCQueueConsumer(VCellQueue.SimJobQueue, (m, s) -> {
			if (m.propertyExists(VCMessageJms.BLOB_MESSAGE_MONGODB_OBJECTID)) {
				receivedIds.add(m.getStringProperty(VCMessageJms.BLOB_MESSAGE_MONGODB_OBJECTID));
			}
			received.add(m.getObjectContent());
		}, submit.createSelector(HtcSimulationWorker.jobSelector()), "test gridfs simJob", MessageConstants.PREFETCH_LIMIT_SIM_JOB_HTC);
		submit.addMessageConsumer(consumer);
		cleanup.add(() -> submit.removeMessageConsumer(consumer));

		Object got = received.poll(30, TimeUnit.SECONDS);
		assertNotNull(got, "the consumer receives it");
		assertEquals(objectIdHex, receivedIds.poll(1, TimeUnit.SECONDS), "it arrived through GridFS");
		SimulationTask gotTask = (SimulationTask) ((java.util.List<?>) got).get(0);
		assertEquals(XmlHelper.simTaskToXML(task), XmlHelper.simTaskToXML(gotTask), "the task round-trips unchanged");
		assertEquals(300_000, ((String) ((java.util.List<?>) got).get(1)).length());

		// (c) removed from GridFS after the read (after the consumer's commit)
		long deadline = System.currentTimeMillis() + 15_000;
		while (inGridFs(objectId) && System.currentTimeMillis() < deadline) {
			Thread.sleep(200);
		}
		assertTrue(!inGridFs(objectId), "the GridFS object is deleted once the message is consumed");
	}

	private static boolean inGridFs(org.bson.types.ObjectId objectId) {
		try (com.mongodb.client.MongoClient client = com.mongodb.client.MongoClients.create(
				"mongodb://" + mongo.getHost() + ":" + mongo.getMappedPort(27017))) {
			return com.mongodb.client.gridfs.GridFSBuckets.create(client.getDatabase(MONGO_DB))
					.find(com.mongodb.client.model.Filters.eq("_id", objectId)).first() != null;
		}
	}

	/** VCMongoDbDriver is a process-wide singleton that reads its database and host once; start it fresh. */
	private static void resetMongoDriver() {
		try {
			java.lang.reflect.Field f = cbit.vcell.mongodb.VCMongoDbDriver.class.getDeclaredField("mongoDriverSingleton");
			f.setAccessible(true);
			f.set(null, null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private BlockingQueue<SimulationTask> consumeSimJobs(String selector) {
		BlockingQueue<SimulationTask> received = new LinkedBlockingQueue<>();
		VCQueueConsumer consumer = new VCQueueConsumer(VCellQueue.SimJobQueue, (m, s) -> {
			try {
				received.add(new SimulationTaskMessage(m).getSimulationTask());
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}, submit.createSelector(selector), "test simJob", MessageConstants.PREFETCH_LIMIT_SIM_JOB_HTC);
		submit.addMessageConsumer(consumer);
		cleanup.add(() -> submit.removeMessageConsumer(consumer));
		return received;
	}

	private void send(SimulationTaskMessage message) throws Exception {
		VCMessageSession session = sched.createProducerSession();
		try {
			message.sendSimulationTask(session);
		} finally {
			session.close();
		}
	}

	private static String fixture() throws Exception {
		try (InputStream in = InternalBrokerArtemisTest.class.getClassLoader().getResourceAsStream(SIMTASK_FIXTURE)) {
			assertNotNull(in, SIMTASK_FIXTURE);
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
				return reader.lines().collect(Collectors.joining("\n"));
			}
		}
	}
}
