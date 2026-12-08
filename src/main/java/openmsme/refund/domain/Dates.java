package openmsme.refund.domain;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Month;
import java.util.Locale;

/** Reads the date spellings found in GST and ICEGATE downloads and spreadsheets. */
public final class Dates {

    private Dates() {
    }

    /**
     * Accepts 2026-10-05, 05-10-2026, 05/10/2026, 05.10.2026, 05-Oct-2026 and
     * 05-Oct-26 (day first: Indian convention). Blank is null.
     */
    public static LocalDate parse(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            if (s.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
                String[] p = s.split("-");
                return LocalDate.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
            }
            String[] p = s.split("[-/.\\s]+");
            if (p.length == 3 && p[0].matches("\\d{1,2}") && p[2].matches("\\d{2}|\\d{4}")) {
                int day = Integer.parseInt(p[0]);
                int year = Integer.parseInt(p[2]);
                if (p[2].length() == 2) {
                    year += 2000;
                }
                int month;
                if (p[1].matches("\\d{1,2}")) {
                    month = Integer.parseInt(p[1]);
                } else {
                    month = monthOf(p[1]);
                }
                return LocalDate.of(year, month, day);
            }
        } catch (DateTimeException | NumberFormatException e) {
            throw new IllegalArgumentException("'" + s + "' is not a real date");
        }
        throw new IllegalArgumentException("'" + s + "' is not a date (use YYYY-MM-DD or DD-MM-YYYY)");
    }

    private static int monthOf(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        for (Month m : Month.values()) {
            if (n.length() >= 3 && m.name().startsWith(n)) {
                return m.getValue();
            }
        }
        throw new DateTimeException("bad month");
    }

    /** The YYYY-MM return period a date falls in. */
    public static String period(LocalDate d) {
        return d == null ? "" : String.format("%04d-%02d", d.getYear(), d.getMonthValue());
    }
}
