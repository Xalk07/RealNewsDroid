package com.realnews.droid.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Feed date parsing: RFC 822 (RSS pubDate), ISO 8601 (Atom), plus a few
 * common sloppy variants. Ported from RNUtils.parseDateString.
 */
public final class DateParser {

    private DateParser() {
    }

    private static final String[] RFC822 = {
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss",
            "dd MMM yyyy HH:mm:ss Z",
            "dd MMM yyyy HH:mm:ss",
    };

    private static final String[] ISO8601 = {
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSz",
            "yyyy-MM-dd'T'HH:mm:ssz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
    };

    /** @return epoch millis, or 0 when the date cannot be parsed. */
    public static long parse(String dateString) {
        if (dateString == null) return 0;
        String s = dateString.trim();
        if (s.length() == 0) return 0;

        // Some feeds emit "GMT+03:00", SimpleDateFormat does not understand GMT+hh:mm
        if (s.startsWith("GMT+") || s.startsWith("GMT-")) {
            s = s.substring(3);
        }

        for (String pattern : RFC822) {
            long t = tryParse(s, pattern);
            if (t > 0) return t;
        }
        for (String pattern : ISO8601) {
            long t = tryParse(s, pattern);
            if (t > 0) return t;
        }
        return 0;
    }

    private static long tryParse(String s, String pattern) {
        try {
            SimpleDateFormat df = new SimpleDateFormat(pattern, Locale.US);
            df.setLenient(false);
            if (pattern.endsWith("'Z'") || pattern.contains("z")) {
                // keep the timezone that is written in the string
            } else if (!pattern.contains("Z") && !pattern.contains("X") && !pattern.contains("z")) {
                // No zone in the pattern: assume the local zone (common for feeds
                // that omit the offset).
                df.setTimeZone(TimeZone.getDefault());
            }
            Date d = df.parse(s);
            if (d != null) return d.getTime();
        } catch (Exception ignore) {
        }
        return 0;
    }

    /** Format an epoch millis timestamp for the metadata table (medium date + time). */
    public static String formatDateTime(long epochMillis) {
        java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        return df.format(new java.util.Date(epochMillis));
    }
}
