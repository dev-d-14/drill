package app.sthira;

import static org.junit.Assert.assertEquals;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** Runs on GitHub Actions. Holidays that arrive from several calendars, and where all-day events land. */
public class CalDedupeTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 26);

    private static Cal.Ev allDay(String title, LocalDate d) {
        Cal.Ev e = new Cal.Ev();
        e.title = title;
        e.allDay = true;
        e.begin = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        e.end = d.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        Cal.place(e, IST);
        return e;
    }

    private static Cal.Ev timed(String title, LocalDateTime start, int minutes) {
        Cal.Ev e = new Cal.Ev();
        e.title = title;
        e.begin = start.atZone(IST).toInstant().toEpochMilli();
        e.end = e.begin + minutes * 60_000L;
        Cal.place(e, IST);
        return e;
    }

    @Test
    public void sameHolidayFromThreeCalendars() {
        List<Cal.Ev> in = new ArrayList<>();
        in.add(allDay("Republic Day", DAY));
        in.add(allDay("republic  day ", DAY));
        in.add(allDay("Republic Day", DAY));
        List<Cal.Ev> out = Cal.dedupe(in);
        assertEquals(1, out.size());
        assertEquals("Republic Day", out.get(0).title);
    }

    @Test
    public void differentEventsStay() {
        List<Cal.Ev> in = new ArrayList<>();
        in.add(allDay("Republic Day", DAY));
        in.add(allDay("Republic Day", DAY.plusYears(1)));
        in.add(allDay("Exam", DAY));
        in.add(timed("Republic Day", DAY.atTime(9, 0), 60));
        in.add(timed("Standup", DAY.atTime(9, 0), 15));
        in.add(timed("Standup", DAY.atTime(17, 0), 15));
        in.add(timed("standup", DAY.atTime(17, 0), 30));
        assertEquals(6, Cal.dedupe(in).size());
    }

    @Test
    public void allDayLandsOnItsOwnDate() {
        Cal.Ev e = allDay("Republic Day", DAY);
        assertEquals(DAY, e.first);
        assertEquals(DAY, e.last);

        // Stored at local midnights by some sync adapters: still the 26th, not the 25th.
        Cal.Ev local = new Cal.Ev();
        local.allDay = true;
        local.begin = DAY.atStartOfDay(IST).toInstant().toEpochMilli();
        local.end = DAY.plusDays(1).atStartOfDay(IST).toInstant().toEpochMilli();
        Cal.place(local, IST);
        assertEquals(DAY, local.first);
        assertEquals(DAY, local.last);

        // A three-day festival.
        Cal.Ev span = allDay("Pongal", DAY);
        span.end = DAY.plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        Cal.place(span, IST);
        assertEquals(DAY.plusDays(2), span.last);
    }
}
