package cbit.vcell.message.server.workerevent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.jms.Connection;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.SimpleMessagingDelegate;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCQueueConsumer;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.http.VCMessagingServiceWorkerEventHttp;
import cbit.vcell.message.jms.activeMQ.VCMessagingServiceActiveMQ;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.messages.WorkerEventMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * The worker-event proxy end to end on a real Artemis broker: a solver-shaped POST and the batch side's HTTP sender each
 * produce a worker event that sched's own consumer (VCMessagingServiceActiveMQ, OpenWire, as in sched's sim
 * connection) reads and decodes, and what the proxy refuses never reaches the queue.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class WorkerEventProxyArtemisTest {

	private static final String IMAGE = "quay.io/artemiscloud/activemq-artemis-broker:1.0.25";

	private static GenericContainer<?> artemis;
	private static Connection proxyConnection;
	private static WorkerEventProxy proxy;
	private static VCMessagingServiceActiveMQ sched;
	private static final BlockingQueue<VCMessage> rawMessages = new LinkedBlockingQueue<>();
	private static final BlockingQueue<WorkerEvent> events = new LinkedBlockingQueue<>();
	private static final HttpClient http = HttpClient.newHttpClient();

	@BeforeAll
	public static void start() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker for the Artemis broker container");
		artemis = new GenericContainer<>(IMAGE)
				.withExposedPorts(61616)
				.withEnv("AMQ_USER", "guest")
				.withEnv("AMQ_PASSWORD", "guest")
				.waitingFor(Wait.forListeningPort());
		artemis.start();
		System.setProperty(PropertyLoader.jmsBlobMessageUseMongo, "false");

		proxyConnection = WorkerEventProxy.connect(artemis.getHost(), artemis.getMappedPort(61616));
		proxy = new WorkerEventProxy(proxyConnection, 0);
		proxy.start();

		sched = new VCMessagingServiceActiveMQ();
		sched.setConfiguration(new SimpleMessagingDelegate(), artemis.getHost(), artemis.getMappedPort(61616));
		WorkerEventMessage.UserResolver users = name -> new User(name, new KeyValue("17"));
		sched.addMessageConsumer(new VCQueueConsumer(VCellQueue.WorkerEventQueue, (VCMessage message, VCMessageSession session) -> {
			rawMessages.add(message);
			try {
				events.add(new WorkerEventMessage(users, message).getWorkerEvent());
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}, null, "test worker event consumer", MessageConstants.PREFETCH_LIMIT_WORKER_EVENT));
	}

	@AfterAll
	public static void stop() throws Exception {
		if (proxy != null) proxy.stop();
		if (sched != null) sched.close();
		if (proxyConnection != null) proxyConnection.close();
		if (artemis != null) artemis.stop();
		System.clearProperty(PropertyLoader.jmsBlobMessageUseMongo);
	}

	private static String url(String query) {
		return "http://127.0.0.1:" + proxy.port() + "/api/message/workerEvent" + query;
	}

	/** A POST as vcell-messaging's CurlProxy::sendStatus makes it: everything in the query, an empty body, admin:admin. */
	private static int postLikeTheSolver(String query) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url(query)))
				.header("Authorization", "Basic " + Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8)))
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(""))
				.build();
		return http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
	}

	private static WorkerEvent nextEvent() throws InterruptedException {
		WorkerEvent event = events.poll(20, TimeUnit.SECONDS);
		assertNotNull(event, "no worker event reached the consumer");
		return event;
	}

	private static final String SOLVER_PREFIX = "?type=queue&JMSPriority=5&JMSTimeToLive=600000&JMSDeliveryMode=nonpersistent"
			+ "&MessageType=WorkerEvent&UserName=schaff&HostName=node7&SimKey=274514696&TaskID=3&JobIndex=1";

	@Test
	public void aSolverProgressPostReachesSched() throws Exception {
		events.clear(); rawMessages.clear();
		assertEquals(200, postLikeTheSolver(SOLVER_PREFIX + "&WorkerEvent_Status=1001&WorkerEvent_Progress=0.4&WorkerEvent_TimePoint=2"));
		WorkerEvent event = nextEvent();
		assertEquals(WorkerEvent.JOB_PROGRESS, event.getEventTypeID());
		assertEquals("schaff", event.getUserName());
		assertEquals("node7", event.getHostName());
		assertEquals(new KeyValue("274514696"), event.getVCSimulationDataIdentifier().getSimulationKey());
		assertEquals(3, event.getTaskID());
		assertEquals(1, event.getJobIndex());
		assertEquals(0.4, event.getProgress());
		assertEquals(2.0, event.getTimePoint());
	}

	@Test
	public void aSolverFailureKeepsItsEscapedText() throws Exception {
		events.clear(); rawMessages.clear();
		// curl_easy_escape's output for "solver failed: x=1&y=2 (step 40)"
		assertEquals(200, postLikeTheSolver(SOLVER_PREFIX + "&WorkerEvent_Status=1002"
				+ "&WorkerEvent_StatusMsg=solver%20failed%3A%20x%3D1%26y%3D2%20%28step%2040%29&WorkerEvent_Progress=0&WorkerEvent_TimePoint=0"));
		WorkerEvent event = nextEvent();
		assertEquals(WorkerEvent.JOB_FAILURE, event.getEventTypeID());
		assertEquals("solver failed: x=1&y=2 (step 40)", event.getSimulationMessage().getDisplayMessage());
	}

	@Test
	public void theBatchSidesHttpSenderReachesSchedIntact() throws Exception {
		events.clear(); rawMessages.clear();
		VCMessagingServiceWorkerEventHttp batch = new VCMessagingServiceWorkerEventHttp();
		batch.setConfiguration(null, "127.0.0.1", proxy.port());
		VCSimulationIdentifier simId = new VCSimulationIdentifier(new KeyValue("274514696"), new User("schaff", new KeyValue("17")));
		SimulationMessage failure = SimulationMessage.solverAborted("line 1\nline 2 | x=1&y=2 ü");
		WorkerEvent sentEvent = new WorkerEvent(WorkerEvent.JOB_FAILURE, "test", simId, 2, "node7", 3, null, null, failure);
		VCMessageSession session = batch.createProducerSession();
		VCMessage message = session.createObjectMessage(sentEvent);
		message.setStringProperty("MessageType", MessageConstants.MESSAGE_TYPE_WORKEREVENT_VALUE);
		session.sendQueueMessage(VCellQueue.WorkerEventQueue, message, true, null);

		WorkerEvent event = nextEvent();
		assertEquals(WorkerEvent.JOB_FAILURE, event.getEventTypeID());
		assertEquals(2, event.getJobIndex());
		assertEquals(3, event.getTaskID());
		assertEquals(failure.getDetailedState(), event.getSimulationMessage().getDetailedState());
		assertEquals("line 1\nline 2 | x=1&y=2 ü", event.getSimulationMessage().getDisplayMessage());

		WorkerEventMessage.sendAlternateCompleted(session, "test", simId, "node7", 0, 4);
		WorkerEvent completed = nextEvent();
		assertEquals(WorkerEvent.JOB_COMPLETED, completed.getEventTypeID());
		assertEquals(4, completed.getTaskID());
	}

	@Test
	public void onlyWorkerEventPropertiesAreForwarded() throws Exception {
		events.clear(); rawMessages.clear();
		assertEquals(200, postLikeTheSolver(SOLVER_PREFIX + "&WorkerEvent_Status=1001&WorkerEvent_Progress=0.5&Injected=1&JMSType=x"));
		nextEvent();
		VCMessage raw = rawMessages.poll(5, TimeUnit.SECONDS);
		assertNotNull(raw);
		assertFalse(raw.propertyExists("Injected"));
		assertFalse(raw.propertyExists("type"));
	}

	@Test
	public void whatIsNotAWorkerEventIsRefusedAndNeverQueued() throws Exception {
		events.clear(); rawMessages.clear();
		assertEquals(400, postLikeTheSolver("?MessageType=SimJob&UserName=schaff&SimKey=1&TaskID=0&JobIndex=0&WorkerEvent_Status=1001"));
		assertEquals(400, postLikeTheSolver("?MessageType=WorkerEvent&UserName=schaff&TaskID=0&JobIndex=0&WorkerEvent_Status=1001"));
		assertEquals(400, postLikeTheSolver("?MessageType=WorkerEvent&UserName=schaff&SimKey=abc&TaskID=0&JobIndex=0&WorkerEvent_Status=1001"));
		assertEquals(400, postLikeTheSolver(SOLVER_PREFIX + "&WorkerEvent_Status=1001&JMSDeliveryMode=sometimes"));
		assertEquals(405, http.send(HttpRequest.newBuilder(URI.create(url(SOLVER_PREFIX))).GET().build(),
				HttpResponse.BodyHandlers.ofString()).statusCode());
		HttpRequest huge = HttpRequest.newBuilder(URI.create(url("")))
				.POST(HttpRequest.BodyPublishers.ofString("MessageType=WorkerEvent&x=" + "a".repeat(70_000))).build();
		assertEquals(413, http.send(huge, HttpResponse.BodyHandlers.ofString()).statusCode());
		assertNull(events.poll(3, TimeUnit.SECONDS), "a refused request put something on the queue");
	}

	@Test
	public void healthAnswers() throws Exception {
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + proxy.port() + "/health")).build(),
				HttpResponse.BodyHandlers.ofString());
		assertEquals(200, response.statusCode());
	}
}
