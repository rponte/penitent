package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import io.github.rponte.penitent.json.PlsqlJson;

/**
 * Each Oracle type takes the Java types of its family only, and refuses every other one, sent and read (#507): the
 * list below is the specification, every pair of a scalar Oracle type and a Java type Penitent carries checked
 * against it. Before, a pair no refusal named went to the driver: a {@code Period} reached an
 * {@code INTERVAL DAY TO SECOND} attribute as another value on each call, a {@code byte[]} a {@code VARCHAR2} element
 * as its {@code toString()}, an {@code Integer} 42 a {@code BOOLEAN} {@code IN OUT} as {@code FALSE}.
 */
class TypeFamiliesTest {

	enum Color {
		RED
	}

	/** Every Java type Penitent carries, primitives and the supertypes a parameter may be declared as. */
	static final List<Class<?>> JAVA = List.of(Integer.class, int.class, Long.class, long.class, Short.class,
			short.class, Byte.class, byte.class, BigInteger.class, BigDecimal.class, Double.class, double.class,
			Float.class, float.class, Number.class, Boolean.class, boolean.class, Color.class, UUID.class, String.class,
			CharSequence.class, Character.class, char.class, LocalDate.class, LocalDateTime.class,
			OffsetDateTime.class, ZonedDateTime.class, Instant.class, java.util.Date.class, java.sql.Date.class,
			Timestamp.class, Duration.class, Period.class, byte[].class, Clob.class, Blob.class, PlsqlJson.class);

	static final Set<Class<?>> NUMBERS = Set.of(Integer.class, int.class, Long.class, long.class, Short.class,
			short.class, Byte.class, byte.class, BigInteger.class, BigDecimal.class, Double.class, double.class,
			Float.class, float.class, Number.class);

	static final Set<Class<?>> NUMERIC_TEXT = Set.of(String.class, CharSequence.class);

	static final Set<Class<?>> BOOLEANS = Set.of(Boolean.class, boolean.class);

	static final Set<Class<?>> TEXTS = Set.of(String.class, CharSequence.class, Character.class, char.class,
			Color.class, UUID.class, PlsqlJson.class);

	static final Set<Class<?>> LOCAL = Set.of(LocalDate.class, LocalDateTime.class, java.util.Date.class,
			java.sql.Date.class, Timestamp.class);

	static final Set<Class<?>> ZONED = Set.of(OffsetDateTime.class, ZonedDateTime.class, Instant.class);

	/** An Oracle type, as the dictionary or a cursor's metadata spells it, and the Java types it takes. */
	record Family(OracleScalar oracle, Set<Class<?>> takes) {
	}

	@SafeVarargs
	static Set<Class<?>> union(Set<Class<?>>... sets) {
		java.util.HashSet<Class<?>> all = new java.util.HashSet<>();
		for (Set<Class<?>> set : sets) {
			all.addAll(set);
		}
		return all;
	}

	static OracleScalar plsInteger() {
		return new OracleScalar("BINARY_INTEGER", "PLS_INTEGER", null, null);
	}

	static final Set<Class<?>> NUMBER_TAKES = union(NUMBERS, NUMERIC_TEXT, BOOLEANS);

	static final Set<Class<?>> TEXT_TAKES = union(TEXTS, NUMBERS, BOOLEANS);

	static final List<Family> FAMILIES = List.of(
			new Family(OracleScalar.of("NUMBER"), NUMBER_TAKES),
			new Family(new OracleScalar("NUMBER", null, 10, 0), NUMBER_TAKES),
			new Family(plsInteger(), NUMBER_TAKES),
			new Family(OracleScalar.of("INTEGER"), NUMBER_TAKES),
			new Family(OracleScalar.of("FLOAT"), NUMBER_TAKES),
			new Family(OracleScalar.of("BINARY_DOUBLE"), NUMBER_TAKES),
			new Family(OracleScalar.of("BINARY_FLOAT"), NUMBER_TAKES),
			new Family(OracleScalar.of("VARCHAR2"), TEXT_TAKES),
			new Family(OracleScalar.of("CHAR"), TEXT_TAKES),
			new Family(OracleScalar.of("NVARCHAR2"), TEXT_TAKES),
			new Family(OracleScalar.of("NCHAR"), TEXT_TAKES),
			new Family(OracleScalar.of("LONG"), TEXT_TAKES),
			new Family(OracleScalar.of("CLOB"), union(TEXT_TAKES, Set.of(Clob.class))),
			new Family(OracleScalar.of("NCLOB"), union(TEXT_TAKES, Set.of(Clob.class))),
			new Family(OracleScalar.of("ROWID"), NUMERIC_TEXT),
			new Family(OracleScalar.of("UROWID"), NUMERIC_TEXT),
			new Family(OracleScalar.of("DATE"), LOCAL),
			new Family(OracleScalar.of("TIMESTAMP(6)"), LOCAL),
			new Family(OracleScalar.of("TIMESTAMP(6) WITH TIME ZONE"), ZONED),
			new Family(OracleScalar.of("TIMESTAMP(6) WITH LOCAL TIME ZONE"), ZONED),
			new Family(OracleScalar.of("TIMESTAMP WITH LOCAL TIME ZONE"), ZONED),
			new Family(OracleScalar.of("INTERVAL DAY(2) TO SECOND(6)"), union(Set.of(Duration.class), NUMERIC_TEXT)),
			new Family(OracleScalar.of("INTERVALDS"), union(Set.of(Duration.class), NUMERIC_TEXT)),
			new Family(OracleScalar.of("INTERVAL YEAR(2) TO MONTH"), union(Set.of(Period.class), NUMERIC_TEXT)),
			new Family(OracleScalar.of("INTERVALYM"), union(Set.of(Period.class), NUMERIC_TEXT)),
			new Family(OracleScalar.of("RAW"), Set.of(byte[].class)),
			new Family(OracleScalar.of("LONG RAW"), Set.of(byte[].class)),
			new Family(OracleScalar.of("BLOB"), Set.of(byte[].class, Blob.class)),
			new Family(OracleScalar.of("BOOLEAN"), BOOLEANS),
			new Family(OracleScalar.of("PL/SQL BOOLEAN"), BOOLEANS));

	/**
	 * What a value read takes besides: a String, the text of any value but bytes (#199) and a BOOLEAN, whose text was
	 * {@code true} as a parameter and {@code 1} as an attribute or an element.
	 */
	static boolean readsAsText(OracleScalar oracle, Class<?> java) {
		return java == String.class && !oracle.isRaw() && !oracle.shown().equals("BLOB") && !oracle.isBoolean();
	}

	/** A refusal, or the one of a date or a time with a time zone or without one, which every path checks too. */
	static String refused(String refusal, Family family, Class<?> java) {
		return refusal != null ? refusal
				: OracleType.of(OracleScalar.of(family.oracle().type().toUpperCase(Locale.ROOT))).timeZoneRefusal(boxed(java));
	}

	static Class<?> boxed(Class<?> type) {
		return type == int.class ? Integer.class : type == long.class ? Long.class : type == double.class
				? Double.class : type == float.class ? Float.class : type == boolean.class ? Boolean.class
						: type == char.class ? Character.class : type == short.class ? Short.class
								: type == byte.class ? Byte.class : type;
	}

	@TestFactory
	@DisplayName("each Oracle type takes the Java types of its family, sent, read and both ways, and refuses the others")
	Stream<DynamicTest> matrix() {
		List<DynamicTest> tests = new ArrayList<>();
		for (Family family : FAMILIES) {
			for (Class<?> java : JAVA) {
				boolean sent = family.takes().contains(java);
				// a CharSequence reads a text only, its value being a String, and a Number a number
				boolean read = (sent && !(java == CharSequence.class && !family.oracle().isText())
						&& !(java == Number.class && !family.oracle().isNumber())) || readsAsText(family.oracle(), java);
				String name = family.oracle().shown() + " | " + java.getSimpleName();
				tests.add(dynamicTest(name + " | sent", () -> assertThat(refused(OracleType.of(family.oracle()).refusal(java, OracleType.Direction.SENT), family, java)).as("sent").matches(r -> sent == (r == null),
								sent ? "taken" : "refused")));
				tests.add(dynamicTest(name + " | read", () -> assertThat(refused(OracleType.of(family.oracle()).refusal(java, OracleType.Direction.READ), family, java)).as("read").matches(r -> read == (r == null),
								read ? "taken" : "refused")));
				// an attribute's binding, which serves both ways; a value sent is checked again as it is
				tests.add(dynamicTest(name + " | both ways", () -> assertThat(refused(OracleType.of(family.oracle()).refusal(java, OracleType.Direction.BOTH_WAYS), family, java)).as("both ways")
						.matches(r -> (sent || read) == (r == null), sent || read ? "taken" : "refused")));
			}
		}
		return tests.stream();
	}

	@Test
	@DisplayName("the refusal names the Oracle type, the Java type, the types it takes and a converter as the way out")
	void message() {
		assertThat(OracleType.of(OracleScalar.of("NUMBER")).refusal(Character.class, OracleType.Direction.SENT)).isEqualTo(
				"a NUMBER, which takes a number, and a Character is not one: declare BigDecimal, Long or Integer,"
						+ " or a converter with @PlsqlConvert whose database type is one of them");
		assertThat(OracleType.of(OracleScalar.of("VARCHAR2")).refusal(Duration.class, OracleType.Direction.SENT)).isEqualTo(
				"a VARCHAR2, which takes a text, and a Duration is not one: declare String, formatting the value in"
						+ " Java as the routine expects it, or a converter with @PlsqlConvert whose database type is"
						+ " one of them");
		assertThat(OracleType.of(OracleScalar.of("BOOLEAN")).refusal(Integer.class, OracleType.Direction.READ)).isEqualTo(
				"a BOOLEAN, which takes a Boolean, and an Integer is not one: declare Boolean, or a converter with"
						+ " @PlsqlConvert whose database type is one of them");
		assertThat(OracleType.of(OracleScalar.of("BOOLEAN")).refusal(String.class, OracleType.Direction.READ)).isEqualTo(
				"a BOOLEAN, which takes a Boolean, and a String is not one: declare Boolean, or a converter with"
						+ " @PlsqlConvert whose database type is one of them");
		assertThat(OracleType.of(OracleScalar.of("INTERVAL DAY(2) TO SECOND(6)")).refusal(Period.class, OracleType.Direction.SENT))
				.isEqualTo("an INTERVAL DAY(2) TO SECOND(6), which takes a Duration, and a Period is not one: declare"
						+ " Duration, or a converter with @PlsqlConvert whose database type is one of them");
	}

	@Test
	@DisplayName("a pair a refusal of its own explains keeps it: a date to a text, a zone to a type without one")
	void own_refusals_first() {
		assertThat(OracleType.of(OracleScalar.of("VARCHAR2")).refusal(LocalDate.class, OracleType.Direction.SENT))
				.contains("session's date format");
		// refused by ScalarCodec.temporalRefusal, on every path, with its own message
		assertThat(OracleType.of(OracleScalar.of("TIMESTAMP(6) WITH TIME ZONE")).refusal(LocalDateTime.class, OracleType.Direction.SENT))
				.isNull();
		assertThat(OracleType.of(OracleScalar.of("RAW")).refusal(Integer.class, OracleType.Direction.SENT)).contains("only as a byte[]");
	}
}
