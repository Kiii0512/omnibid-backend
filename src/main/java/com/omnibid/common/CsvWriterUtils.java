package com.omnibid.common;

import com.omnibid.config.DateTimeConfig;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class CsvWriterUtils {

    public static final byte[] UTF8_BOM = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private static final DateTimeFormatter CSV_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(DateTimeConfig.DISPLAY_ZONE);

    public record Cell(String raw, boolean numeric) {
        public static Cell text(String value) {
            return new Cell(value, false);
        }

        public static Cell num(Object value) {
            return new Cell(value != null ? value.toString() : "", true);
        }

        public static Cell bool(boolean value) {
            return new Cell(String.valueOf(value), true);
        }

        public static Cell time(Instant value) {
            return new Cell(formatTimestamp(value), false);
        }
    }

    private CsvWriterUtils() {}

    public static String formatTimestamp(Instant instant) {
        return instant != null ? CSV_TIME_FORMATTER.format(instant) : "";
    }

    public static String formatCell(Cell cell) {
        if (cell == null || cell.raw() == null || cell.raw().isEmpty()) {
            return "";
        }
        String val = cell.raw();
        if (!cell.numeric() && isFormulaRisk(val)) {
            val = "'" + val;
        }
        boolean needsQuotes = val.indexOf(',') >= 0
                || val.indexOf('"') >= 0
                || val.indexOf('\n') >= 0
                || val.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return val;
        }
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }

    public static byte[] writeCsv(List<String> headers, List<List<Cell>> rows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < headers.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(formatCell(Cell.text(headers.get(i))));
        }
        sb.append("\r\n");

        for (List<Cell> row : rows) {
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(formatCell(row.get(i)));
            }
            sb.append("\r\n");
        }

        byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(UTF8_BOM.length + content.length);
        out.write(UTF8_BOM, 0, UTF8_BOM.length);
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static boolean isFormulaRisk(String value) {
        char first = value.charAt(0);
        return first == '='
                || first == '+'
                || first == '-'
                || first == '@'
                || first == '\t'
                || first == '\r';
    }
}
