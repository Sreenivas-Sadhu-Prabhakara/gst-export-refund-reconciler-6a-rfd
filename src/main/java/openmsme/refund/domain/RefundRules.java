package openmsme.refund.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * The refund rules that changed in late 2026, in one place. Source of all of
 * them: Notification 05/2026-Central Tax, 26 October 2026,
 * https://taxguru.in/wp-content/uploads/2026/10/central-tax-notification-no-05-2026-gst-rules-amended-for-2026-27.pdf
 */
public final class RefundRules {

    /** Paras 1(2), 20 and 21: the new time limits, and para 19(v)(b): the end of the 1.5 times cap. */
    public static final LocalDate CHANGED = LocalDate.of(2026, 11, 1);

    /** First return period wholly after the 1.5 times cap in rule 89(4)(C) was removed. */
    static final String FIRST_UNCAPPED_PERIOD = Dates.period(CHANGED);

    /** Rules 90(2) and 91(2) for applications filed before {@link #CHANGED}: calendar days. */
    public static final int OLD_ACK_DAYS = 15;
    public static final int OLD_PROVISIONAL_DAYS = 7;

    /** Rules 90(2), 90(3) and 90(3A): calendar days from filing, after which the claim is deemed acknowledged. */
    public static final int ACK_DAYS = 10;
    /** Rule 91(2): working days from the acknowledgement. */
    public static final int PROVISIONAL_WORKING_DAYS = 3;

    private RefundRules() {
    }

    /** The notification has no rule for claims pending on the day; the date of filing decides here. */
    public static boolean newLimits(LocalDate filedOn) {
        return !filedOn.isBefore(CHANGED);
    }

    /** Counts Monday to Friday. shortcut: gazetted holidays are not known here, so the true date can be later. */
    public static LocalDate plusWorkingDays(LocalDate from, int days) {
        LocalDate d = from;
        for (int left = days; left > 0;) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                left--;
            }
        }
        return d;
    }
}
