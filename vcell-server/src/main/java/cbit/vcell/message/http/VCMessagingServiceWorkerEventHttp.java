package cbit.vcell.message.http;

import java.io.IOException;
import java.io.Serializable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.MessagePropertyNotFoundException;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSelector;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingConsumer;
import cbit.vcell.message.VCMessagingDelegate;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.VCellTopic;

/**
 * The Java side of a batch job sending its worker events over HTTP to the worker-event proxy, instead of over OpenWire
 * to a broker ({@code vcell.jms.sim.transport=http}, see {@code BatchJobMessaging}).
 *
 * <p>It does one thing: {@link VCMessageSession#sendQueueMessage} of a {@link WorkerEvent} object message to
 * {@link VCellQueue#WorkerEventQueue}, which is all a batch job sends ({@code WorkerEventMessage.sendXxx}). The event
 * is posted as {@link WorkerEventForm} properties, so nothing reachable from the cluster nodes accepts a serialized
 * Java object. Anything else is refused with a {@link VCMessagingException}. Consumers are ignored: the only one a
 * batch job adds listens for stop messages, and a stopped job is killed through SLURM by sched instead.
 *
 * <p>A send is retried twice (after 1 s and 2 s) before it fails.
 */
public class VCMessagingServiceWorkerEventHttp implements VCMessagingService {

	private static final Logger lg = LogManager.getLogger(VCMessagingServiceWorkerEventHttp.class);

	static final int ATTEMPTS = 3;
	static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
	private VCMessagingDelegate delegate;
	private URI endpoint;
	long retryDelayMS = 1000;

	@Override
	public void setConfiguration(VCMessagingDelegate delegate, String host, int port) {
		this.delegate = delegate;
		this.endpoint = URI.create("http://" + host + ":" + port + WorkerEventForm.PATH);
	}

	public URI getEndpoint() {
		return endpoint;
	}

	@Override
	public VCMessageSession createProducerSession() {
		return new Session();
	}

	@Override
	public void addMessageConsumer(VCMessagingConsumer vcMessagingConsumer) {
		lg.info("not listening on {} over http: a batch job is stopped through SLURM", vcMessagingConsumer.getVCDestination().getName());
	}

	@Override
	public void removeMessageConsumer(VCMessagingConsumer vcMessagingConsumer) {
	}

	@Override
	public List<VCMessagingConsumer> getMessageConsumers() {
		return Collections.emptyList();
	}

	@Override
	public void close() {
	}

	@Override
	public VCMessageSelector createSelector(String clientMessageFilter) {
		throw new UnsupportedOperationException("worker events over http have no consumers");
	}

	@Override
	public VCMessagingDelegate getDelegate() {
		return delegate;
	}

	void post(Map<String, String> form) throws VCMessagingException {
		HttpRequest request = HttpRequest.newBuilder(endpoint)
				.timeout(TIMEOUT)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(WorkerEventForm.toFormBody(form)))
				.build();
		String lastProblem = null;
		for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
			try {
				HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() / 100 == 2) {
					return;
				}
				lastProblem = "HTTP " + response.statusCode() + " " + response.body();
			} catch (IOException e) {
				lastProblem = e.toString();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new VCMessagingException("interrupted sending a worker event to " + endpoint, e);
			}
			if (attempt < ATTEMPTS) {
				lg.warn("worker event to {} failed ({}), attempt {} of {}", endpoint, lastProblem, attempt, ATTEMPTS);
				try {
					Thread.sleep(retryDelayMS * attempt);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new VCMessagingException("interrupted sending a worker event to " + endpoint, e);
				}
			}
		}
		throw new VCMessagingException("worker event to " + endpoint + " failed after " + ATTEMPTS + " attempts: " + lastProblem);
	}

	private final class Session implements VCMessageSession {

		@Override
		public void sendQueueMessage(VCellQueue queue, VCMessage message, Boolean persistent, Long timeToLiveMS) throws VCMessagingException {
			if (queue != VCellQueue.WorkerEventQueue || !(message.getObjectContent() instanceof WorkerEvent)) {
				throw new VCMessagingException("only worker events go over http, not " + message.show() + " to " + queue.getName());
			}
			Map<String, String> form = new LinkedHashMap<>(WorkerEventForm.encode((WorkerEvent) message.getObjectContent()));
			form.put(WorkerEventForm.DELIVERY_MODE, (persistent == null || persistent) ? WorkerEventForm.PERSISTENT : WorkerEventForm.NON_PERSISTENT);
			if (timeToLiveMS != null) {
				form.put(WorkerEventForm.TIME_TO_LIVE, timeToLiveMS.toString());
			}
			post(form);
			if (delegate != null) {
				delegate.onMessageSent(message, queue);
			}
		}

		@Override
		public void sendTopicMessage(VCellTopic topic, VCMessage message) throws VCMessagingException {
			throw new VCMessagingException("only worker events go over http, not a message to topic " + topic.getName());
		}

		@Override
		public void rollback() {
		}

		@Override
		public void commit() {
		}

		@Override
		public VCMessage createTextMessage(String text) {
			throw new UnsupportedOperationException("only worker events (object messages) go over http");
		}

		@Override
		public VCMessage createMessage() {
			throw new UnsupportedOperationException("only worker events (object messages) go over http");
		}

		@Override
		public VCMessage createObjectMessage(Serializable object) {
			return new ObjectHolder(object);
		}

		@Override
		public VCMessagingDelegate getDelegate() {
			return delegate;
		}

		@Override
		public void close() {
		}
	}

	/** An object message before it is sent: the object and its properties, nothing else. */
	private static final class ObjectHolder implements VCMessage {
		private final Serializable object;
		private final Map<String, Object> properties = new LinkedHashMap<>();
		private final long timestampMS = System.currentTimeMillis();

		ObjectHolder(Serializable object) {
			this.object = object;
		}

		private Object get(String name) throws MessagePropertyNotFoundException {
			if (!properties.containsKey(name)) {
				throw new MessagePropertyNotFoundException("property " + name + " not found");
			}
			return properties.get(name);
		}

		@Override public Object getObjectContent() { return object; }
		@Override public String getTextContent() { return null; }
		@Override public void setBooleanProperty(String name, boolean value) { properties.put(name, value); }
		@Override public void setDoubleProperty(String name, double value) { properties.put(name, value); }
		@Override public void setIntProperty(String name, int value) { properties.put(name, value); }
		@Override public void setLongProperty(String name, long value) { properties.put(name, value); }
		@Override public void setObjectProperty(String name, Object value) { properties.put(name, value); }
		@Override public void setStringProperty(String name, String value) { properties.put(name, value); }
		@Override public Enumeration<String> getPropertyNames() { return Collections.enumeration(properties.keySet()); }
		@Override public boolean getBooleanProperty(String name) throws MessagePropertyNotFoundException { return (Boolean) get(name); }
		@Override public double getDoubleProperty(String name) throws MessagePropertyNotFoundException { return (Double) get(name); }
		@Override public int getIntProperty(String name) throws MessagePropertyNotFoundException { return (Integer) get(name); }
		@Override public long getLongProperty(String name) throws MessagePropertyNotFoundException { return (Long) get(name); }
		@Override public Object getObjectProperty(String name) throws MessagePropertyNotFoundException { return get(name); }
		@Override public String getStringProperty(String name) throws MessagePropertyNotFoundException { return (String) get(name); }
		@Override public boolean propertyExists(String name) { return properties.containsKey(name); }
		@Override public String getMessageID() { return null; }
		@Override public String show() { return "object message " + (object == null ? "null" : object.getClass().getSimpleName()) + " " + properties; }
		@Override public long getTimestampMS() { return timestampMS; }
	}
}
