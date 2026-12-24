package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import oracle.jdbc.OracleConnection;

/**
 * The exact text of every value refusal, pinned in a reference file before step 2 of decision 0002 moves them into
 * {@code Refusal} values and a {@code Where} (#572), as {@link TypeFamiliesTextTest} pins the type refusals (#564).
 * Each Oracle type takes each value through the checks a value meets on its way, each on its own: what is sent, the
 * range of a {@code NUMBER} and of a date, what a {@code BINARY_*} holds, the declared length, and the database's
 * character set, a fake connection's, in two sets that are not Unicode. A refusal shows by its words, byte by byte; a
 * value taken, as it would go on.
 *
 * <p>A deliberate change regenerates the file, run with {@code -Dpenitent.refusals.update=true}: its diff shows every
 * case that changed.
 */
class ValueRefusalsTextTest {

	private static final String REFERENCE = "value-refusals.txt";

	private static final Where WHAT = new Where.Parameter("P", "APP.PKG.F");

	/** WE8MSWIN1252, a set of one byte with no emoji, and US7ASCII, with no accent either. */
	private static final List<Connection> SETS = List.of(connection(178), connection(1));

	private static final List<OracleScalar> TYPES = List.of(OracleScalar.of("NUMBER"),
			new OracleScalar("NUMBER", null, 5, 0), OracleScalar.of("PLS_INTEGER"), OracleScalar.of("INTEGER"),
			OracleScalar.of("BINARY_DOUBLE"), OracleScalar.of("BINARY_FLOAT"),
			new OracleScalar("VARCHAR2", null, null, null, 5, "B"), new OracleScalar("VARCHAR2", null, null, null, 3, "C"),
			new OracleScalar("NVARCHAR2", null, null, null, 3, null), new OracleScalar("CHAR", null, null, null, 2, "B"),
			OracleScalar.of("VARCHAR2"), OracleScalar.of("CLOB"), new OracleScalar("RAW", null, null, null, 4, null),
			OracleScalar.of("BLOB"), OracleScalar.of("DATE"), OracleScalar.of("TIMESTAMP"),
			OracleScalar.of("TIMESTAMP WITH TIME ZONE"), new OracleScalar("INTERVAL DAY TO SECOND", null, 2, 3),
			new OracleScalar("INTERVAL YEAR TO MONTH", null, 2, null));

	private static final List<Object> VALUES = List.of(7, Long.MAX_VALUE, 9007199254740993L, 16777217,
			new BigDecimal("1.5"), new BigDecimal("12345"), new BigDecimal("1E+126"), new BigDecimal("-1E+126"),
			new BigDecimal("1E-131"), new BigDecimal("1.23456789"), BigInteger.TEN.pow(130), 1.5d, 1e300d, Double.NaN,
			Double.POSITIVE_INFINITY, Float.NaN, Float.NEGATIVE_INFINITY, 1.1f, "", "1.5", "1,5", "abc", "12345",
			"123456", "ab", "abc ", "çã", "€", "😀", "日本語", new byte[4], new byte[5], LocalDate.of(2024, 2, 29),
			LocalDate.of(-4713, 1, 1), LocalDate.of(-4714, 12, 31), LocalDate.of(10000, 1, 1),
			LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_999),
			OffsetDateTime.of(9999, 12, 31, 23, 0, 0, 0, ZoneOffset.ofHours(-3)),
			ZonedDateTime.of(-4713, 1, 1, 0, 0, 0, 0, ZoneId.of("America/Sao_Paulo")), Duration.ofDays(1),
			Duration.ofDays(100), Duration.ofNanos(1), Duration.ofMillis(1500), Duration.ofDays(-99), Duration.ofDays(-100),
			Duration.ofNanos(-1), Duration.ofMillis(-1500), Period.ofYears(-99), Period.ofYears(-100), Period.ofMonths(-14),
			Period.ofYears(1), Period.ofYears(100),
			Period.ofDays(3), Period.ofMonths(14), "+01 02:03:04.5", "1 2:3:4", "+01 02:03:04.5678", "+100 00:00:00",
			"P1D", "+01-02", "+100-00", "1-2", "P1Y", "+01 24:00:00", "+01 02:03:04.1234567891", "+01-13",
			new StringBuilder("12"), new java.util.concurrent.atomic.AtomicInteger(1), true);

	/** A flag's literals of {@code @PlsqlBoolean}, as an attribute or an element of a {@code BINARY_*} gets them. */
	private static final List<String> LITERALS = List.of("1", "0", "-1", "1.1", "0.1", "16777217", "abc", " 1 ");

	@Test
	@DisplayName("every value refusal, of each type for each value and each check, as pinned")
	void as_pinned() throws IOException {
		List<String> lines = lines();
		if (Boolean.getBoolean("penitent.refusals.update")) {
			Path file = Path.of("src/test/resources", getClass().getPackageName().replace('.', '/'), REFERENCE);
			Files.createDirectories(file.getParent());
			Files.write(file, lines, StandardCharsets.UTF_8);
			return;
		}
		List<String> pinned;
		try (InputStream in = getClass().getResourceAsStream(REFERENCE)) {
			if (in == null) {
				fail(REFERENCE + " is missing: run with -Dpenitent.refusals.update=true to write it");
				return;
			}
			pinned = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
		List<String> changed = new ArrayList<>();
		for (int i = 0; i < Math.max(lines.size(), pinned.size()); i++) {
			String now = i < lines.size() ? lines.get(i) : "(none)";
			String then = i < pinned.size() ? pinned.get(i) : "(none)";
			if (!now.equals(then)) {
				changed.add("line " + (i + 1) + "\n  pinned: " + then + "\n  now:    " + now);
			}
		}
		assertThat(changed).as("refusals that changed; if meant, run with -Dpenitent.refusals.update=true")
				.isEmpty();
	}

	/**
	 * One line per check, {@code TYPE | value | check | the refusal or what goes on}: first what is sent, then, if it
	 * goes on, each later check on what was sent, the character set's in each set.
	 */
	private static List<String> lines() {
		List<String> lines = new ArrayList<>();
		for (OracleScalar type : TYPES) {
			for (Object value : VALUES) {
				String name = type.shown() + shownLength(type) + " | " + shown(value);
				Object[] sent = new Object[1];
				String outcome = outcome(() -> sent[0] = TextConversions.toSend(value, type, WHAT));
				lines.add(name + " | sent | " + outcome);
				if (!outcome.startsWith("taken")) {
					continue;
				}
				Object going = sent[0];
				lines.add(name + " | NUMBER range | " + outcome(() -> {
					OracleNumberLimits.requireWithinIfNumber(going);
					return going;
				}));
				lines.add(name + " | date range | " + outcome(() -> {
					OracleDatetimeLimits.requireWithinIfDate(going);
					return going;
				}));
				if (type.isBinaryFloatingPoint()) {
					lines.add(name + " | binary encoded | "
							+ outcome(() -> BinaryFloatingPoint.encoded(going, type.type())));
				}
				lines.add(name + " | declared length | " + outcome(() -> {
					DeclaredLength.requireWithin(going, type, WHAT, io.github.rponte.penitent.internal.dialect.Session.of(SETS.get(0)));
					return going;
				}));
				if (going instanceof String) {
					for (int set = 0; set < SETS.size(); set++) {
						Connection connection = SETS.get(set);
						lines.add(name + " | character set " + (set == 0 ? "WE8MSWIN1252" : "US7ASCII") + " | "
								+ outcome(() -> {
									DatabaseCharset.requireHeld(going, type, WHAT, connection);
									return going;
								}));
					}
				}
			}
		}
		for (OracleScalar type : TYPES) {
			if (type.isBinaryFloatingPoint()) {
				for (String literal : LITERALS) {
					lines.add(type.shown() + " | literal '" + literal + "' | binary encoded | "
							+ outcome(() -> BinaryFloatingPoint.encoded(literal, type.type())));
				}
			}
		}
		return lines;
	}

	private static String shownLength(OracleScalar type) {
		if (type.length() == null && type.precision() == null) {
			return "";
		}
		return " [" + type.precision() + "," + type.scale() + "," + type.length() + "," + type.charUsed() + "]";
	}

	private static String outcome(Supplier<Object> check) {
		try {
			return "taken as " + shown(check.get());
		} catch (PlsqlMappingException e) {
			return e.getClass().getSimpleName() + ": " + e.getMessage().replace("\n", "\\n");
		}
	}

	private static String shown(Object value) {
		if (value == null) {
			return "null";
		}
		if (value instanceof byte[] bytes) {
			return "byte[" + bytes.length + "]";
		}
		return value.getClass().getSimpleName() + " " + value;
	}

	/** A connection whose database's character set is {@code charset}, as the driver gives its id, on 23ai. */
	private static Connection connection(int charset) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(
				ValueRefusalsTextTest.class.getClassLoader(), new Class<?>[] { DatabaseMetaData.class },
				(proxy, method, args) -> switch (method.getName()) {
				case "getDatabaseMajorVersion", "getDriverMajorVersion" -> 23;
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> throw new UnsupportedOperationException(method.getName());
				});
		Object[] self = new Object[1];
		self[0] = Proxy.newProxyInstance(ValueRefusalsTextTest.class.getClassLoader(),
				new Class<?>[] { OracleConnection.class }, (proxy, method, args) -> switch (method.getName()) {
				case "getStructAttrCsId" -> (short) charset;
				case "getMetaData" -> metadata;
				case "unwrap" -> proxy;
				case "isWrapperFor" -> true;
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				case "toString" -> "fake connection in charset " + charset;
				default -> throw new UnsupportedOperationException(method.getName() + Arrays.toString(args));
				});
		return (Connection) self[0];
	}
}
