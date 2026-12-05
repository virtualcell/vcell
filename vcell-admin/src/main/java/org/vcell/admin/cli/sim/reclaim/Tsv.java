package org.vcell.admin.cli.sim.reclaim;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tab-separated files with a header row. Lines starting with {@code #} are comments. Tabs, newlines and backslashes
 * inside a value are escaped, so any file name survives a round trip. Rows are flushed as they are written, so a
 * killed run leaves an accurate record of what it finished.
 */
final class Tsv {

    private Tsv() {
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unescape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char n = value.charAt(++i);
                switch (n) {
                    case 't' -> sb.append('\t');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    default -> sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** An append-only TSV writer that flushes every row. */
    static final class Writer implements AutoCloseable {
        private final BufferedWriter out;

        Writer(Path path, List<String> comments, List<String> header) throws IOException {
            out = Files.newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            for (String comment : comments) {
                out.write("# " + comment.replace('\n', ' '));
                out.newLine();
            }
            writeRow(header);
        }

        void writeRow(List<String> values) throws IOException {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    sb.append('\t');
                }
                sb.append(escape(values.get(i)));
            }
            out.write(sb.toString());
            out.newLine();
            out.flush();
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    /** Reads every data row as a column-name → value map. */
    static List<Map<String, String>> read(Path path, List<String> requiredColumns) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (BufferedReader in = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String[] header = null;
            String line;
            int lineNo = 0;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] cells = line.split("\t", -1);
                if (header == null) {
                    header = cells;
                    for (String required : requiredColumns) {
                        if (!List.of(header).contains(required)) {
                            throw new IOException(path + ": missing column '" + required + "'");
                        }
                    }
                    continue;
                }
                if (cells.length != header.length) {
                    throw new IOException(path + ":" + lineNo + ": expected " + header.length + " columns, found " + cells.length);
                }
                Map<String, String> row = new HashMap<>();
                for (int i = 0; i < header.length; i++) {
                    row.put(header[i], unescape(cells[i]));
                }
                rows.add(row);
            }
            if (header == null) {
                throw new IOException(path + ": no header row");
            }
        }
        return rows;
    }
}
