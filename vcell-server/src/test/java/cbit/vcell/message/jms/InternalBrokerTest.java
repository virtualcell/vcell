package cbit.vcell.message.jms;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.ConfigurationException;

import cbit.vcell.message.jms.activeMQ.VCMessagingServiceActiveMQ;
import cbit.vcell.message.jms.artemis.VCMessagingServiceArtemis;
import cbit.vcell.resource.PropertyLoader;

/** Which broker carries sched and submit's int traffic: Artemis unless {@code vcell.jms.int.broker=activemq}. */
@Tag("Fast")
// PropertyLoader's configuration is static; the Fast group runs class-parallel in one JVM.
@ResourceLock("vcellGlobalConfig")
public class InternalBrokerTest {

	@AfterEach
	public void clear() {
		System.clearProperty(PropertyLoader.jmsIntBroker);
	}

	@Test
	public void artemisIsTheDefault() {
		System.clearProperty(PropertyLoader.jmsIntBroker);
		assertEquals(InternalBroker.Kind.ARTEMIS, InternalBroker.configured());
		assertArrayEquals(new String[] { PropertyLoader.jmsArtemisHostInternal, PropertyLoader.jmsArtemisPortInternal },
				InternalBroker.requiredProperties());
		assertTrue(InternalBroker.newService(InternalBroker.configured(), true) instanceof VCMessagingServiceArtemis);
	}

	@Test
	public void activemqIsTheRollback() {
		System.setProperty(PropertyLoader.jmsIntBroker, "ActiveMQ");
		assertEquals(InternalBroker.Kind.ACTIVEMQ, InternalBroker.configured());
		assertArrayEquals(new String[] { PropertyLoader.jmsIntHostInternal, PropertyLoader.jmsIntPortInternal },
				InternalBroker.requiredProperties());
		assertTrue(InternalBroker.newService(InternalBroker.configured(), true) instanceof VCMessagingServiceActiveMQ);
	}

	@Test
	public void anUnknownValueFailsAtStartupRatherThanPickingABroker() {
		System.setProperty(PropertyLoader.jmsIntBroker, "activemqint");
		assertThrows(ConfigurationException.class, InternalBroker::configured);
	}

	@Test
	public void requiredPropertiesAreAddedOnce() {
		String[] service = { PropertyLoader.vcellServerIDProperty, PropertyLoader.jmsArtemisHostInternal };
		String[] all = InternalBroker.withRequiredProperties(service);
		assertEquals(Arrays.asList(PropertyLoader.vcellServerIDProperty, PropertyLoader.jmsArtemisHostInternal,
				PropertyLoader.jmsArtemisPortInternal), Arrays.asList(all));
	}
}
