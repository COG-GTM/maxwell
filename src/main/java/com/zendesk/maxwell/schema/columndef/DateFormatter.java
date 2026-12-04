package com.zendesk.maxwell.schema.columndef;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

public class DateFormatter {
	private static final TimeZone UTC_ZONE = TimeZone.getTimeZone("UTC");
	private static final ThreadLocal<Calendar> calendarThreadLocal = ThreadLocal.withInitial(() -> Calendar.getInstance());
	private static final ThreadLocal<Calendar> calendarUTCThreadLocal = ThreadLocal.withInitial(() -> Calendar.getInstance(UTC_ZONE));
	private static final ThreadLocal<StringBuilder> stringBuilderThreadLocal = ThreadLocal.withInitial(() -> new StringBuilder(32));
	// GregorianCalendar switches to the Julian calendar before 1582-10-15 UTC; keep the Calendar path there.
	private static final long GREGORIAN_CUTOVER_MICROS = -12219292800000L * 1000L;
	private static final int[] POW10 = {1, 10, 100, 1000, 10000, 100000, 1000000};

	public static Timestamp extractTimestamp(Object value) throws IllegalArgumentException {
		if (value instanceof Long) {
			Long micros = (Long) value;
			long millis = floorDiv(micros, 1000L);
			Timestamp t = new Timestamp(millis);
			long microsOnly = floorMod(micros, (long) 1000000);
			t.setNanos((int) microsOnly * 1000);
			return t;
		} else if (value instanceof Timestamp) {
			return (Timestamp) value;
		} else if ( value instanceof Date ) {
			Long time = ((Date) value).getTime();
			return new Timestamp(time);
		}  else if ( value instanceof LocalDateTime) {
			return Timestamp.valueOf((LocalDateTime) value);
		} else
			throw new IllegalArgumentException("couldn't extract date/time out of " + value);
	}

	/*
		this function is a little roundabout in order to avoid allocations.
		there's an easier version where we cast val to a string,
		but it's a bit heavier on the heap.
	*/

	private static void zeroPad(StringBuilder sb, int val, int width) {
		int digits;
		if ( val < 10 )
			digits = 1;
		else if ( val < 100 )
			digits = 2;
		else if ( val < 1000 )
			digits = 3;
		else if ( val < 10000 )
			digits = 4;
		else
			digits = 99999999;

		int padding = width - digits;
		for (int i = 0; i < padding; i++) {
			sb.append(0);
		}
		sb.append(val);
	}

	private static String formatDate(Calendar cal) {
		StringBuilder sb = stringBuilderThreadLocal.get();
		sb.setLength(0);

		zeroPad(sb, cal.get(Calendar.YEAR), 4);
		sb.append("-");
		zeroPad(sb, cal.get(Calendar.MONTH) + 1, 2);
		sb.append("-");
		zeroPad(sb, cal.get(Calendar.DAY_OF_MONTH), 2);
		return sb.toString();

	}

	private static String formatDateTime(Calendar cal) {
		StringBuilder sb = stringBuilderThreadLocal.get();
		sb.setLength(0);

		zeroPad(sb, cal.get(Calendar.YEAR), 4);
		sb.append("-");
		zeroPad(sb, cal.get(Calendar.MONTH) + 1, 2);
		sb.append("-");
		zeroPad(sb, cal.get(Calendar.DAY_OF_MONTH), 2);
		sb.append(" ");
		zeroPad(sb, cal.get(Calendar.HOUR_OF_DAY), 2);
		sb.append(":");
		zeroPad(sb, cal.get(Calendar.MINUTE), 2);
		sb.append(":");
		zeroPad(sb, cal.get(Calendar.SECOND), 2);
		return sb.toString();
	}

	/*
		binlog DATE/DATETIME/TIMESTAMP values arrive as UTC epoch micros; format them with
		integer civil-date math instead of a Calendar round trip. Returns false when the
		Calendar path must be used.
	*/
	private static boolean appendUTCDate(StringBuilder sb, long micros) {
		// non-Gregorian default locales (th_TH Buddhist, ja_JP_JP imperial) keep the Calendar path
		if ( micros < GREGORIAN_CUTOVER_MICROS || calendarUTCThreadLocal.get().getClass() != GregorianCalendar.class )
			return false;

		long z = floorDiv(floorDiv(micros, 1000000L), 86400L) + 719468L;
		long era = floorDiv(z, 146097L);
		int doe = (int) (z - era * 146097L);
		int yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
		int doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
		int mp = (5 * doy + 2) / 153;
		int day = doy - (153 * mp + 2) / 5 + 1;
		int month = mp < 10 ? mp + 3 : mp - 9;
		long year = yoe + era * 400 + (month <= 2 ? 1 : 0);

		zeroPad(sb, (int) year, 4);
		sb.append('-');
		zeroPad(sb, month, 2);
		sb.append('-');
		zeroPad(sb, day, 2);
		return true;
	}

	public static String formatDateTimeMicros(long micros, long fractionalDigits) {
		if ( fractionalDigits < 0 || fractionalDigits > 6 )
			return null;

		StringBuilder sb = stringBuilderThreadLocal.get();
		sb.setLength(0);
		if ( !appendUTCDate(sb, micros) )
			return null;

		long secs = floorDiv(micros, 1000000L);
		int secOfDay = (int) floorMod(secs, 86400L);
		sb.append(' ');
		zeroPad(sb, secOfDay / 3600, 2);
		sb.append(':');
		zeroPad(sb, secOfDay / 60 % 60, 2);
		sb.append(':');
		zeroPad(sb, secOfDay % 60, 2);

		if ( fractionalDigits > 0 ) {
			int width = (int) fractionalDigits;
			int fractional = (int) floorMod(micros, 1000000L) / POW10[6 - width];
			sb.append('.');
			for ( int i = width - 1; i > 0 && fractional < POW10[i]; i-- )
				sb.append('0');
			sb.append(fractional);
		}
		return sb.toString();
	}

	public static String formatDate(Object value) {
		Calendar cal;

		if ( value instanceof Long ) {
			StringBuilder sb = stringBuilderThreadLocal.get();
			sb.setLength(0);
			if ( appendUTCDate(sb, (Long) value) )
				return sb.toString();
		}

		if ( value instanceof Long ) {
			cal = calendarUTCThreadLocal.get();
			cal.setTimeInMillis(floorDiv((Long) value, 1000L));
		} else {
			cal = calendarThreadLocal.get();
			cal.setTimeInMillis(extractTimestamp(value).getTime());
		}

		return formatDate(cal);
	}


	public static String formatDateTime(Object value, Timestamp ts) {
		Calendar cal;

		if ( value instanceof Long ) {
			cal = calendarUTCThreadLocal.get();
		} else {
			cal = calendarThreadLocal.get();
		}

		cal.setTimeInMillis(ts.getTime());

		return formatDateTime(cal);
	}

	private static long floorDiv(long a, long b) {
		return ((a < 0)?(a - (b - 1)):a) / b;
	}

	private static long floorMod(long x, long y) {
		return x - floorDiv(x, y) * y;
	}
}
