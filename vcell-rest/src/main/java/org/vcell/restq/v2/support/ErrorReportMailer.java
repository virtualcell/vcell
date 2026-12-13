package org.vcell.restq.v2.support;

import cbit.vcell.resource.ErrorUtils;
import io.quarkus.mailer.Mail;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.mail.mailencoder.EmailAddress;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.support.ErrorReport;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

import java.time.Duration;

/**
 * Delivers an error report as {@code /api/v0/contactus} does ({@code ContactUsRestlet}): one plain-text email to VCell
 * support, the body laid out by {@code ErrorUtils.ErrorReport.toEmailText} (shortest sections first, the client log
 * last; a layout-1 report's duplicated log carried once), with the same subject and recipient, from
 * {@code "vcellserver" <the site's support address>} (lead architect 2026-12-13), not vcell-rest's
 * {@code quarkus.mailer.from}.
 * It goes through vcell-rest's mailer (the {@code quarkus.mailer.*} settings, the same relay the account emails use),
 * since the rest pods do not set v0's {@code vcell.smtp.*} properties on every site.
 */
@ApplicationScoped
public class ErrorReportMailer {

    private static final Logger lg = LogManager.getLogger(ErrorReportMailer.class);

    /** {@code ContactUsRestlet}'s subject. */
    static final String SUBJECT = "VCell Support sent through Contact-Us";

    /** Where a report goes: VCell support ({@code vcell.smtp.emailAddress} on v0). */
    @ConfigProperty(name = "vcell.api.support.error-report-to", defaultValue = "VCell_Support@uchc.edu")
    String to;

    /**
     * The sender: v0's name {@code vcellserver} ({@code ContactUsRestlet}) on the site's support address
     * ({@code vcell.smtp.emailAddress}, i.e. {@code VCELL_SMTP_EMAILADDRESS}; see application.properties). v0's JavaMail
     * sent the bare name and the mail relay qualified it; the Vert.x mailer refuses a bare name ("invalid email
     * address"), so the address is spelled out here and checked at startup ({@link #checkAddresses}).
     */
    @ConfigProperty(name = "vcell.api.support.error-report-from", defaultValue = DEFAULT_FROM)
    String from;

    static final String DEFAULT_FROM = "\"vcellserver\" <VCell_Support@uchc.edu>";

    /**
     * How long a request waits for the mail server: past it the report is a {@code 503} and the request's thread (and a
     * caller's anonymous concurrency slot) is freed, so a stalled relay cannot hold them (the mailer has no timeout).
     */
    @ConfigProperty(name = "vcell.api.support.error-report-send-timeout", defaultValue = "PT30S")
    Duration sendTimeout;

    @Inject
    ReactiveMailer mailer;

    /** At startup, so a sender or recipient the mailer would refuse fails the deployment, not every report. */
    void onStart(@Observes StartupEvent ev) {
        checkAddresses();
        lg.info("error reports are mailed from {} to {}", from, to);
    }

    /** Parses both addresses as the Vert.x mailer does when it writes the message's headers. */
    void checkAddresses() {
        check("vcell.api.support.error-report-from", from);
        check("vcell.api.support.error-report-to", to);
    }

    private static void check(String property, String address) {
        try {
            new EmailAddress(address);
        } catch (RuntimeException e) {
            throw new IllegalStateException(property + " is not an address the mailer accepts: " + e.getMessage(), e);
        }
    }

    void send(ErrorReport report) {
        String text = toLegacy(report).toEmailText();
        try {
            Uni<Void> sent = mailer.send(Mail.withText(to, SUBJECT, text).setFrom(from));
            sent.await().atMost(sendTimeout);
        } catch (RuntimeException e) {
            // the cause only: the report itself (its log, model and user name) is never logged
            lg.error("could not deliver an error report ({} characters) to the mail server: {}", text.length(),
                    e.getMessage());
            throw new ServiceUnavailableException("The error report could not be delivered. Try again later.", 60, e);
        }
    }

    /** The report as {@code ErrorUtils} lays it out. */
    static ErrorUtils.ErrorReport toLegacy(ErrorReport r) {
        ErrorUtils.ErrorReport legacy = new ErrorUtils.ErrorReport(r.userName(), r.userMessage(), r.exceptionMessage(),
                r.stackTrace(), r.softwareVersion(), r.platform());
        legacy.reportVersion = r.reportVersion();
        legacy.modelInfo = r.modelInfo();
        legacy.clientLog = r.clientLog();
        legacy.userEvents = r.userEvents();
        return legacy;
    }
}
