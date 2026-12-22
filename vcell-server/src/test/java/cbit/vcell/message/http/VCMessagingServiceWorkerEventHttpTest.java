package cbit.vcell.message.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import com.sun.net.httpserver.HttpServer;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.messages.WorkerEventMessage;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/** The batch side's HTTP sender against a stub endpoint: what it posts, its retries, and what it refuses. */
@Tag("Fast")
public class VCMessagingServiceWorkerEventHttpTest {

	private HttpServer server;
	private final List<Map<String, String>> received = new CopyOnWriteArrayList<>();
	private final AtomicInteger failuresToSend = new AtomicInteger();
	private VCMessagingServiceWorkerEventHttp service;

	@BeforeEach
	public void startStub() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext(WorkerEventForm.PATH, exchange -> {
			Map<String, String> form = new LinkedHashMap<>();
			WorkerEventForm.parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), form);
			int status = failuresToSend.getAndUpdate(n -> Math.max(0, n - 1)) > 0 ? 503 : 200;
			if (status == 200) {
				received.add(form);
			}
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});
		server.start();
		service = new VCMessagingServiceWorkerEventHttp();
		service.setConfiguration(null, "127.0.0.1", server.getAddress().getPort());
		service.retryDelayMS = 1;
	}

	@AfterEach
	public void stopStub() {
		server.stop(0);
	}

	private static WorkerEvent failure(String text) {
		VCSimulationIdentifier simId = new VCSimulationIdentifier(new KeyValue("274514696"), new User("schaff", new KeyValue("17")));
		return new WorkerEvent(WorkerEvent.JOB_FAILURE, "test", simId, 2, "node7", 3, null, null, SimulationMessage.workerFailure(text));
	}

	private static void send(VCMessageSession session, WorkerEvent event) throws VCMessagingException {
		VCMessage message = session.createObjectMessage(event);
		message.setStringProperty("MessageType", MessageConstants.MESSAGE_TYPE_WORKEREVENT_VALUE);
		session.sendQueueMessage(VCellQueue.WorkerEventQueue, message, true, null);
	}

	@Test
	public void aWorkerEventIsPostedAsTheSolversForm() throws Exception {
		send(service.createProducerSession(), failure("line 1\nline 2 | x=1&y=2 ü"));
		assertEquals(1, received.size());
		Map<String, String> form = received.get(0);
		assertEquals("WorkerEvent", form.get("MessageType"));
		assertEquals("schaff", form.get("UserName"));
		assertEquals("node7", form.get("HostName"));
		assertEquals("274514696", form.get("SimKey"));
		assertEquals("3", form.get("TaskID"));
		assertEquals("2", form.get("JobIndex"));
		assertEquals(Integer.toString(WorkerEvent.JOB_FAILURE), form.get("WorkerEvent_Status"));
		assertEquals("WORKEREVENT_FAILURE|line 1\nline 2 | x=1&y=2 ü", form.get("WorkerEvent_StatusMsg"));
		assertEquals("persistent", form.get("JMSDeliveryMode"));
	}

	@Test
	public void wellKnownSenderHelpersWorkUnchanged() throws Exception {
		VCSimulationIdentifier simId = new VCSimulationIdentifier(new KeyValue("274514696"), new User("schaff", new KeyValue("17")));
		WorkerEventMessage.sendAlternateCompleted(service.createProducerSession(), "test", simId, "node7", 0, 1);
		assertEquals(Integer.toString(WorkerEvent.JOB_COMPLETED), received.get(0).get("WorkerEvent_Status"));
	}

	@Test
	public void aTransientFailureIsRetried() throws Exception {
		failuresToSend.set(2);
		send(service.createProducerSession(), failure("x"));
		assertEquals(1, received.size(), "the third attempt gets through");
	}

	@Test
	public void aLastingFailureIsReported() {
		failuresToSend.set(VCMessagingServiceWorkerEventHttp.ATTEMPTS);
		VCMessagingException e = assertThrows(VCMessagingException.class, () -> send(service.createProducerSession(), failure("x")));
		assertTrue(e.getMessage().contains("HTTP 503"), e.getMessage());
		assertEquals(0, received.size());
	}

	@Test
	public void onlyWorkerEventsAreSent() {
		VCMessageSession session = service.createProducerSession();
		assertThrows(VCMessagingException.class,
				() -> session.sendQueueMessage(VCellQueue.SimJobQueue, session.createObjectMessage(failure("x")), true, null));
		assertThrows(VCMessagingException.class,
				() -> session.sendQueueMessage(VCellQueue.WorkerEventQueue, session.createObjectMessage("not an event"), true, null));
		assertThrows(VCMessagingException.class,
				() -> session.sendTopicMessage(VCellTopic.ServiceControlTopic, session.createObjectMessage(failure("x"))));
		assertEquals(0, received.size());
	}
}
