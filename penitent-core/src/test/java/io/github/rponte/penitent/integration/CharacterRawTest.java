package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.List;

import org.assertj.core.api.SoftAssertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code Character} or a {@code char} for a {@code RAW} (#496): the driver sent it as text, which Oracle reads as
 * hexadecimal, so {@code 'b'} reached the routine as the byte {@code 0x0B}, without an error. Refused as a
 * {@code String} is, by {@code validate} and before the call, saying to declare a {@code byte[]}; read, a
 * {@code RAW} into a {@code Character} is refused too, as it would be read from the hexadecimal text.
 */
class CharacterRawTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Raws {
		String seenRaw(Character p);

		@PlsqlRoutine("SEEN_RAW")
		String seenRawPrimitive(char p);

		void inoutRaw(PlsqlOut<Character> p);

		void outRaw(PlsqlOut<Character> p);

		Character echoRaw(byte[] p);
	}

	/** OBJV_ALL_T, its RAW attribute declared Character. */
	record All(BigDecimal n, Float bf, Double bd, String s, String c, LocalDateTime d, LocalDateTime ts,
			OffsetDateTime tstz, Period iym, Duration ids, Character r, String cl, byte[] bl) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Attributes {
		All allValues();

		All echoAll(All p);
	}

	@PlsqlPackage("FIXTURE_CHARACTER_RAW")
	interface Others {
		String firstOf(List<Character> p);

		String seenLongRaw(Character p);
	}

	private static final String[] RAW = { "RAW", "Character", "hexadecimal", "byte[]" };

	@Test
	@DisplayName("a Character or a char for a RAW is refused before the call, sent and read, in every path, saying to"
			+ " declare a byte[]")
	void character_for_a_raw() {
		Raws raws = pkg(Raws.class);
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a parameter", () -> raws.seenRaw('b'), RAW);
		refused(softly, "a char", () -> raws.seenRawPrimitive('b'), "RAW", "a char", "hexadecimal", "byte[]");
		refused(softly, "an IN OUT", () -> raws.inoutRaw(PlsqlOut.of('b')), RAW);
		refused(softly, "an OUT", () -> raws.outRaw(new PlsqlOut<>()), RAW);
		refused(softly, "a return value", () -> raws.echoRaw(new byte[] { 0x62 }), RAW);
		refused(softly, "an attribute, read", () -> pkg(Attributes.class).allValues(), "All.r", "RAW", "Character",
				"byte[]");
		refused(softly, "an attribute, sent", () -> pkg(Attributes.class).echoAll(new All(null, null, null, null,
				null, null, null, null, null, null, 'b', null, null)), "All.r", "RAW", "Character", "byte[]");
		refused(softly, "an element", () -> pkg(Others.class).firstOf(List.of('b')), "RAW", "Character", "byte[]");
		refused(softly, "a LONG RAW", () -> pkg(Others.class).seenLongRaw('b'), "LONG RAW", "Character", "byte[]");
		softly.assertAll();
	}

	@Test
	@DisplayName("validate refuses a Character for a RAW")
	void by_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Raws.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("seenRaw(Character)", "RAW", "byte[]");
	}

	private static void refused(SoftAssertions softly, String where, ThrowingCallable call, String... what) {
		softly.assertThatThrownBy(call).as(where).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll(what);
	}
}
