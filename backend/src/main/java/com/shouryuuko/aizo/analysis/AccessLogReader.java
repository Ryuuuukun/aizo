package com.shouryuuko.aizo.analysis;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;

final class AccessLogReader {
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_LINE = 256 * 1024;

    private String previousDate = "";
    private long epochDay;

    record Request(long line, long time, String ip, String method, String target, int status, long bytes) { }

    private enum Visit { CONTINUE, SKIP, STOP }

    @FunctionalInterface
    interface Visitor {
        boolean visit(Request request);
    }

    long read(InputStream input, Visitor visitor) throws IOException {
        var source = new InputStreamReader(input, StandardCharsets.UTF_8);
        char[] buffer = new char[BUFFER_SIZE];
        var remainder = new StringBuilder();
        long skipped = 0;
        long line = 0;
        int size;
        boolean oversized = false;

        while ((size = source.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Log analysis interrupted");
            int start = 0;
            while (start < size) {
                int end = start;
                while (end < size && buffer[end] != '\n') end++;
                int length = end - start;
                if (!oversized && remainder.length() + length > MAX_LINE) {
                    remainder.setLength(0);
                    oversized = true;
                }

                if (end == size) {
                    if (!oversized) remainder.append(buffer, start, length);
                    break;
                }

                line++;
                if (oversized) {
                    skipped++;
                    oversized = false;
                } else {
                    String content;
                    if (remainder.isEmpty()) {
                        content = new String(buffer, start, length);
                    } else {
                        remainder.append(buffer, start, length);
                        content = remainder.toString();
                        remainder.setLength(0);
                    }
                    var result = emit(content, line, visitor);
                    if (result == Visit.STOP) return skipped;
                    if (result == Visit.SKIP) skipped++;
                }
                start = end + 1;
            }
        }

        if (oversized || (!remainder.isEmpty() && emit(remainder.toString(), line + 1, visitor) == Visit.SKIP)) skipped++;
        return skipped;
    }

    private Visit emit(String content, long line, Visitor visitor) {
        if (content.isBlank()) return Visit.CONTINUE;
        Request parsed = parse(content, line);
        if (parsed == null) return Visit.SKIP;
        return visitor.visit(parsed) ? Visit.CONTINUE : Visit.STOP;
    }

    Request parse(String value, long line) {
        int begin = value.charAt(0) == '\ufeff' ? 1 : 0;
        int ipEnd = tokenEnd(value, begin);
        int open = value.indexOf('[', ipEnd);
        if (ipEnd == begin || open == -1) return null;
        int close = value.indexOf(']', open + 1);
        if (close - open != 27) return null;
        long timestamp = timestamp(value, open + 1);
        if (timestamp == Long.MIN_VALUE) return null;

        int quote = skipWhitespace(value, close + 1);
        if (quote >= value.length() || value.charAt(quote) != '"') return null;
        int requestEnd = endQuote(value, quote + 1);
        if (requestEnd == -1) return null;

        int statusStart = skipWhitespace(value, requestEnd + 1);
        int statusEnd = tokenEnd(value, statusStart);
        if (statusEnd - statusStart != 3) return null;
        int status = digits(value, statusStart, 3);
        if (status < 100 || status > 599) return null;
        int bytesStart = skipWhitespace(value, statusEnd);
        int bytesEnd = tokenEnd(value, bytesStart);
        if (bytesStart == bytesEnd) return null;
        long bytes;
        try {
            bytes = value.charAt(bytesStart) == '-' && bytesEnd == bytesStart + 1
                    ? 0 : Long.parseLong(value, bytesStart, bytesEnd, 10);
        } catch (NumberFormatException ignored) {
            return null;
        }
        if (bytes < 0) return null;

        String request = value.substring(quote + 1, requestEnd);
        int methodEnd = tokenEnd(request, 0);
        int targetStart = skipWhitespace(request, methodEnd);
        if (targetStart >= request.length()) {
            return new Request(line, timestamp, value.substring(begin, ipEnd), "—", "—", status, bytes);
        }
        int protocolStart = request.lastIndexOf(" HTTP/");
        int targetEnd = protocolStart > targetStart ? protocolStart : request.length();
        return new Request(line, timestamp, value.substring(begin, ipEnd), request.substring(0, methodEnd),
                request.substring(targetStart, targetEnd), status, bytes);
    }

    private long timestamp(String value, int i) {
        if (value.charAt(i + 2) != '/' || value.charAt(i + 6) != '/' || value.charAt(i + 11) != ':'
                || value.charAt(i + 14) != ':' || value.charAt(i + 17) != ':' || value.charAt(i + 20) != ' ') {
            return Long.MIN_VALUE;
        }
        char sign = value.charAt(i + 21);
        int hour = digits(value, i + 12, 2);
        int minute = digits(value, i + 15, 2);
        int second = digits(value, i + 18, 2);
        int offsetHour = digits(value, i + 22, 2);
        int offsetMinute = digits(value, i + 24, 2);
        if ((sign != '+' && sign != '-') || hour < 0 || hour > 23 || minute < 0 || minute > 59
                || second < 0 || second > 59 || offsetHour < 0 || offsetHour > 23 || offsetMinute < 0 || offsetMinute > 59) {
            return Long.MIN_VALUE;
        }

        if (!value.regionMatches(i, previousDate, 0, 11)) {
            int month = switch (value.substring(i + 3, i + 6).toLowerCase(java.util.Locale.ROOT)) {
                case "jan" -> 1;
                case "feb" -> 2;
                case "mar" -> 3;
                case "apr" -> 4;
                case "may" -> 5;
                case "jun" -> 6;
                case "jul" -> 7;
                case "aug" -> 8;
                case "sep" -> 9;
                case "oct" -> 10;
                case "nov" -> 11;
                case "dec" -> 12;
                default -> 0;
            };
            int year = digits(value, i + 7, 4);
            int day = digits(value, i, 2);
            if (year < 1 || month == 0 || day < 1) return Long.MIN_VALUE;
            try {
                epochDay = LocalDate.of(year, month, day).toEpochDay();
            } catch (DateTimeException ignored) {
                return Long.MIN_VALUE;
            }
            previousDate = value.substring(i, i + 11);
        }
        long offset = 60L * (offsetHour * 60L + offsetMinute) * (sign == '-' ? -1 : 1);
        return (epochDay * 86_400L + hour * 3_600L + minute * 60L + second - offset) * 1_000L;
    }

    private static int digits(String value, int start, int count) {
        int number = 0;
        for (int i = start; i < start + count; i++) {
            int digit = value.charAt(i) - '0';
            if (digit < 0 || digit > 9) return -1;
            number = number * 10 + digit;
        }
        return number;
    }

    private static int endQuote(String value, int offset) {
        for (int i = offset; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == '"') return i;
            if (current == '\\') i++;
        }
        return -1;
    }

    private static int skipWhitespace(String value, int offset) {
        while (offset < value.length() && Character.isWhitespace(value.charAt(offset))) offset++;
        return offset;
    }

    private static int tokenEnd(String value, int offset) {
        while (offset < value.length() && !Character.isWhitespace(value.charAt(offset))) offset++;
        return offset;
    }
}
