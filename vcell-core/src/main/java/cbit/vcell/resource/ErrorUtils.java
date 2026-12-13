package cbit.vcell.resource;

import cbit.vcell.client.server.ClientServerInfo;
import com.google.gson.Gson;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.conn.ssl.TrustSelfSignedStrategy;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.ssl.SSLContextBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.StackTraceUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class ErrorUtils {

    private final static Logger lg = LogManager.getLogger(ErrorUtils.class);

    private static boolean bDebugMode = false;
    private static ClientServerInfo clientServerInfo = null;

    public static void setDebug(boolean isDebug){
        bDebugMode = isDebug;
    }

    public static void setClientServerInfo(ClientServerInfo clientServerInfo){
        ErrorUtils.clientServerInfo = clientServerInfo;
    }

    public static void sendErrorReport(Throwable exception) throws RuntimeException{
        sendErrorReport(exception, null);
    }

    public static void sendErrorReport(String message) throws RuntimeException{
        sendErrorReport(null, message);
    }

    public static class ErrorReport {
        public String username;
        public String message;
        public String exceptionMessage;
        public String stackTrace;
        public String softwareVersion;
        public String platform;

        /**
         * Absent or 1 for the original report, where the client log arrived inside the
         * exception message; 2 for the structured form, where each part has its own field.
         * The server renders both, so a client of either vintage is understood.
         */
        public Integer reportVersion;
        /** Version 2 only: the model the user was working on, previously mixed into the log. */
        public String modelInfo;
        /** Version 2 only: the client log, carried once and nowhere else. */
        public String clientLog;
        /** Version 2 only: the recorded user events, previously appended to the log. */
        public String userEvents;

        public ErrorReport(){
        }

        /**
         * A version 2 report: the exception, the log, the model and the recorded events are
         * separate fields, so nothing has to be recovered from inside anything else.
         */
        public static ErrorReport version2(String username, String userMessage, String exceptionMessage,
                                           String stackTrace, String softwareVersion, String platform,
                                           String modelInfo, String clientLog, String userEvents){
            ErrorReport report = new ErrorReport(username, userMessage, exceptionMessage, stackTrace,
                    softwareVersion, platform);
            report.reportVersion = 2;
            report.modelInfo = modelInfo;
            report.clientLog = clientLog;
            report.userEvents = userEvents;
            return report;
        }

        public ErrorReport(String username, String message, String exceptionMessage, String stackTrace, String softwareVersion,
                           String platform){
            this.username = username;
            this.message = message;
            this.exceptionMessage = exceptionMessage;
            this.stackTrace = stackTrace;
            this.softwareVersion = softwareVersion;
            this.platform = platform;
        }

        /**
         * Render this report as the plain-text body of a support email.
         *
         * <p>The report reaches vcell_support as an email. Serialised as JSON it arrives as
         * a single line thousands of characters long, with every newline written as a
         * literal backslash-n and every apostrophe as a unicode escape -- readable by a
         * parser, not by a person.
         *
         * <p>Sections run shortest first, so that what a reader sees -- or what a mail
         * client shows in a preview, typically the first couple of thousand characters --
         * is the identifying detail rather than the opening lines of a very long client
         * log. The log, which can run to hundreds of kilobytes, always comes last.
         */
        public String toEmailText(){
            StringBuilder sb = new StringBuilder();
            sb.append("VCell error report").append(NL);
            sb.append("==================").append(NL).append(NL);
            appendField(sb, "User", username);
            appendField(sb, "Version", softwareVersion);
            appendField(sb, "Platform", platform);
            appendSection(sb, "User message", message);
            if (isVersion2()){
                appendVersion2Body(sb);
            } else {
                appendLegacyBody(sb);
            }
            return sb.toString();
        }

        private boolean isVersion2(){
            return reportVersion != null && reportVersion >= 2;
        }

        /** Every part arrived in its own field, so simply lay them out, log last. */
        private void appendVersion2Body(StringBuilder sb){
            appendSection(sb, "Exception", exceptionMessage);
            appendSection(sb, "Stack trace", stackTrace);
            appendSection(sb, "Model", modelInfo);
            appendSection(sb, "Recorded user events", userEvents);
            appendSection(sb, "Client log", clientLog);
        }

        /**
         * A version 1 report from an older client. The client log arrives twice: once as
         * exceptionMessage, and again as the message of the exception that opens the stack
         * trace, because the report was raised as new RuntimeException(log). On a real report
         * that was 94% of the body, and the second copy buried the exception chain behind
         * tens of thousands of characters of routine logging. Carry it once, at the end.
         */
        private void appendLegacyBody(StringBuilder sb){
            String log = normalizeNewlines(nullToEmpty(exceptionMessage)).trim();
            String trace = normalizeNewlines(nullToEmpty(stackTrace)).trim();
            if (log.length() > MIN_DEDUPE_LENGTH){
                trace = replaceAll(trace, log, LOG_MOVED_MARKER);
            }
            appendSection(sb, "Exception chain and stack trace", trace);
            appendSection(sb, "Client log", log);
        }

        /**
         * {@code text} with every occurrence of {@code target} replaced, as {@code String.replace} does, in time linear in
         * their lengths (Knuth-Morris-Pratt), whatever the report holds.
         */
        static String replaceAll(String text, String target, String replacement){
            int m = target.length();
            if (m == 0 || text.length() < m){
                return text;
            }
            int[] fail = new int[m];
            for (int i = 1, k = 0; i < m; i++){
                while (k > 0 && target.charAt(i) != target.charAt(k)){
                    k = fail[k - 1];
                }
                if (target.charAt(i) == target.charAt(k)){
                    k++;
                }
                fail[i] = k;
            }
            StringBuilder out = null;
            int copiedTo = 0;
            for (int i = 0, k = 0; i < text.length(); i++){
                while (k > 0 && text.charAt(i) != target.charAt(k)){
                    k = fail[k - 1];
                }
                if (text.charAt(i) == target.charAt(k)){
                    k++;
                }
                if (k == m){
                    int start = i - m + 1;
                    if (out == null){
                        out = new StringBuilder(text.length());
                    }
                    out.append(text, copiedTo, start).append(replacement);
                    copiedTo = i + 1;
                    k = 0;   // non-overlapping, left to right, as String.replace
                }
            }
            return out == null ? text : out.append(text, copiedTo, text.length()).toString();
        }

        /** Short enough that a coincidental match would not matter; long enough to be the log. */
        private static final int MIN_DEDUPE_LENGTH = 200;
        private static final String LOG_MOVED_MARKER = "(client log -- reproduced in full below)";

        private static String nullToEmpty(String s){
            return s == null || "null".equals(s.trim()) ? "" : s;
        }

        private static final String NL = "\n";
        private static final int RULE_WIDTH = 62;

        private static void appendField(StringBuilder sb, String label, String value){
            String shown = isBlank(value) ? "(not reported)" : oneLine(value);
            sb.append(pad(label + ":", 10)).append(' ').append(shown).append(NL);
        }

        private static void appendSection(StringBuilder sb, String title, String value){
            sb.append(NL).append("--- ").append(title).append(' ');
            for (int i = title.length() + 5; i < RULE_WIDTH; i++){
                sb.append('-');
            }
            sb.append(NL).append(NL);
            sb.append(isBlank(value) ? "(none)" : normalizeNewlines(value).trim());
            sb.append(NL);
        }

        private static String pad(String s, int width){
            StringBuilder sb = new StringBuilder(s);
            while (sb.length() < width){
                sb.append(' ');
            }
            return sb.toString();
        }

        private static boolean isBlank(String s){
            return s == null || s.trim().isEmpty() || "null".equals(s.trim());
        }

        /** Newlines arrive as CRLF from some platforms; normalise so the body renders evenly. */
        private static String normalizeNewlines(String s){
            return s.replace("\r\n", "\n").replace('\r', '\n');
        }

        /** Keep a header field on one line however the value was assembled. */
        private static String oneLine(String s){
            return normalizeNewlines(s).replace('\n', ' ').replaceAll(" +", " ").trim();
        }
    }

    /**
     * Send a version 2 report: the exception, the client log, the model and the recorded user
     * events travel in separate fields.
     *
     * <p>The original form had the caller wrap everything in
     * {@code new RuntimeException(log, cause)} before sending, which put the log in the
     * exception's message and therefore into both {@code exceptionMessage} and the head of
     * {@code stackTrace}. That duplicate was 94% of a real support email, and it pushed the
     * frames that identify the fault past fifty thousand characters of routine logging.
     *
     * @param exception the exception as thrown, not wrapped
     * @return whether the server accepted the report (a 2xx answer); false when it refused it (a 503 when it cannot
     *         mail it, for one), so the caller can tell the user
     */
    public static boolean sendErrorReport(Throwable exception, String userMessage, String modelInfo,
                                       String clientLog, String userEvents) throws RuntimeException{
        String exceptionMessage = exception != null ? describe(exception) : null;
        String stackTrace = exception != null ? StackTraceUtils.getStackTrace(exception) : null;
        ErrorReport report = ErrorReport.version2(currentUsername(), userMessage, exceptionMessage, stackTrace,
                PropertyLoader.getRequiredProperty(PropertyLoader.vcellSoftwareVersion), currentPlatform(),
                modelInfo, clientLog, userEvents);
        return postErrorReport(report);
    }

    /** Type and message, so the section reads as an exception rather than a bare sentence. */
    private static String describe(Throwable exception){
        String message = exception.getMessage();
        return exception.getClass().getName() + (message == null ? "" : ": " + message);
    }

    private static String currentPlatform(){
        return "Running under Java " + (System.getProperty("java.version")) +
                ", published by " + (System.getProperty("java.vendor")) + ", on the " + (System.getProperty("os.arch")) +
                " architecture running version " + (System.getProperty("os.version")) +
                " of the " + (System.getProperty("os.name")) + " operating system";
    }

    private static String currentUsername(){
        if(clientServerInfo != null && clientServerInfo.getUsername() != null){
            return clientServerInfo.getUsername();
        }
        return null;
    }

    /**
     * The desktop sends error reports to {@code POST /api/v2/support/error-reports} when this is {@code true}, and to
     * v0's {@code /contactus} otherwise (the default). Set per site by the installers' launcher vmoptions (the
     * {@code _client_errorreports_v2_enabled} gate in docker/swarm/serverconfig-uch.sh; contract-defaults sheet CD-118).
     * Reports from a desktop signed in or not go the same way.
     */
    public static final String V2_PROPERTY = "vcell.desktop.errorReportsV2";

    /** The v2 destination of error reports. */
    public static final String V2_PATH = "/api/v2/support/error-reports";

    /** Whether reports go to {@link #V2_PATH} ({@value #V2_PROPERTY}). */
    static boolean useV2(){
        return Boolean.parseBoolean(System.getProperty(V2_PROPERTY, "false"));
    }

    /** Where a report goes: the v2 endpoint, or v0's {@code /contactus} under the v0 prefix. */
    static String reportUrl(String serverHost, String serverPrefixV0, boolean v2){
        return "https://" + serverHost + (v2 ? V2_PATH : serverPrefixV0 + "/contactus");
    }

    /**
     * The report as the v2 endpoint takes it (its {@code ErrorReport} record): v0's fields under their v2 names
     * ({@code username} is {@code userName}, {@code message} is {@code userMessage}); absent fields are left out.
     */
    public static String v2Json(ErrorReport r){
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userName", r.username);
        body.put("userMessage", r.message);
        body.put("exceptionMessage", r.exceptionMessage);
        body.put("stackTrace", r.stackTrace);
        body.put("softwareVersion", r.softwareVersion);
        body.put("platform", r.platform);
        body.put("reportVersion", r.reportVersion);
        body.put("modelInfo", r.modelInfo);
        body.put("clientLog", r.clientLog);
        body.put("userEvents", r.userEvents);
        return new Gson().toJson(body);
    }

    /** Posts the report; true when the server accepted it (2xx), false when it answered otherwise (logged). */
    private static boolean postErrorReport(ErrorReport errorReport) throws RuntimeException{
        String serverHost = PropertyLoader.getProperty(PropertyLoader.vcellServerHost, null);
        String serverPrefixV0 = PropertyLoader.getProperty(PropertyLoader.vcellServerPrefixV0, null);
        if(clientServerInfo != null && clientServerInfo.getApihost() != null){
            serverHost = clientServerInfo.getApihost();
        }
        if(serverHost == null){
            throw new RuntimeException("cannot send error report to server, unknown host");
        }
        SSLConnectionSocketFactory sslsf;
        try {
            SSLContextBuilder builder = new SSLContextBuilder();
            builder.loadTrustMaterial(null, new TrustSelfSignedStrategy());
            sslsf = new SSLConnectionSocketFactory(builder.build());
        } catch(Exception e){
            lg.error(e.getMessage(), e);
            throw new RuntimeException(e.getMessage(), e);
        }
        boolean v2 = useV2();
        String url = reportUrl(serverHost, serverPrefixV0, v2);
        try (CloseableHttpClient httpClient = HttpClients.custom().setSSLSocketFactory(sslsf)
                .setDefaultHeaders(ClientIdentification.apacheHeaders()).build()) {
            HttpPost httpPost = new HttpPost(url);
            String json = v2 ? v2Json(errorReport) : new Gson().toJson(errorReport);
            // JSON is UTF-8 on v2; v0's request stays exactly as it was (the client's default entity charset)
            httpPost.setEntity(v2 ? new StringEntity(json, StandardCharsets.UTF_8) : new StringEntity(json));
            httpPost.setHeader("Content-type", "application/json");
            try (CloseableHttpResponse response = httpClient.execute(httpPost)) {
                int status = response.getStatusLine().getStatusCode();
                // v0 answers 202 too (SUCCESS_ACCEPTED), which the earlier check of == 200 logged as a failure
                if(status >= 200 && status < 300){
                    lg.info("sent error message to " + (v2 ? V2_PATH : "/contactus"));
                    return true;
                }
                lg.error("failed to send error message to " + (v2 ? V2_PATH : "/contactus") + ": HTTP " + status);
                return false;
            }
        } catch(IOException e){
            throw new RuntimeException(e);
        }
    }

    public static void sendErrorReport(Throwable exception, String message) throws RuntimeException{
        String softwareVersion = PropertyLoader.getRequiredProperty(PropertyLoader.vcellSoftwareVersion);
        String exceptionMessage = exception != null ? exception.getMessage() : "null";
        String stackTrace = exception != null ? StackTraceUtils.getStackTrace(exception) : "null";
        postErrorReport(new ErrorReport(currentUsername(), message, exceptionMessage, stackTrace, softwareVersion,
                currentPlatform()));
    }

//	public static void main(String[] args){
//		System.setProperty(PropertyLoader.vcellServerHost,"Jims-MBP-2.fios-router.home:8082");
//		System.setProperty(PropertyLoader.vcellSoftwareVersion,"my software version");
//		ErrorUtils.sendErrorReport("this works");
//	}

}
