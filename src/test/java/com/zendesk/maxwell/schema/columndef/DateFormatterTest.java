package com.zendesk.maxwell.schema.columndef;

import org.junit.Test;

import java.sql.Timestamp;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;

public class DateFormatterTest {
	private static final long MIN_MICROS = -30610224000000000L; // 1000-01-01 00:00:00 UTC
	private static final long CUTOVER_MICROS = -12219292800000000L; // 1582-10-15 00:00:00 UTC
	private static final long MAX_MICROS = 253402300799999999L; // 9999-12-31 23:59:59.999999 UTC

	private void assertMatchesCalendar(long micros) {
		Timestamp ts = DateFormatter.extractTimestamp(micros);
		String calendarDateTime = DateFormatter.formatDateTime(micros, ts);
		for ( long fsp = 0; fsp <= 6; fsp++ ) {
			String expected = ColumnDefWithLength.appendFractionalSeconds(calendarDateTime, ts.getNanos(), fsp);
			String actual = DateFormatter.formatDateTimeMicros(micros, fsp);
			assertNotNull("micros=" + micros + " fsp=" + fsp, actual);
			assertEquals("micros=" + micros + " fsp=" + fsp, expected, actual);
		}
		assertEquals("micros=" + micros, calendarDateTime.substring(0, calendarDateTime.indexOf(' ')), DateFormatter.formatDate(micros));
	}

	@Test
	public void testMicrosMatchCalendarFormatting() {
		// the fast path is disabled on JVMs whose default calendar is not Gregorian
		assumeTrue(Calendar.getInstance(TimeZone.getTimeZone("UTC")).getClass() == GregorianCalendar.class);
		long[] edges = {
			0L, -1L, 1L, 999999L, -999999L, -1000000L, 86399999999L, -86400000000L,
			MAX_MICROS, 951782400000000L /* 2000-02-29 */, 4107542400000000L /* 2100-03-01 */,
			-12219292800000000L /* 1582-10-15 */, 1796374643123456L
		};
		for ( long micros : edges )
			assertMatchesCalendar(micros);

		Random random = new Random(315L);
		for ( int i = 0; i < 200000; i++ )
			assertMatchesCalendar(CUTOVER_MICROS + (long) (random.nextDouble() * (MAX_MICROS - CUTOVER_MICROS)));
	}

	@Test
	public void testFallsBackBeforeGregorianCutover() {
		assertNull(DateFormatter.formatDateTimeMicros(CUTOVER_MICROS - 1, 6));
		assertNull(DateFormatter.formatDateTimeMicros(0L, 7));
		// pre-1582 values keep the existing Calendar (Julian) output, e.g. 0999-12-27 on a Gregorian JVM
		String calendarDateTime = DateFormatter.formatDateTime(MIN_MICROS, DateFormatter.extractTimestamp(MIN_MICROS));
		assertEquals(calendarDateTime.substring(0, calendarDateTime.indexOf(' ')), DateFormatter.formatDate(MIN_MICROS));
	}

	@Test
	public void testNonGregorianDefaultLocaleKeepsCalendarOutput() throws Exception {
		Locale previous = Locale.getDefault();
		Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
		Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		Locale.setDefault(new Locale("th", "TH"));
		AtomicReference<Throwable> failure = new AtomicReference<>();
		try {
			// DateFormatter's calendars are thread-local, so a fresh thread picks up the Buddhist calendar
			Thread thread = new Thread(() -> {
				try {
					long micros = 1796374643123456L;
					Timestamp ts = DateFormatter.extractTimestamp(micros);
					String calendarDateTime = DateFormatter.formatDateTime(micros, ts);
					assertEquals("2569-12-04", calendarDateTime.substring(0, 10));
					assertNull(DateFormatter.formatDateTimeMicros(micros, 6));
					assertEquals("2569-12-04", DateFormatter.formatDate(micros));
				} catch ( Throwable t ) {
					failure.set(t);
				}
			});
			thread.start();
			thread.join();
		} finally {
			Locale.setDefault(previous);
			Locale.setDefault(Locale.Category.FORMAT, previousFormat);
			Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		}
		if ( failure.get() != null )
			throw new AssertionError(failure.get());
	}
}
