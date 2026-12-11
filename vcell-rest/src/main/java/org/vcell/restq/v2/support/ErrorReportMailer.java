package org.vcell.restq.v2.support;

import cbit.vcell.resource.ErrorUtils;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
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
 * last; a layout-1 report's duplicated log carried once), with the same subject, recipient and sender ({@code vcellserver}, as {@code ContactUsRestlet} sends it; lead architect
 * 2026-12-11), not vcell-rest's {@code quarkus.mailer.from}.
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

    /** The sender: v0's {@code vcellserver} ({@code ContactUsRestlet}), so support's mail rules see what they saw. */
    @ConfigProperty(name = "vcell.api.support.error-report-from", defaultValue = "vcellserver")
    String from;

    /**
     * How long a request waits for the mail server: past it the report is a {@code 503} and the request's thread (and a
     * caller's anonymous concurrency slot) is freed, so a stalled relay cannot hold them (the mailer has no timeout).
     */
    @ConfigProperty(name = "vcell.api.support.error-report-send-timeout", defaultValue = "PT30S")
    Duration sendTimeout;

    @Inject
    ReactiveMailer mailer;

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
