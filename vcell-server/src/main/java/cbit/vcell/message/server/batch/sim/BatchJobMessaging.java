package cbit.vcell.message.server.batch.sim;

import java.util.Locale;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.ConfigurationException;

import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.http.VCMessagingServiceWorkerEventHttp;
import cbit.vcell.message.jms.activeMQ.VCMessagingServiceActiveMQ;
import cbit.vcell.message.server.ServerMessagingDelegate;
import cbit.vcell.resource.PropertyLoader;

/**
 * How the Java side of a batch job (the preprocessor, a Java solver, the postprocessor) sends its worker events, from
 * {@code vcell.jms.sim.transport}, which submit writes into the SLURM script ({@code jms_sim_transport}):
 * <ul>
 * <li>{@code jms} (the default): OpenWire to the sim broker at {@code vcell.jms.sim.host.internal} /
 *     {@code vcell.jms.sim.port.internal}, as before.</li>
 * <li>{@code http}: a POST to the worker-event proxy at {@code vcell.jms.sim.host.internal} /
 *     {@code vcell.jms.sim.restport.internal}, the same endpoint the native solvers post to. The proxy puts the event
 *     on Artemis, which is not reachable from the cluster nodes.</li>
 * </ul>
 * See {@code docs/MESSAGING.md} §2b.
 */
public final class BatchJobMessaging {

	private static final Logger lg = LogManager.getLogger(BatchJobMessaging.class);

	public enum Transport {
		JMS, HTTP;

		static Transport parse(String value) {
			if (value == null || value.isBlank()) {
				return JMS;
			}
			switch (value.trim().toLowerCase(Locale.ROOT)) {
				case "jms":  return JMS;
				case "http": return HTTP;
				default:
					throw new ConfigurationException(PropertyLoader.jmsSimTransport + "=\"" + value
							+ "\": expected \"jms\" (the default) or \"http\"");
			}
		}
	}

	private BatchJobMessaging() {
	}

	/** The configured transport; {@link Transport#JMS} when nothing is set. */
	public static Transport configured() {
		return Transport.parse(PropertyLoader.getProperty(PropertyLoader.jmsSimTransport, null));
	}

	/** A configured service for a batch job's worker events. */
	public static VCMessagingService createWorkerEventService() {
		Transport transport = configured();
		String host = PropertyLoader.getRequiredProperty(PropertyLoader.jmsSimHostInternal);
		String portProperty = transport == Transport.HTTP ? PropertyLoader.jmsSimRestPortInternal : PropertyLoader.jmsSimPortInternal;
		int port = Integer.parseInt(PropertyLoader.getRequiredProperty(portProperty));
		VCMessagingService service = transport == Transport.HTTP ? new VCMessagingServiceWorkerEventHttp() : new VCMessagingServiceActiveMQ();
		service.setConfiguration(new ServerMessagingDelegate(), host, port);
		lg.info("worker events ({}) go over {} to {}:{}", PropertyLoader.jmsSimTransport, transport.name().toLowerCase(Locale.ROOT), host, port);
		return service;
	}
}
