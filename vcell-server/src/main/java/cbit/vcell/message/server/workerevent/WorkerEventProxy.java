package cbit.vcell.message.server.workerevent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import javax.jms.Connection;
import javax.jms.DeliveryMode;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageProducer;
import javax.jms.Queue;
import javax.jms.Session;

import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.http.WorkerEventForm;
import cbit.vcell.message.jms.JmsFailoverWatchdog;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.resource.EnvironmentConfigProvider;
import cbit.vcell.resource.PropertyLoader;

/**
 * Accepts the worker events batch jobs post over HTTP and puts each one on Artemis's {@code workerEvent} queue, where
 * sched reads it. It stands in for ActiveMQ Classic's REST servlet, which the native solvers (vcell-messaging) have
 * always posted to on {@code activemqsim}, so that broker can go: the solvers need only a new port in their input file.
 *
 * <p>The contract is the one the solvers use: {@code POST /api/message/workerEvent} with the event in the query (the
 * solvers) or a form body (the Java side, {@code VCMessagingServiceWorkerEventHttp}), {@link WorkerEventForm}. The
 * message is a JMS message with no body whose properties are the event's, as strings, which is what the REST servlet
 * made of them; sched reads them with the JMS property conversions. Only {@link WorkerEventForm#PROPERTIES} are
 * forwarded, the credentials the solvers send are ignored, and nothing is ever read back from a queue, so a caller
 * can do exactly one thing: put a worker event on one queue. Answers: 200 sent, 400 not a worker event, 405 not a
 * POST, 413 more than 64 KB, 503 the broker did not take it (the solvers log the failure; the Java side retries).
 * {@code GET /health} answers 200.
 *
 * <p>Settings: {@code vcell.workerEventProxy.port} (default 8080), {@code vcell.jms.artemis.host.internal} /
 * {@code .port.internal}. A send waits at most {@link #SEND_TIMEOUT_MS} for the broker; if the connection gives up for
 * good the process exits so Kubernetes restarts it. See {@code docs/MESSAGING.md} §2b.
 */
public final class WorkerEventProxy {

	private static final Logger lg = LogManager.getLogger(WorkerEventProxy.class);

	static final int MAX_BODY_BYTES = 64 * 1024;
	static final long SEND_TIMEOUT_MS = 10_000;
	static final long SUMMARY_INTERVAL_MINUTES = 10;

	private final Connection connection;
	private final HttpServer server;
	private final ExecutorService httpThreads = Executors.newFixedThreadPool(8);
	private final ScheduledExecutorService summary = Executors.newSingleThreadScheduledExecutor();
	private final AtomicLong sent = new AtomicLong();
	private final AtomicLong refused = new AtomicLong();
	private final AtomicLong failed = new AtomicLong();

	private Session session;
	private MessageProducer producer;
	private Queue queue;

	WorkerEventProxy(Connection connection, int port) throws IOException {
		this.connection = connection;
		this.server = HttpServer.create(new InetSocketAddress(port), 128);
		server.createContext(WorkerEventForm.PATH, this::handleEvent);
		server.createContext("/health", this::handleHealth);
		server.setExecutor(httpThreads);
	}

	static String brokerUrl(String host, int port) {
		// as VCMessagingServiceArtemis, plus a send timeout: an HTTP caller must not wait out a broker restart
		return "failover:(tcp://" + host + ":" + port + ")"
				+ "?maxReconnectAttempts=20"
				+ "&startupMaxReconnectAttempts=-1"
				+ "&useExponentialBackOff=true"
				+ "&initialReconnectDelay=1000"
				+ "&maxReconnectDelay=30000"
				+ "&timeout=" + SEND_TIMEOUT_MS;
	}

	void start() {
		server.start();
		summary.scheduleAtFixedRate(this::logSummary, SUMMARY_INTERVAL_MINUTES, SUMMARY_INTERVAL_MINUTES, TimeUnit.MINUTES);
	}

	int port() {
		return server.getAddress().getPort();
	}

	void stop() {
		server.stop(0);
		httpThreads.shutdownNow();
		summary.shutdownNow();
		synchronized (this) {
			closeSession();
		}
	}

	private void logSummary() {
		long s = sent.getAndSet(0), r = refused.getAndSet(0), f = failed.getAndSet(0);
		lg.info("last {} minutes: {} worker events sent, {} refused, {} failed", SUMMARY_INTERVAL_MINUTES, s, r, f);
	}

	private void handleHealth(HttpExchange exchange) throws IOException {
		respond(exchange, 200, "ok");
	}

	private void handleEvent(HttpExchange exchange) throws IOException {
		try {
			if (!"POST".equals(exchange.getRequestMethod())) {
				respond(exchange, 405, "POST a worker event");
				return;
			}
			if (!WorkerEventForm.PATH.equals(exchange.getRequestURI().getPath())) {
				respond(exchange, 404, "not found");
				return;
			}
			byte[] body = readBody(exchange.getRequestBody());
			if (body == null) {
				respond(exchange, 413, "more than " + MAX_BODY_BYTES + " bytes");
				refused.incrementAndGet();
				return;
			}
			Map<String, String> form = new LinkedHashMap<>();
			try {
				WorkerEventForm.parse(exchange.getRequestURI().getRawQuery(), form);
				WorkerEventForm.parse(new String(body, StandardCharsets.UTF_8), form);
			} catch (IllegalArgumentException e) {
				refused.incrementAndGet();
				respond(exchange, 400, "malformed form: " + e.getMessage());
				return;
			}
			String problem = validate(form);
			if (problem != null) {
				refused.incrementAndGet();
				lg.warn("refused a worker event from {}: {}", exchange.getRemoteAddress(), problem);
				respond(exchange, 400, problem);
				return;
			}
			try {
				send(form);
			} catch (JMSException e) {
				failed.incrementAndGet();
				lg.error("worker event for sim {} not sent: {}", form.get(MessageConstants.SIMKEY_PROPERTY), e.toString());
				respond(exchange, 503, "broker unavailable");
				return;
			}
			sent.incrementAndGet();
			respond(exchange, 200, "sent");
		} catch (RuntimeException e) {
			// without this the HTTP server drops the connection and the caller gets no answer at all
			failed.incrementAndGet();
			lg.error("worker event from {} failed", exchange.getRemoteAddress(), e);
			respond(exchange, 500, "internal error");
		} finally {
			exchange.close();
		}
	}

	/** null if {@code form} is a worker event this proxy forwards, else why not. */
	static String validate(Map<String, String> form) {
		if (!MessageConstants.MESSAGE_TYPE_WORKEREVENT_VALUE.equals(form.get(VCMessagingConstants.MESSAGE_TYPE_PROPERTY))) {
			return VCMessagingConstants.MESSAGE_TYPE_PROPERTY + " must be " + MessageConstants.MESSAGE_TYPE_WORKEREVENT_VALUE;
		}
		for (String required : new String[] { VCMessagingConstants.USERNAME_PROPERTY, MessageConstants.SIMKEY_PROPERTY,
				MessageConstants.TASKID_PROPERTY, MessageConstants.JOBINDEX_PROPERTY, MessageConstants.WORKEREVENT_STATUS }) {
			if (form.get(required) == null || form.get(required).isBlank()) {
				return required + " is required";
			}
		}
		for (String number : new String[] { MessageConstants.SIMKEY_PROPERTY, MessageConstants.TASKID_PROPERTY,
				MessageConstants.JOBINDEX_PROPERTY, MessageConstants.WORKEREVENT_STATUS }) {
			try {
				Long.parseLong(form.get(number).trim());
			} catch (NumberFormatException e) {
				return number + " must be an integer";
			}
		}
		String mode = form.get(WorkerEventForm.DELIVERY_MODE);
		if (mode != null && !mode.equals(WorkerEventForm.PERSISTENT) && !mode.equals(WorkerEventForm.NON_PERSISTENT)) {
			return WorkerEventForm.DELIVERY_MODE + " must be " + WorkerEventForm.PERSISTENT + " or " + WorkerEventForm.NON_PERSISTENT;
		}
		try {
			ttl(form);
			priority(form);
		} catch (NumberFormatException e) {
			return WorkerEventForm.TIME_TO_LIVE + " and " + WorkerEventForm.PRIORITY + " must be integers";
		}
		return null;
	}

	private static long ttl(Map<String, String> form) {
		String ttl = form.get(WorkerEventForm.TIME_TO_LIVE);
		return ttl == null ? Message.DEFAULT_TIME_TO_LIVE : Math.max(0, Long.parseLong(ttl.trim()));
	}

	private static int priority(Map<String, String> form) {
		String priority = form.get(WorkerEventForm.PRIORITY);
		return priority == null ? Message.DEFAULT_PRIORITY : Math.min(9, Math.max(0, Integer.parseInt(priority.trim())));
	}

	/** One session for every request: a send is short, and a JMS session is single-threaded. */
	private synchronized void send(Map<String, String> form) throws JMSException {
		try {
			if (session == null) {
				session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
				queue = session.createQueue(VCellQueue.WorkerEventQueue.getName());
				producer = session.createProducer(null);
			}
			Message message = session.createMessage();
			for (Map.Entry<String, String> e : form.entrySet()) {
				if (WorkerEventForm.PROPERTIES.contains(e.getKey())) {
					message.setStringProperty(e.getKey(), e.getValue());
				}
			}
			int deliveryMode = WorkerEventForm.NON_PERSISTENT.equals(form.get(WorkerEventForm.DELIVERY_MODE))
					? DeliveryMode.NON_PERSISTENT : DeliveryMode.PERSISTENT;
			producer.send(queue, message, deliveryMode, priority(form), ttl(form));
		} catch (JMSException e) {
			closeSession();   // the next request opens a fresh one
			throw e;
		}
	}

	private void closeSession() {
		if (session != null) {
			try {
				session.close();
			} catch (JMSException e) {
				lg.debug("closing the session after a failure", e);
			}
		}
		session = null;
		producer = null;
		queue = null;
	}

	/** The body, or null if it is longer than {@link #MAX_BODY_BYTES}. */
	private static byte[] readBody(InputStream in) throws IOException {
		byte[] body = in.readNBytes(MAX_BODY_BYTES + 1);
		return body.length > MAX_BODY_BYTES ? null : body;
	}

	private static void respond(HttpExchange exchange, int status, String text) throws IOException {
		byte[] bytes = (text + "\n").getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
		exchange.sendResponseHeaders(status, bytes.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}

	static Connection connect(String host, int port) throws JMSException {
		ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory(brokerUrl(host, port));
		factory.setWatchTopicAdvisories(false);
		Connection connection = factory.createConnection();
		connection.start();
		return connection;
	}

	/** What the proxy needs; its port has a default. */
	static final String[] REQUIRED_PROPERTIES = { PropertyLoader.jmsArtemisHostInternal, PropertyLoader.jmsArtemisPortInternal };

	public static void main(String[] args) throws Exception {
		// as every service the entrypoint starts: the deployment configures it with VCELL_* environment variables,
		// which PropertyLoader reads only through this provider (without it: "required System property ... not defined")
		PropertyLoader.setConfigProvider(new EnvironmentConfigProvider());
		PropertyLoader.loadProperties(REQUIRED_PROPERTIES);
		int port = Integer.parseInt(PropertyLoader.getProperty(PropertyLoader.workerEventProxyPort, "8080"));
		String host = PropertyLoader.getRequiredProperty(PropertyLoader.jmsArtemisHostInternal);
		int brokerPort = Integer.parseInt(PropertyLoader.getRequiredProperty(PropertyLoader.jmsArtemisPortInternal));
		Connection connection = connect(host, brokerPort);
		JmsFailoverWatchdog.jvmExitOnTerminal().attach(connection);
		WorkerEventProxy proxy = new WorkerEventProxy(connection, port);
		proxy.start();
		lg.info("worker-event proxy: POST {} on port {} -> Artemis {}:{} queue {}", WorkerEventForm.PATH, port, host, brokerPort,
				VCellQueue.WorkerEventQueue.getName());
	}
}
