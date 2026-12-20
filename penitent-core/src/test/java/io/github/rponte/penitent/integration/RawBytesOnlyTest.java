package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.sql.Blob;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.List;
import java.util.UUID;

import org.assertj.core.api.SoftAssertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code RAW} and a {@code LONG RAW} take only a {@code byte[]} (#503). Before, any other type Penitent carries went
 * to the driver: an enum and a {@code Boolean} went as their text, which Oracle read as hexadecimal, so
 * {@code CAFE} reached the routine as the bytes {@code 0xCAFE} without an error; a read failed after the routine had
 * run; the others failed with the driver's or Oracle's error. A converter whose database type is {@code byte[]} is
 * accepted: converting is the application's.
 */
class RawBytesOnlyTest extends OracleIntegrationTest {

	enum Hex {
		CAFE
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Raws {
		String seenRaw(Hex p);

		@PlsqlRoutine("SEEN_RAW")
		String seenFlag(@PlsqlBoolean(trueValue = "1", falseValue = "0") boolean p);

		@PlsqlRoutine("SEEN_RAW")
		String seenUuid(UUID p);

		@PlsqlRoutine("SEEN_RAW")
		String seenInteger(Integer p);

		void inoutRaw(PlsqlOut<LocalDate> p);

		void outRaw(PlsqlOut<BigDecimal> p);

		Blob echoRaw(byte[] p);

		@PlsqlRoutine("ECHO_RAW")
		Integer echoInteger(byte[] p);
	}

	/** OBJV_ALL_T, its RAW attribute declared an enum. */
	record All(BigDecimal n, Float bf, Double bd, String s, String c, LocalDateTime d, LocalDateTime ts,
			OffsetDateTime tstz, Period iym, Duration ids, Hex r, String cl, byte[] bl) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Attributes {
		All allValues();

		All echoAll(All p);
	}

	@PlsqlPackage("FIXTURE_CHARACTER_RAW")
	interface Others {
		String firstOf(List<Hex> p);

		String seenLongRaw(Hex p);
	}

	record Row(UUID r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface Cursors {
		List<Blob> raws();

		@PlsqlRoutine("RAWS")
		List<Row> rows();
	}

	@Test
	@DisplayName("a RAW or a LONG RAW declared as any type but byte[] is refused before the call, sent and read, in"
			+ " every path, saying to declare a byte[]")
	void only_bytes() {
		Raws raws = pkg(Raws.class);
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "an enum, which went as 0xCAFE", () -> raws.seenRaw(Hex.CAFE), "P of", "a RAW", "Hex",
				"byte[]");
		refused(softly, "a boolean of literals 1 and 0, which went as 0x01", () -> raws.seenFlag(true), "a RAW",
				"boolean", "byte[]");
		refused(softly, "a UUID", () -> raws.seenUuid(UUID.randomUUID()), "a RAW", "UUID", "byte[]");
		refused(softly, "an Integer", () -> raws.seenInteger(42), "a RAW", "Integer", "byte[]");
		refused(softly, "an IN OUT", () -> raws.inoutRaw(PlsqlOut.of(LocalDate.now())), "a RAW", "LocalDate",
				"byte[]");
		refused(softly, "an OUT", () -> raws.outRaw(new PlsqlOut<>()), "a RAW", "BigDecimal", "byte[]");
		refused(softly, "a Blob read", () -> raws.echoRaw(new byte[] { 1 }), "a RAW", "Blob", "byte[]");
		refused(softly, "a return value", () -> raws.echoInteger(new byte[] { 1 }), "a RAW", "Integer", "byte[]");
		refused(softly, "an attribute, read", () -> pkg(Attributes.class).allValues(), "All.r", "a RAW", "Hex",
				"byte[]");
		refused(softly, "an attribute, sent", () -> pkg(Attributes.class).echoAll(new All(null, null, null, null,
				null, null, null, null, null, null, Hex.CAFE, null, null)), "All.r", "a RAW", "Hex", "byte[]");
		refused(softly, "an element", () -> pkg(Others.class).firstOf(List.of(Hex.CAFE)), "a RAW", "Hex", "byte[]");
		refused(softly, "a LONG RAW", () -> pkg(Others.class).seenLongRaw(Hex.CAFE), "a LONG RAW", "Hex", "byte[]");
		refused(softly, "a cursor's column", () -> pkg(Cursors.class).raws(), "a RAW", "Blob", "byte[]");
		refused(softly, "a cursor's column in a record", () -> pkg(Cursors.class).rows(), "a RAW", "UUID", "byte[]");
		softly.assertAll();
	}

	@Test
	@DisplayName("validate refuses a RAW declared as an enum")
	void by_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Raws.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("a RAW", "byte[]");
	}

	/** A UUID as its 16 bytes: the converter's database type is a byte[], which a RAW takes. */
	public static class UuidBytes implements PlsqlConverter<UUID, byte[]> {
		@Override
		public byte[] toDatabase(UUID value) {
			return ByteBuffer.allocate(16).putLong(value.getMostSignificantBits())
					.putLong(value.getLeastSignificantBits()).array();
		}

		@Override
		public UUID fromDatabase(byte[] value) {
			ByteBuffer bytes = ByteBuffer.wrap(value);
			return new UUID(bytes.getLong(), bytes.getLong());
		}
	}

	record ConvertedRow(@PlsqlConvert(UuidBytes.class) UUID r) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Converted {
		String seenRaw(@PlsqlConvert(UuidBytes.class) UUID p);

		@PlsqlConvert(UuidBytes.class)
		UUID echoRaw(@PlsqlConvert(UuidBytes.class) UUID p);
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ConvertedCursors {
		@PlsqlRoutine("RAWS")
		List<ConvertedRow> rows();
	}

	@Test
	@DisplayName("a converter whose database type is byte[] is accepted for a RAW, sent, read and in a cursor")
	void converter_to_bytes() {
		UUID id = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
		Converted converted = pkg(Converted.class);
		PlsqlPackages.validate(converted);
		assertThat(converted.seenRaw(id)).isEqualTo("0123456789ABCDEF0123456789ABCDEF");
		assertThat(converted.echoRaw(id)).isEqualTo(id);
		assertThat(pkg(ConvertedCursors.class).rows()).containsExactly(new ConvertedRow(id));
	}

	private static void refused(SoftAssertions softly, String where, ThrowingCallable call, String... what) {
		softly.assertThatThrownBy(call).as(where).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll(what);
	}
}
