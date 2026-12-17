package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A version that takes a type Penitent does not send, such as a {@code BFILE}, loses to one that takes a type it
 * sends, as {@code DBMS_LOB}'s versions for a {@code CLOB} and a {@code BLOB} do (#281).
 */
class OverloadsWithTypesNotSentTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_NOT_SENT")
	interface NotSent {
		String textOrFile(String value);

		String bytesOrFile(byte[] value);

		String rawOrFile(byte[] value);

		String varcharOrFile(String value, int amount);

		String numberOrFile(int value);

		String dateOrFile(LocalDate value);

		String booleanOrFile(boolean value);

		@PlsqlRoutine("BOOLEAN_OR_FILE")
		String booleanWrapperOrFile(Boolean value);

		String intervalOrFile(Duration value);

		@PlsqlRoutine("INTERVAL_OR_FILE")
		String intervalTextOrFile(String value);

		String rowidOrFile(String value);

		String crossed(String first, String second);

		String onlyFile(String value);
	}

	@PlsqlPackage("DBMS_LOB")
	interface DbmsLob {
		@PlsqlRoutine("GETLENGTH")
		long getLength(String text);

		@PlsqlRoutine("GETLENGTH")
		long getLength(byte[] data);

		String substr(String text, int amount, int offset);
	}

	record EnqueueOptions(Integer visibility, byte[] relativeMsgid, Integer sequenceDeviation, String transformation,
			Integer bufmesgProp, Integer deliveryMode) {
	}

	@PlsqlIgnoreAttributes(value = { "RECIPIENT_LIST", "SENDER_ID", "SIGNATURE", "USER_PROPERTY" }, writesNull = true)
	record MessageProperties(Integer priority, Integer delay, Integer expiration, String correlation, Integer attempts,
			String exceptionQueue, LocalDateTime enqueueTime, Integer state, byte[] originalMsgid,
			String transactionGroup, Integer deliveryMode, Integer shardid) {
	}

	/** The attributes 19c has as well: {@code SHARDID} came after it. */
	@PlsqlIgnoreAttributes(value = { "RECIPIENT_LIST", "SENDER_ID", "SIGNATURE", "USER_PROPERTY", "SHARDID" },
			writesNull = true)
	record MessageProperties19(Integer priority, Integer delay, Integer expiration, String correlation, Integer attempts,
			String exceptionQueue, LocalDateTime enqueueTime, Integer state, byte[] originalMsgid,
			String transactionGroup, Integer deliveryMode) {
	}

	/** Each payload also fits the {@code OPAQUE/XMLTYPE} version, which Penitent does not send. */
	@PlsqlPackage("DBMS_AQ")
	interface Aq {
		@PlsqlRoutine("ENQUEUE")
		void enqueueRaw(String queueName, EnqueueOptions enqueueOptions, MessageProperties19 messageProperties,
				byte[] payload, PlsqlOut<byte[]> msgid);
	}

	@PlsqlPackage("DBMS_AQ")
	interface AqJson {
		@PlsqlRoutine("ENQUEUE")
		void enqueueMap(String queueName, EnqueueOptions enqueueOptions, MessageProperties messageProperties,
				Map<String, Object> payload, PlsqlOut<byte[]> msgid);

		@PlsqlRoutine("ENQUEUE")
		void enqueueText(String queueName, EnqueueOptions enqueueOptions, MessageProperties messageProperties,
				String payload, PlsqlOut<byte[]> msgid);
	}

	private final NotSent notSent = pkg(NotSent.class);

	@Test
	@DisplayName("DBMS_LOB: GETLENGTH and SUBSTR pick the CLOB and BLOB versions, not the BFILE one")
	void dbms_lob() {
		DbmsLob lob = pkg(DbmsLob.class);
		assertThatCode(() -> PlsqlPackages.validate(lob)).doesNotThrowAnyException();
		assertThat(lob.getLength("hello")).isEqualTo(5);
		assertThat(lob.getLength(new byte[] { 1, 2, 3 })).isEqualTo(3);
		assertThat(lob.substr("hello", 3, 2)).isEqualTo("ell");
	}

	@Test
	@DisplayName("DBMS_AQ.ENQUEUE: bytes pick the RAW version, not the OPAQUE/XMLTYPE one")
	void dbms_aq_raw() {
		assertThatCode(() -> PlsqlPackages.validate(pkg(Aq.class))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("DBMS_AQ.ENQUEUE: a Map or a text picks the JSON version, not the OPAQUE/XMLTYPE one")
	void dbms_aq_json() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "the JSON type exists only from Oracle 21c on");
		assertThatCode(() -> PlsqlPackages.validate(pkg(AqJson.class))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a text goes to the CLOB or VARCHAR2 version, bytes to the BLOB or RAW one")
	void text_and_bytes() {
		assertThat(notSent.textOrFile("a")).isEqualTo("CLOB a");
		assertThat(notSent.bytesOrFile(new byte[] { 1, 2 })).isEqualTo("BLOB 2");
		assertThat(notSent.rawOrFile(new byte[] { 1, 2, 3 })).isEqualTo("RAW 3");
		assertThat(notSent.varcharOrFile("abc", 2)).isEqualTo("VARCHAR2 ab");
	}

	@Test
	@DisplayName("a number, a date, a boolean, an interval and a ROWID go to their own version")
	void other_types() {
		assertThat(notSent.numberOrFile(7)).isEqualTo("NUMBER 7");
		assertThat(notSent.dateOrFile(LocalDate.parse("2026-12-03"))).isEqualTo("DATE 2026-12-03");
		assertThat(notSent.booleanOrFile(true)).isEqualTo("BOOLEAN TRUE");
		assertThat(notSent.booleanWrapperOrFile(false)).isEqualTo("BOOLEAN FALSE");
		assertThat(notSent.intervalOrFile(Duration.ofHours(5))).isEqualTo("INTERVAL 5");
		assertThat(notSent.intervalTextOrFile("PT6H")).isEqualTo("INTERVAL 6");
		assertThat(notSent.rowidOrFile("AAAAAAAAAAAAAAAAAA")).isEqualTo("ROWID");
	}

	@Test
	@DisplayName("null goes to the version the Java signature picked, not to the BFILE one")
	void with_null() {
		assertThat(notSent.textOrFile(null)).isEqualTo("CLOB ");
		assertThat(notSent.bytesOrFile(null)).isEqualTo("BLOB ");
		assertThat(notSent.booleanWrapperOrFile(null)).isEqualTo("BOOLEAN");
	}

	@Test
	@DisplayName("a BFILE in a different parameter of each version: neither is better in all of them, so it is refused")
	void crossed_is_ambiguous() {
		assertThatThrownBy(() -> notSent.crossed("a", "b"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("more than one version of")
				.hasMessageContaining("CROSSED");
	}

	@Test
	@DisplayName("a routine whose only version takes a BFILE is still chosen, and refused before the call, naming it (#490)")
	void only_version_is_still_chosen() {
		assertThatThrownBy(() -> notSent.onlyFile("a"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ONLY_FILE")
				.hasMessageContaining("is a BFILE, which Penitent does not carry")
				.hasMessageNotContaining("more than one version");
	}
}
