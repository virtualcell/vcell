package org.vcell.restq.v2.support;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * Error reports through the real mailer, not the mock mailbox: Quarkus's mailer with mocking off, the Vert.x mail
 * client and its message encoder, talking SMTP to a small server in this JVM that records what it is sent. The mock
 * mailbox never encodes a message, so it accepted a bare sender name ({@code vcellserver}) that the encoder refuses
 * ("invalid email address"), and no report was ever delivered. The negative control here is that bare name: refused,
 * a 503, nothing reaches the server.
 */
@QuarkusTest
@TestProfile(ErrorReportSmtpTest.RealMailer.class)
@org.junit.jupiter.api.Timeout(value = 2, unit = java.util.concurrent.TimeUnit.MINUTES)
public class ErrorReportSmtpTest {

    /** The real mailer, pointed at {@link #SMTP}. */
    public static class RealMailer implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            // the server is started here, before Quarkus reads the port
            return Map.of(
                    "quarkus.mailer.mock", "false",
                    "quarkus.mailer.host", "127.0.0.1",
                    "quarkus.mailer.port", Integer.toString(SMTP.port()),
                    "quarkus.mailer.start-tls", "DISABLED",
                    "quarkus.mailer.login", "DISABLED",
                    "quarkus.mailer.keep-alive", "false");
        }
    }

    /** One server per JVM (see {@link FakeSmtpServer#shared}). */
    static final FakeSmtpServer SMTP = FakeSmtpServer.shared();

    @Inject
    ReactiveMailer mailer;

    @Inject
    ObjectMapper objectMapper;

    @BeforeEach
    public void clear() {
        SMTP.received.clear();
    }

    /** The configured sender is delivered: the From header and the envelope sender are VCell support's address. */
    @Test
    public void aReportIsDeliveredFromVcellserverAtTheSupportAddress() throws Exception {
        given().contentType("application/json")
                .body(objectMapper.writeValueAsString(ErrorReportResourceTest.layout2("jdoe")))
                .post(ErrorReportResource.PATH)
                .then().statusCode(202);
        FakeSmtpServer.Message m = SMTP.received.poll(30, TimeUnit.SECONDS);
        assertTrue(m != null, "the mail server received the report");
        assertEquals("<VCell_Support@uchc.edu>", m.mailFrom(), "envelope sender");
        assertEquals("<VCell_Support@uchc.edu>", m.rcptTo(), "recipient");
        assertTrue(m.data().contains("\r\nFrom: \"vcellserver\" <VCell_Support@uchc.edu>\r\n")
                || m.data().startsWith("From: \"vcellserver\" <VCell_Support@uchc.edu>\r\n"), m.headers());
        assertTrue(m.data().contains("Subject: " + ErrorReportMailer.SUBJECT), m.headers());
        assertTrue(m.data().contains("It crashed when I opened the geometry."), "the report's text");
    }

    /** Negative control: the bare name #2576 set is refused by the encoder, a 503, and nothing reaches the server. */
    @Test
    public void aBareSenderNameIsRefusedByTheRealMailer() throws Exception {
        ErrorReportMailer bare = new ErrorReportMailer();
        bare.to = "VCell_Support@uchc.edu";
        bare.from = "vcellserver";
        bare.sendTimeout = Duration.ofSeconds(30);
        bare.mailer = mailer;
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class,
                () -> bare.send(ErrorReportResourceTest.layout2("jdoe")));
        assertTrue(causes(e).contains("invalid email address [vcellserver]"), causes(e));
        assertEquals(null, SMTP.received.poll(1, TimeUnit.SECONDS), "nothing was sent");

        // and the same mailer with the default sender delivers (so the refusal above is the sender, not the setup)
        bare.from = ErrorReportMailer.DEFAULT_FROM;
        bare.send(ErrorReportResourceTest.layout2("jdoe"));
        assertTrue(SMTP.received.poll(30, TimeUnit.SECONDS) != null, "delivered with the default sender");
    }

    /** The startup check refuses what the encoder refuses, so a bad setting fails the deployment, not each report. */
    @Test
    public void theStartupCheckRefusesWhatTheEncoderRefuses() {
        ErrorReportMailer m = new ErrorReportMailer();
        m.to = "VCell_Support@uchc.edu";
        m.from = ErrorReportMailer.DEFAULT_FROM;
        m.checkAddresses();
        for (String bad : new String[]{"vcellserver", "vcell server@uchc.edu", "vcellserver <VCell_Support@uchc.edu"}) {
            m.from = bad;
            IllegalStateException e = assertThrows(IllegalStateException.class, m::checkAddresses, bad);
            assertTrue(e.getMessage().startsWith("vcell.api.support.error-report-from"), e.getMessage());
        }
        m.from = ErrorReportMailer.DEFAULT_FROM;
        m.to = "support";
        assertThrows(IllegalStateException.class, m::checkAddresses);
    }

    private static String causes(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            sb.append(c).append(" / ");
        }
        return sb.toString();
    }

    /**
     * Just enough SMTP for the Vert.x mail client without TLS or login: greets, says yes to every command and records
     * each message's envelope and data. One thread per connection.
     */
    static final class FakeSmtpServer {
        record Message(String mailFrom, String rcptTo, String data) {
            String headers() {
                int end = data.indexOf("\r\n\r\n");
                return end < 0 ? data : data.substring(0, end);
            }
        }

        private static final String PORT = "vcell.test.fake-smtp.port";
        private static final String SPOOL = "vcell.test.fake-smtp.spool";

        /** Where each received message is written (one file: MAIL FROM, RCPT TO, then the data). */
        private final Path spool;
        private final ServerSocket server;
        private final int port;
        final Received received = new Received();

        private FakeSmtpServer(ServerSocket server, int port, Path spool) {
            this.server = server;
            this.port = port;
            this.spool = spool;
        }

        int port() {
            return port;
        }

        final class Received {
            Message poll(long timeout, TimeUnit unit) throws InterruptedException {
                long deadline = System.nanoTime() + unit.toNanos(timeout);
                do {
                    try (Stream<Path> files = Files.list(spool)) {
                        Path first = files.filter(f -> f.toString().endsWith(".eml")).sorted().findFirst().orElse(null);
                        if (first != null) {
                            String[] parts = Files.readString(first, StandardCharsets.UTF_8).split("\n", 3);
                            Files.delete(first);
                            return new Message(parts[0], parts[1], parts[2]);
                        }
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    Thread.sleep(50);
                } while (System.nanoTime() < deadline);
                return null;
            }

            void clear() {
                try (Stream<Path> files = Files.list(spool)) {
                    for (Path f : (Iterable<Path>) files::iterator) {
                        Files.deleteIfExists(f);
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }

        /**
         * Quarkus loads the test class twice (once to read the profile, once to run the tests), so the server runs once
         * per JVM and the copies find it through system properties (strings only: Quarkus reads them all as strings).
         */
        static synchronized FakeSmtpServer shared() {
            String port = System.getProperty(PORT);
            if (port != null) {
                return new FakeSmtpServer(null, Integer.parseInt(port), Path.of(System.getProperty(SPOOL)));
            }
            try {
                ServerSocket socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
                Path spool = Files.createTempDirectory("fake-smtp");
                FakeSmtpServer s = new FakeSmtpServer(socket, socket.getLocalPort(), spool);
                Thread acceptor = new Thread(s::accept, "fake-smtp");
                acceptor.setDaemon(true);
                acceptor.start();
                System.setProperty(SPOOL, spool.toString());
                System.setProperty(PORT, Integer.toString(s.port));
                return s;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void accept() {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    Thread t = new Thread(() -> converse(socket), "fake-smtp-session");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void converse(Socket socket) {
            try (socket;
                 BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                 OutputStream out = socket.getOutputStream()) {
                reply(out, "220 fake ESMTP");
                String mailFrom = null;
                String rcptTo = null;
                String line;
                while ((line = in.readLine()) != null) {
                    String command = line.toUpperCase();
                    if (command.startsWith("EHLO")) {
                        reply(out, "250-fake\r\n250 8BITMIME");
                    } else if (command.startsWith("MAIL FROM:")) {
                        mailFrom = line.substring(10).trim().split(" ")[0];
                        reply(out, "250 OK");
                    } else if (command.startsWith("RCPT TO:")) {
                        rcptTo = line.substring(8).trim();
                        reply(out, "250 OK");
                    } else if (command.equals("DATA")) {
                        reply(out, "354 go ahead");
                        StringBuilder data = new StringBuilder();
                        while ((line = in.readLine()) != null && !line.equals(".")) {
                            data.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
                        }
                        Path tmp = Files.createTempFile(spool, "msg", ".tmp");
                        Files.writeString(tmp, mailFrom + "\n" + rcptTo + "\n" + data, StandardCharsets.UTF_8);
                        Files.move(tmp, spool.resolve(System.nanoTime() + ".eml"), StandardCopyOption.ATOMIC_MOVE);
                        reply(out, "250 queued");
                    } else if (command.equals("QUIT")) {
                        reply(out, "221 bye");
                        return;
                    } else {
                        reply(out, "250 OK");
                    }
                }
            } catch (IOException e) {
                // the client hung up
            }
        }

        private static void reply(OutputStream out, String text) throws IOException {
            out.write((text + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }
}
