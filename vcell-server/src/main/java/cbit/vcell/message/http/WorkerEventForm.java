package cbit.vcell.message.http;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * A worker event as an HTTP form: the shape the native solvers have always posted (vcell-messaging's
 * {@code CurlProxy::sendStatus}, and the batch entrypoint's {@code SendErrorMsg}), and the shape the Java side of a
 * batch job posts when {@code vcell.jms.sim.transport=http}.
 *
 * <p>Every value is a string. The message properties are the ones {@code WorkerEventMessage} reads when a worker event
 * arrives without a Java object (its property path); sched decodes both senders' events the same way. The Java side's
 * {@link SimulationMessage} travels serialized in {@link MessageConstants#WORKEREVENT_STATUSMSG}
 * ({@code DETAILED_STATE|text}), which that path already restores.
 *
 * <p>Three parameters are JMS headers, not properties: {@link #DELIVERY_MODE} ({@code persistent} or
 * {@code nonpersistent}), {@link #TIME_TO_LIVE} (ms) and {@link #PRIORITY} (0-9).
 */
public final class WorkerEventForm {

	/** The path the solvers post to (ActiveMQ Classic's REST servlet path, kept so no solver changes). */
	public static final String PATH = "/api/message/workerEvent";

	public static final String DELIVERY_MODE = "JMSDeliveryMode";
	public static final String TIME_TO_LIVE = "JMSTimeToLive";
	public static final String PRIORITY = "JMSPriority";
	public static final String PERSISTENT = "persistent";
	public static final String NON_PERSISTENT = "nonpersistent";

	/** The message properties a worker event carries. The proxy forwards these and nothing else. */
	public static final Set<String> PROPERTIES = Set.of(
			VCMessagingConstants.MESSAGE_TYPE_PROPERTY,
			VCMessagingConstants.USERNAME_PROPERTY,
			MessageConstants.HOSTNAME_PROPERTY,
			MessageConstants.SIMKEY_PROPERTY,
			MessageConstants.TASKID_PROPERTY,
			MessageConstants.JOBINDEX_PROPERTY,
			MessageConstants.WORKEREVENT_STATUS,
			MessageConstants.WORKEREVENT_STATUSMSG,
			MessageConstants.WORKEREVENT_PROGRESS,
			MessageConstants.WORKEREVENT_TIMEPOINT,
			MessageConstants.WORKEREVENT_ESTIMATEDTIME);

	private WorkerEventForm() {
	}

	/** The message properties of {@code event}, in the form the solvers send them. */
	public static Map<String, String> encode(WorkerEvent event) {
		Map<String, String> form = new LinkedHashMap<>();
		form.put(VCMessagingConstants.MESSAGE_TYPE_PROPERTY, MessageConstants.MESSAGE_TYPE_WORKEREVENT_VALUE);
		form.put(VCMessagingConstants.USERNAME_PROPERTY, event.getUserName());
		if (event.getHostName() != null) {
			form.put(MessageConstants.HOSTNAME_PROPERTY, event.getHostName());
		}
		form.put(MessageConstants.SIMKEY_PROPERTY, event.getVCSimulationDataIdentifier().getSimulationKey().toString());
		form.put(MessageConstants.TASKID_PROPERTY, Integer.toString(event.getTaskID()));
		form.put(MessageConstants.JOBINDEX_PROPERTY, Integer.toString(event.getJobIndex()));
		form.put(MessageConstants.WORKEREVENT_STATUS, Integer.toString(event.getEventTypeID()));
		if (event.getSimulationMessage() != null) {
			form.put(MessageConstants.WORKEREVENT_STATUSMSG, event.getSimulationMessage().toSerialization());
		}
		if (event.getProgress() != null) {
			form.put(MessageConstants.WORKEREVENT_PROGRESS, event.getProgress().toString());
		}
		if (event.getTimePoint() != null) {
			form.put(MessageConstants.WORKEREVENT_TIMEPOINT, event.getTimePoint().toString());
		}
		if (event.getEstimatedTime() != null) {
			form.put(MessageConstants.WORKEREVENT_ESTIMATEDTIME, event.getEstimatedTime().toString());
		}
		return form;
	}

	/** {@code application/x-www-form-urlencoded}. */
	public static String toFormBody(Map<String, String> form) {
		return form.entrySet().stream()
				.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
	}

	/**
	 * Parses a URL query or a form body into {@code into}. A parameter without a value is skipped; a repeated one keeps
	 * its last value. Malformed escapes throw {@link IllegalArgumentException}.
	 */
	public static void parse(String encoded, Map<String, String> into) {
		if (encoded == null || encoded.isEmpty()) {
			return;
		}
		for (String pair : encoded.split("&")) {
			int eq = pair.indexOf('=');
			if (eq <= 0) {
				continue;
			}
			String name = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
			String value = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
			into.put(name, value);
		}
	}
}
