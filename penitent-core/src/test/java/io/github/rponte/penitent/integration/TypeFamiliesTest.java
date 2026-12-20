package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Each Oracle type takes the Java types of its family only, and refuses every other one by {@code validate} and before
 * the call, on every path (#507). Before, a pair no refusal named went to the driver. Measured on 23ai, 26ai, 21c and
 * 12.2, with drivers 19, 21 and 23: a {@code Period} reached an {@code INTERVAL DAY TO SECOND} attribute as another
 * value on each call, a {@code Duration} of 26 hours an {@code INTERVAL YEAR TO MONTH} attribute as a year and two
 * months, a {@code byte[]} a {@code BINARY_DOUBLE} attribute as {@code -1.776E+106} and a {@code VARCHAR2} element as
 * its {@code toString()}, an {@code Integer} 42 a {@code BOOLEAN} {@code IN OUT} as {@code FALSE} on 12.2 and 21c
 * with driver 23, a {@code Character} {@code '7'} a {@code NUMBER} as 7, and a {@code Duration} a {@code VARCHAR2} as
 * Oracle's text of it (#497); the others failed with the driver's or Oracle's error, naming neither type (#498, #499).
 */
class TypeFamiliesTest extends OracleIntegrationTest {

	/** An OBJECT's attributes, of the types the fixture declares, each mapped to a Java type of another family. */
	record PeriodAsDays(Period ds, Period ym, Double bd, String vc, LocalDateTime dt) {
	}

	record DurationAsMonths(Duration ds, Duration ym, Double bd, String vc, LocalDateTime dt) {
	}

	record BytesAsDouble(Duration ds, Period ym, byte[] bd, String vc, LocalDateTime dt) {
	}

	record Typed(Duration ds, Period ym, Double bd, String vc, LocalDateTime dt) {
	}

	/** Reads a DATE attribute into a String, which a value read takes, and sends it as one, which a DATE refuses. */
	record DateAsText(Duration ds, Period ym, Double bd, String vc, String dt) {
	}

	record PeriodRecord(Period ds, String vc) {
	}

	/** A Character as its digit: a converter whose database type a NUMBER takes. */
	public static class DigitAsText implements PlsqlConverter<Character, String> {
		@Override
		public String toDatabase(Character value) {
			return value.toString();
		}

		@Override
		public Character fromDatabase(String value) {
			return value.charAt(0);
		}
	}

	/** A BOOLEAN as the text the application chooses: a converter whose database type a BOOLEAN takes. */
	public static class FlagText implements PlsqlConverter<String, Boolean> {
		@Override
		public Boolean toDatabase(String value) {
			return Boolean.valueOf(value);
		}

		@Override
		public String fromDatabase(Boolean value) {
			return value ? "S" : "N";
		}
	}

	/** A Character as an interval: a converter whose database type a NUMBER does not take. */
	public static class CharacterAsDuration implements PlsqlConverter<Character, Duration> {
		@Override
		public Duration toDatabase(Character value) {
			return Duration.ofSeconds(value - '0');
		}

		@Override
		public Character fromDatabase(Duration value) {
			return (char) ('0' + value.getSeconds());
		}
	}

	@PlsqlPackage("FIXTURE_TYPE_FAMILIES")
	interface Refused {
		@PlsqlRoutine("SEEN_NUMBER")
		String characterToNumber(Character p);

		@PlsqlRoutine("INOUT_NUMBER")
		void characterInOutNumber(PlsqlOut<Character> p);

		@PlsqlRoutine("SEEN_TEXT")
		String durationToText(Duration p);

		@PlsqlRoutine("SEEN_TEXT")
		String periodToText(Period p);

		@PlsqlRoutine("SEEN_TEXT")
		String bytesToText(byte[] p);

		@PlsqlRoutine("INOUT_TEXT")
		void durationInOutText(PlsqlOut<Duration> p);

		@PlsqlRoutine("SEEN_DATE")
		String booleanToDate(Boolean p);

		@PlsqlRoutine("SEEN_ROWID")
		String booleanToRowid(Boolean p);

		@PlsqlRoutine("INOUT_FLAG")
		void integerInOutFlag(PlsqlOut<Integer> p);

		@PlsqlRoutine("GIVE_FLAG")
		Integer flagAsInteger();

		@PlsqlRoutine("GIVE_DATE")
		Integer dateAsInteger();

		@PlsqlRoutine("GIVE_FLAG")
		String flagAsText();

		@PlsqlRoutine("SEEN_OBJ")
		String periodAsDays(PeriodAsDays o);

		@PlsqlRoutine("SEEN_OBJ")
		String durationAsMonths(DurationAsMonths o);

		@PlsqlRoutine("SEEN_OBJ")
		String bytesAsDouble(BytesAsDouble o);

		@PlsqlRoutine("SEEN_DS_LIST")
		String periodElements(List<Period> c);

		@PlsqlRoutine("SEEN_VC_LIST")
		String bytesElements(List<byte[]> c);

		@PlsqlRoutine("INOUT_DT_LIST")
		void textInOutDates(PlsqlOut<List<String>> c);

		@PlsqlRoutine("SEEN_REC")
		String periodField(PeriodRecord r);

		@PlsqlRoutine("DATES")
		List<Integer> datesAsIntegers();

		@PlsqlRoutine("SEEN_NUMBER")
		String characterAsDuration(@PlsqlConvert(CharacterAsDuration.class) Character p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := FIXTURE_TYPE_FAMILIES.seen_obj(:o); end;")
		String periodAsDays(@PlsqlType("TYPF_OBJ") PeriodAsDays o);
	}

	@PlsqlPackage("FIXTURE_TYPE_FAMILIES")
	interface Taken {
		@PlsqlRoutine("SEEN_TEXT")
		String integerToText(Integer p);

		@PlsqlRoutine("SEEN_NUMBER")
		String textToNumber(String p);

		@PlsqlRoutine("SEEN_TEXT")
		String booleanToText(Boolean p);

		@PlsqlRoutine("GIVE_DATE")
		String dateAsText();

		@PlsqlRoutine("GIVE_NUMBER")
		String numberAsText();

		@PlsqlRoutine("SEEN_OBJ")
		String typed(Typed o);

		@PlsqlRoutine("GIVE_OBJ")
		DateAsText dateAttributeAsText();

		@PlsqlRoutine("SEEN_NUMBER")
		String digit(@PlsqlConvert(DigitAsText.class) Character p);

		@PlsqlRoutine("GIVE_FLAG")
		@PlsqlConvert(FlagText.class)
		String flagAsText();

		@PlsqlRoutine("DATES")
		List<String> datesAsText();

		@PlsqlRoutine("CALLS")
		int calls();
	}

	private final Refused refused = pkg(Refused.class);

	private final Taken taken = pkg(Taken.class);

	/** Refused before the call, the routine not run, the message naming each of {@code parts}. */
	private void refusedBefore(ThrowingCallable call, String... parts) {
		int before = taken.calls();
		assertThatThrownBy(call).isInstanceOf(PlsqlMappingException.class).hasMessageContainingAll(parts);
		assertThat(taken.calls()).as("the routine's calls").isEqualTo(before);
	}

	@Test
	@DisplayName("validate refuses every method whose Java type its Oracle type does not take, naming each")
	void validate_names_each() {
		assertThatThrownBy(() -> PlsqlPackages.validate(refused)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("characterToNumber(Character)", "durationToText(Duration)",
						"booleanToRowid(Boolean)", "integerInOutFlag(PlsqlOut)", "flagAsInteger()",
						"periodAsDays(PeriodAsDays)", "periodElements(List)", "bytesElements(List)",
						"textInOutDates(PlsqlOut)", "periodField(PeriodRecord)", "characterAsDuration(Character)",
						"flagAsText()");
		PlsqlPackages.validate(taken);
	}

	@Test
	@DisplayName("a Character to a NUMBER, IN and IN OUT, which went as its digit or failed in the driver (#498, #499)")
	void character_to_a_number() {
		refusedBefore(() -> refused.characterToNumber('7'),
				"P of PENITENT_IT_CORE.FIXTURE_TYPE_FAMILIES.SEEN_NUMBER is a NUMBER, which takes a number, and a"
						+ " Character is not one: declare BigDecimal, Long or Integer, or a converter with @PlsqlConvert"
						+ " whose database type is one of them");
		refusedBefore(() -> refused.characterInOutNumber(PlsqlOut.of('7')), "a NUMBER", "a Character is not one");
	}

	@Test
	@DisplayName("a Duration, a Period and a byte[] to a VARCHAR2, which arrived as Oracle's text of them (#497)")
	void interval_and_bytes_to_a_text() {
		refusedBefore(() -> refused.durationToText(Duration.ofSeconds(5)),
				"is a VARCHAR2, which takes a text, and a Duration is not one: declare String, formatting the value in"
						+ " Java as the routine expects it, or a converter with @PlsqlConvert");
		refusedBefore(() -> refused.periodToText(Period.ofMonths(14)), "a VARCHAR2", "a Period is not one");
		refusedBefore(() -> refused.bytesToText(new byte[] { 1 }), "a VARCHAR2", "a byte[] is not one");
		refusedBefore(() -> refused.durationInOutText(PlsqlOut.of(Duration.ofSeconds(5))), "a VARCHAR2",
				"a Duration is not one");
	}

	@Test
	@DisplayName("a Boolean to a DATE and a ROWID, which failed in the routine or went as its literal")
	void boolean_to_a_date_or_a_rowid() {
		refusedBefore(() -> refused.booleanToDate(true), "a DATE, which takes a date and a time, and a Boolean");
		refusedBefore(() -> refused.booleanToRowid(true), "a ROWID, which takes a ROWID's text, and a Boolean");
	}

	@Test
	@DisplayName("an Integer to and from a BOOLEAN, which arrived as FALSE on 12.2 and 21c with driver 23")
	void integer_and_a_boolean() {
		refusedBefore(() -> refused.integerInOutFlag(PlsqlOut.of(42)),
				"a BOOLEAN, which takes a Boolean, and an Integer is not one: declare Boolean");
		refusedBefore(refused::flagAsInteger, "a BOOLEAN", "an Integer is not one");
		refusedBefore(refused::dateAsInteger, "a DATE", "an Integer is not one");
	}

	@Test
	@DisplayName("a BOOLEAN read as a String, whose text was true as a parameter and 1 as an attribute: a converter goes")
	void boolean_as_text() {
		refusedBefore(refused::flagAsText,
				"a BOOLEAN, which takes a Boolean, and a String is not one: declare Boolean, or a converter with"
						+ " @PlsqlConvert whose database type is one of them");
		assertThat(taken.flagAsText()).isEqualTo("S");
	}

	@Test
	@DisplayName("an attribute of another family, which arrived as another value without an error")
	void attributes() {
		refusedBefore(() -> refused.periodAsDays(new PeriodAsDays(Period.ofMonths(14), Period.ofMonths(14), 1.0, "a",
				null)), "DS of PENITENT_IT_CORE.TYPF_OBJ", "an INTERVAL DAY(2) TO SECOND(6), which takes a Duration,"
						+ " and a Period is not one");
		refusedBefore(() -> refused.durationAsMonths(new DurationAsMonths(Duration.ofHours(26), Duration.ofHours(26),
				1.0, "a", null)), "YM of PENITENT_IT_CORE.TYPF_OBJ", "a Duration is not one");
		refusedBefore(() -> refused.bytesAsDouble(new BytesAsDouble(null, null, new byte[] { 0x2A }, "a", null)),
				"BD of PENITENT_IT_CORE.TYPF_OBJ", "a BINARY_DOUBLE, which takes a number, and a byte[] is not one");
		refusedBefore(() -> pkg(Blocks.class).periodAsDays(new PeriodAsDays(Period.ofMonths(14), null, null, null,
				null)), "DS of PENITENT_IT_CORE.TYPF_OBJ", "a Period is not one");
	}

	@Test
	@DisplayName("an element and a RECORD's field of another family, sent, and an IN OUT's elements, sent and read")
	void elements_and_fields() {
		refusedBefore(() -> refused.periodElements(List.of(Period.ofMonths(14))), "C of PENITENT_IT_CORE.FIXTURE_TYPE_FAMILIES.SEEN_DS_LIST",
				"a collection whose element is an INTERVAL DAY(2) TO SECOND(6), which takes a Duration, and a Period");
		refusedBefore(() -> refused.bytesElements(List.<byte[]>of(new byte[] { 0x2A })), "C of PENITENT_IT_CORE.FIXTURE_TYPE_FAMILIES.SEEN_VC_LIST",
				"a VARCHAR2", "a byte[] is not one");
		refusedBefore(() -> refused.textInOutDates(PlsqlOut.of(List.of("2026-12-20"))), "a DATE",
				"a String would be read in the session's date format");
		refusedBefore(() -> refused.periodField(new PeriodRecord(Period.ofMonths(14), "a")), "DS of",
				"a Period is not one");
	}

	@Test
	@DisplayName("a cursor's column of another family, refused as the cursor opens, where the value failed before")
	void cursor_column() {
		assertThatThrownBy(refused::datesAsIntegers).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("cursor column D is a DATE, which takes a date and a time, and an Integer is"
						+ " not one");
	}

	@Test
	@DisplayName("a converter is checked by its database type: one a NUMBER takes goes, one it does not is refused")
	void converters() {
		assertThat(taken.digit('7')).isEqualTo("7");
		refusedBefore(() -> refused.characterAsDuration('7'), "a NUMBER", "a Duration is not one");
	}

	@Test
	@DisplayName("the pairs of a family still go: an integer to a text, a numeric text to a number, a value read as text")
	void taken_pairs() {
		assertThat(taken.integerToText(42)).isEqualTo("42");
		assertThat(taken.textToNumber("1.5")).isEqualTo("1.5");
		assertThat(taken.booleanToText(true)).isEqualTo("Y");
		assertThat(taken.dateAsText()).isEqualTo("2026-12-20T13:30:00");
		assertThat(taken.numberAsText()).isEqualTo("42");
		assertThat(taken.typed(new Typed(Duration.ofHours(26), Period.ofMonths(14), 42.5, "text",
				LocalDate.of(2026, 12, 20).atTime(13, 30)))).isEqualTo("+01 02:00:00.000000 +01-02 4.25E+001 text"
						+ " 2026-12-20 13:30:00");
		assertThat(taken.dateAttributeAsText().dt()).isEqualTo("2026-12-20T13:30:00");
		assertThat(taken.datesAsText()).containsExactly("2026-12-20T13:30:00");
		assertThat(new BigDecimal(taken.textToNumber("42"))).isEqualByComparingTo("42");
	}
}
