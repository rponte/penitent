package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import oracle.sql.TIMESTAMP;

/** What comes before the converters: choosing which one to use, {@code null} and the driver's types. */
class ScalarCodecTest {

	enum Status {
		NEW
	}

	@PlsqlBoolean(trueValue = "S", falseValue = "N")
	private static boolean annotated;

	private static Object write(Object value) {
		return ScalarCodec.encode(value, BooleanStrategy.text(null));
	}

	private static Object read(Object raw, Class<?> target) {
		return ScalarCodec.decode(raw, target, BooleanStrategy.text(null), null);
	}

	@Test
	@DisplayName("writes according to the type of the value")
	void choice_on_write() {
		Instant instant = Instant.parse("2018-01-15T10:30:00Z");

		assertThat(write(Status.NEW)).isEqualTo("NEW");
		assertThat(write(true)).isEqualTo("Y");
		assertThat(write(instant)).isEqualTo(instant.atZone(ZoneOffset.UTC));
		assertThat(write(LocalDate.parse("2018-01-15"))).isEqualTo(LocalDate.parse("2018-01-15"));
		assertThat(write(LocalDateTime.parse("2018-01-15T10:30:00"))).isEqualTo(LocalDateTime.parse("2018-01-15T10:30:00"));
	}

	@Test
	@DisplayName("a local date and time reach the driver as its own DATE and TIMESTAMP, built without the JVM's time zone")
	void for_driver() throws java.sql.SQLException {
		LocalDateTime gap = LocalDateTime.parse("2025-03-09T02:30:15");

		assertThat(ScalarCodec.forDriver(gap)).isInstanceOf(oracle.sql.TIMESTAMP.class);
		// read back with the library's own decoder, which every driver version has
		assertThat(OracleDatetimeCodec.decode(((oracle.sql.TIMESTAMP) ScalarCodec.forDriver(gap)).toBytes())).isEqualTo(gap);
		assertThat(OracleDatetimeCodec.decode(((oracle.sql.DATE) ScalarCodec.forDriver(gap.toLocalDate())).toBytes()))
				.isEqualTo(gap.toLocalDate().atStartOfDay());
		assertThat(ScalarCodec.forDriver("text")).isEqualTo("text");
	}

	@Test
	@DisplayName("reads according to the declared type")
	void choice_on_read() {
		assertThat(read("NEW", Status.class)).isEqualTo(Status.NEW);
		assertThat(read("Y", Boolean.class)).isEqualTo(true);
		assertThat(read("Y", boolean.class)).isEqualTo(true);
		assertThat(read(new BigDecimal("7"), Integer.class)).isEqualTo(7);
		assertThat(read(new BigDecimal("7"), String.class)).isEqualTo("7");
	}

	@Test
	@DisplayName("uses the given literals")
	void literals() throws Exception {
		BooleanStrategy sn = BooleanStrategy.text(
				ScalarCodecTest.class.getDeclaredField("annotated").getAnnotation(PlsqlBoolean.class));

		assertThat(ScalarCodec.encode(true, sn)).isEqualTo("S");
		assertThat(ScalarCodec.decode("S", Boolean.class, sn, null)).isEqualTo(true);
	}

	@Test
	@DisplayName("null stays null in both directions, even for a type it does not know")
	void null_value() {
		assertThat(write(null)).isNull();
		assertThat(read(null, String.class)).isNull();
		assertThat(read(null, StringBuilder.class)).isNull();
	}

	@Test
	@DisplayName("null in a primitive is an error, and says what to declare")
	void null_in_primitive() {
		assertThatThrownBy(() -> read(null, short.class))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NULL does not fit in short; declare Short");
	}

	@Test
	@DisplayName("unknown type: goes as is, and only comes back if the driver returns that class")
	void unknown_type() {
		Object value = new StringBuilder("x");

		assertThat(write(value)).isSameAs(value);
		assertThat(read(value, StringBuilder.class)).isSameAs(value);
		assertThat(read(value, CharSequence.class)).isSameAs(value);
		assertThatThrownBy(() -> read("x", StringBuilder.class))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cannot convert java.lang.String to java.lang.StringBuilder");
	}

	@Test
	@DisplayName("a format or range error comes out as PlsqlMappingException, with the cause")
	void translated_errors() {
		assertThatThrownBy(() -> read("abc", Integer.class))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cannot convert 'abc' to java.lang.Integer")
				.hasCauseInstanceOf(NumberFormatException.class);
		assertThatThrownBy(() -> read(new BigDecimal("7.5"), Integer.class))
				.isInstanceOf(PlsqlMappingException.class)
				.hasCauseInstanceOf(ArithmeticException.class);
	}

	@Test
	@DisplayName("unwraps the driver's TIMESTAMP before converting")
	void driver_timestamp() {
		Timestamp moment = Timestamp.valueOf("2018-01-15 10:30:00");

		assertThat(read(new TIMESTAMP(moment), LocalDateTime.class)).isEqualTo(moment.toLocalDateTime());
	}

	@Test
	@DisplayName("refuses what would lose or invent the time zone")
	void time_zone_refusals() {
		String withTimeZone = "TIMESTAMP(6) WITH TIME ZONE";

		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(LocalDateTime.class)).contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(LocalDate.class)).contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(java.util.Date.class)).contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(java.sql.Date.class)).contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(java.sql.Timestamp.class)).contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of("TIMESTAMP WITH LOCAL TIME ZONE")).timeZoneRefusal(LocalDateTime.class))
				.contains("has no time zone");
		assertThat(OracleType.of(OracleScalar.of("DATE")).timeZoneRefusal(Instant.class)).contains("would need a time zone");
		assertThat(OracleType.of(OracleScalar.of("TIMESTAMP(6)")).timeZoneRefusal(OffsetDateTime.class)).contains("would lose the time zone");
		assertThat(OracleType.of(OracleScalar.of("DATE")).timeZoneRefusal(ZonedDateTime.class)).contains("would lose the time zone");
	}

	@Test
	@DisplayName("accepts what does not lose the time zone, and has no opinion on other types")
	void no_time_zone_refusal() {
		String withTimeZone = "TIMESTAMP WITH TIME ZONE";

		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(OffsetDateTime.class)).isNull();
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(ZonedDateTime.class)).isNull();
		assertThat(OracleType.of(OracleScalar.of(withTimeZone)).timeZoneRefusal(Instant.class)).isNull();
		assertThat(OracleType.of(OracleScalar.of("DATE")).timeZoneRefusal(LocalDate.class)).isNull();
		assertThat(OracleType.of(OracleScalar.of("TIMESTAMP(6)")).timeZoneRefusal(LocalDateTime.class)).isNull();
		assertThat(OracleType.of(OracleScalar.of("VARCHAR2")).timeZoneRefusal(Instant.class)).isNull();
	}

	@Test
	@DisplayName("a text's strategy: without the annotation Y and N, and with it the literals")
	void text_strategy() throws Exception {
		PlsqlBoolean annotation = ScalarCodecTest.class.getDeclaredField("annotated").getAnnotation(PlsqlBoolean.class);

		assertThat(BooleanStrategy.text(null).literal(true)).isEqualTo("Y");
		assertThat(BooleanStrategy.text(annotation).literal(true)).isEqualTo("S");
		assertThat(BooleanStrategy.text(annotation).literal(false)).isEqualTo("N");
	}
}
