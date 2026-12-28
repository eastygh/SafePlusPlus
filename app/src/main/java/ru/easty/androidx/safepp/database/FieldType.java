package ru.easty.androidx.safepp.database;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;

public enum FieldType {
    TEXT, NUMBER, DATE, EXPIRY;

    private static final Pattern MONTH_YEAR = Pattern.compile("(?:0[1-9]|1[0-2])/[0-9]{2}");
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy", Locale.ROOT);

    public static String expiry(String value, FieldType source, ZoneId zone) {
        if (EXPIRY.valid(value)) return value;
        if (source == DATE) {
            LocalDate parsed = date(value, zone);
            return parsed == null ? null : parsed.format(EXPIRY_FORMAT);
        }
        if (value.matches("[0-9]{4}")) {
            String formatted = value.substring(0, 2) + "/" + value.substring(2);
            if (EXPIRY.valid(formatted)) return formatted;
        }
        return null;
    }

    private static final DateTimeFormatter RUSSIAN = DateTimeFormatter
            .ofPattern("dd.MM.uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern DECIMAL = Pattern.compile("[+-]?[0-9]+(?:[.,][0-9]+)?");
    private static final Pattern MILLIS = Pattern.compile("-?[0-9]{1,15}");

    public static boolean numeric(String value) {
        return value.isEmpty() || DECIMAL.matcher(value).matches();
    }

    /** Legacy timestamps are milliseconds, including short and negative values. */
    public static LocalDate date(String value, ZoneId zone) {
        try {
            String input = value.strip();
            LocalDate result;
            if (MILLIS.matcher(input).matches()) {
                result = Instant.ofEpochMilli(Long.parseLong(input)).atZone(zone).toLocalDate();
            } else {
                result = LocalDate.parse(input, input.contains(".") ? RUSSIAN : DateTimeFormatter.ISO_LOCAL_DATE);
            }
            return result.getYear() >= 1 && result.getYear() <= 9999 ? result : null;
        } catch (DateTimeException | NumberFormatException badDate) {
            return null;
        }
    }

    public String display(String value, Locale locale) {
        if (this != DATE || value.isEmpty() || !locale.getLanguage().equals("ru")) return value;
        return LocalDate.parse(value).format(RUSSIAN);
    }

    public boolean valid(String value) {
        if (value.isEmpty() || this == TEXT) return true;
        if (this == EXPIRY) return MONTH_YEAR.matcher(value).matches();
        if (this == NUMBER) return numeric(value);
        LocalDate parsed = date(value, ZoneId.systemDefault());
        return parsed != null && parsed.toString().equals(value);
    }
}
