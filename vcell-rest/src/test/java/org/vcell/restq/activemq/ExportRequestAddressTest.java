package org.vcell.restq.activemq;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Where v2 export requests travel on deployed sites (application.properties, no profile): rest-data's publisher and the
 * export pod's subscriber share an anycast address of their own. Not export.request.queue, the v1 address: vcell-fluxcd's
 * broker.xml drops a request nobody takes there within 100 ms, and shares out among its dead-letter and expiry queues
 * the requests sent while no export pod is attached (measured on apache/activemq-artemis:2.42.0 with that broker.xml).
 */
@Tag("Fast")
public class ExportRequestAddressTest {

    private static final String OUT = "mp.messaging.outgoing." + ExportRequestPublisher.CHANNEL + ".";
    private static final String IN = "mp.messaging.incoming.subscriber-export-request-v2.";

    private static Properties properties() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = ExportRequestAddressTest.class.getResourceAsStream("/application.properties")) {
            assertNotNull(in);
            properties.load(in);
        }
        return properties;
    }

    @Test
    public void theExportPodConsumesWhereRestDataPublishes() throws Exception {
        Properties p = properties();
        assertEquals("export.request.v2", p.getProperty(OUT + "address"));
        assertEquals(p.getProperty(OUT + "address"), p.getProperty(IN + "address"));
        assertEquals(p.getProperty("%test." + OUT + "address"), p.getProperty("%test." + IN + "address"));
        assertNotEquals(p.getProperty("%test.mp.messaging.incoming.subscriber-export-request.address"),
                p.getProperty("%test." + IN + "address"), "the tests exercise the v2 address, not the v1 one");
        assertEquals("smallrye-amqp", p.getProperty(OUT + "connector"));
        assertEquals("smallrye-amqp", p.getProperty(IN + "connector"));
    }

    /** Anycast: a request sent while no export pod is attached waits on a queue; multicast would drop it. */
    @Test
    public void theAddressIsAQueue() throws Exception {
        Properties p = properties();
        assertEquals("queue", p.getProperty(OUT + "capabilities"));
        assertEquals("queue", p.getProperty(IN + "capabilities"));
        // the capability reaches the broker only on a named sender: an anonymous one creates the address multicast
        assertEquals("false", p.getProperty(OUT + "use-anonymous-sender"));
        assertEquals("true", p.getProperty(OUT + "durable"));
    }
}
