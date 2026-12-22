package cbit.vcell.message.jms;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.ConfigurationException;

import cbit.vcell.message.SimpleMessagingDelegate;
import cbit.vcell.message.VCMessagingDelegate;
import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.jms.activeMQ.VCMessagingServiceActiveMQ;
import cbit.vcell.message.jms.artemis.VCMessagingServiceArtemis;
import cbit.vcell.message.server.ServerMessagingDelegate;
import cbit.vcell.resource.PropertyLoader;

/**
 * The one place that decides which broker carries sched and submit's "int" traffic: the {@code simJob}
 * queue (sched dispatches a job, submit takes it and runs sbatch) and what sched publishes over the same
 * connection ({@code clientStatus}, and its stop messages on {@code serviceControl}).
 *
 * <p>{@value #PROPERTY_DOC} ({@code VCELL_JMS_INT_BROKER}):
 * <ul>
 * <li>{@code artemis} (the default): Artemis, at {@code vcell.jms.artemis.host.internal} /
 *     {@code vcell.jms.artemis.port.internal}. Internal to the cluster, like the rest of Artemis's traffic.</li>
 * <li>{@code activemq}: ActiveMQ Classic {@code activemqint}, at {@code vcell.jms.int.host.internal} /
 *     {@code vcell.jms.int.port.internal}, as before. Kept for rolling back without a rebuild.</li>
 * </ul>
 *
 * <p>sched and submit must agree: a job sched dispatches on one broker is never seen by a submit listening on the
 * other. Both read the same site-wide setting ({@code shared.env}), and both roll out together.
 *
 * <p>The sim broker ({@code activemqsim}: worker events from the solvers, which reach it from the cluster nodes) is
 * not affected. See {@code docs/MESSAGING.md}.
 */
public final class InternalBroker {

	private static final Logger lg = LogManager.getLogger(InternalBroker.class);

	static final String PROPERTY_DOC = "vcell.jms.int.broker";

	public enum Kind {
		ARTEMIS, ACTIVEMQ;

		static Kind parse(String value) {
			if (value == null || value.isBlank()) {
				return ARTEMIS;
			}
			switch (value.trim().toLowerCase(Locale.ROOT)) {
				case "artemis":  return ARTEMIS;
				case "activemq": return ACTIVEMQ;
				default:
					throw new ConfigurationException(PropertyLoader.jmsIntBroker + "=\"" + value
							+ "\": expected \"artemis\" (the default) or \"activemq\"");
			}
		}
	}

	private InternalBroker() {
	}

	/** The configured broker; {@link Kind#ARTEMIS} when nothing is set. */
	public static Kind configured() {
		return Kind.parse(PropertyLoader.getProperty(PropertyLoader.jmsIntBroker, null));
	}

	/** The host and port properties the configured broker needs, for a service's required-property list. */
	public static String[] requiredProperties() {
		return configured() == Kind.ARTEMIS
				? new String[] { PropertyLoader.jmsArtemisHostInternal, PropertyLoader.jmsArtemisPortInternal }
				: new String[] { PropertyLoader.jmsIntHostInternal, PropertyLoader.jmsIntPortInternal };
	}

	/** {@code serviceRequired} plus {@link #requiredProperties()}, without duplicates. */
	public static String[] withRequiredProperties(String[] serviceRequired) {
		Set<String> all = new LinkedHashSet<>(Arrays.asList(serviceRequired));
		all.addAll(Arrays.asList(requiredProperties()));
		return all.toArray(new String[0]);
	}

	/** A service on the configured broker, configured, for a long-running consumer (exits the JVM if failover gives up). */
	public static VCMessagingService createForLongLivedConsumerService(String serviceName) {
		return create(configured(), serviceName, new ServerMessagingDelegate(), true);
	}

	static VCMessagingServiceJms create(Kind kind, String serviceName, VCMessagingDelegate delegate, boolean longLived) {
		String hostProperty = kind == Kind.ARTEMIS ? PropertyLoader.jmsArtemisHostInternal : PropertyLoader.jmsIntHostInternal;
		String portProperty = kind == Kind.ARTEMIS ? PropertyLoader.jmsArtemisPortInternal : PropertyLoader.jmsIntPortInternal;
		String host = PropertyLoader.getRequiredProperty(hostProperty);
		int port = Integer.parseInt(PropertyLoader.getRequiredProperty(portProperty));
		VCMessagingServiceJms service = newService(kind, longLived);
		service.setConfiguration(delegate != null ? delegate : new SimpleMessagingDelegate(), host, port);
		lg.info("{}: int broker ({}) is {} at {}:{}", serviceName, PropertyLoader.jmsIntBroker, kind.name().toLowerCase(Locale.ROOT), host, port);
		return service;
	}

	static VCMessagingServiceJms newService(Kind kind, boolean longLived) {
		if (kind == Kind.ARTEMIS) {
			return longLived ? VCMessagingServiceArtemis.createForLongLivedConsumerService() : new VCMessagingServiceArtemis();
		}
		return longLived ? VCMessagingServiceActiveMQ.createForLongLivedConsumerService() : new VCMessagingServiceActiveMQ();
	}
}
