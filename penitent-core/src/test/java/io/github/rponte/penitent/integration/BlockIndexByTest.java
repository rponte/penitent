package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block sends no {@code INDEX BY} (#359), as a routine sends none: the driver writes it starting at index 0, not 1.
 * Before, a block named one with {@code @PlsqlType}, and the values arrived shifted, without a word: {@code [1, 10]} as
 * {@code l(0) = 1, l(1) = 10}, so a weighted sum of index times value gave 10 rather than 21. Refused by
 * {@code validate} and before the first call alike, {@code null} included. The way out it points to, a {@code TABLE OF}
 * the block copies into the {@code INDEX BY}, works; reading one is unchanged. A block reads an {@code INDEX BY} as a
 * routine does, too: an {@code INDEX BY VARCHAR2}, whose keys JDBC does not carry, is refused read or sent, and so is a
 * {@code ZonedDateTime} element, which the driver read as {@code null}; both went through without a word.
 */
class BlockIndexByTest extends OracleIntegrationTest {

	private static final String REFUSED = "FIXTURE_INDEX_BY.NUMBERS is INDEX BY, and the driver would write it starting"
			+ " at index 0, not 1: send a TABLE OF collection, and copy it into the INDEX BY in the block, as in"
			+ " for i in 1 .. src.count loop l(i) := src(i); end loop";

	record Address(String street, Integer num) {
	}

	record WithNumbers(List<BigDecimal> v) {
	}

	interface Sent {
		@PlsqlBlock("declare l fixture_index_by.numbers := :numbers; begin :result := fixture_index_by.weighted_sum(l); end;")
		BigDecimal weightedSum(@PlsqlType("FIXTURE_INDEX_BY.NUMBERS") List<BigDecimal> numbers);
	}

	interface SentObjects {
		@PlsqlBlock("declare l fixture_index_by.addresses := :addresses; begin :result := l.count; end;")
		int count(@PlsqlType("FIXTURE_INDEX_BY.ADDRESSES") List<Address> addresses);
	}

	interface SentInRecord {
		@PlsqlBlock("declare r fixture_index_by.with_numbers := :value; begin :result := r.v.count; end;")
		int count(@PlsqlType("FIXTURE_INDEX_BY.WITH_NUMBERS") WithNumbers value);
	}

	interface WayOut {
		@PlsqlBlock("declare src number_list_t := :numbers; l fixture_index_by.numbers;"
				+ " begin for i in 1 .. src.count loop l(i) := src(i); end loop;"
				+ " :result := fixture_index_by.weighted_sum(l); end;")
		BigDecimal weightedSum(@PlsqlType("NUMBER_LIST_T") List<BigDecimal> numbers);
	}

	interface Read {
		@PlsqlBlock(value = "declare l fixture_index_by.numbers; begin l(1) := 7; l(5) := 8; :result := l; end;",
				resultType = "FIXTURE_INDEX_BY.NUMBERS")
		List<BigDecimal> numbers();
	}

	interface TextKeysResult {
		@PlsqlBlock(value = "begin :result := fixture_index_by.text_keys; end;", resultType = "FIXTURE_INDEX_BY.BY_TEXT")
		List<String> keys();
	}

	interface TextKeysOut {
		@PlsqlBlock("begin :keys := fixture_index_by.text_keys; end;")
		void keys(@PlsqlType("FIXTURE_INDEX_BY.BY_TEXT") PlsqlOut<List<String>> keys);
	}

	interface TextKeysSent {
		@PlsqlBlock("declare l fixture_index_by.by_text := :keys; begin :result := l.count; end;")
		int count(@PlsqlType("FIXTURE_INDEX_BY.BY_TEXT") List<String> keys);
	}

	interface ZonedResult {
		@PlsqlBlock(value = "begin :result := fixture_index_by.read_time_zones; end;",
				resultType = "FIXTURE_INDEX_BY.TIME_ZONES")
		List<ZonedDateTime> moments();
	}

	interface ZonedOut {
		@PlsqlBlock("begin :moments := fixture_index_by.read_time_zones; end;")
		void moments(@PlsqlType("FIXTURE_INDEX_BY.TIME_ZONES") PlsqlOut<List<ZonedDateTime>> moments);
	}

	interface OffsetResult {
		@PlsqlBlock(value = "begin :result := fixture_index_by.read_time_zones; end;",
				resultType = "FIXTURE_INDEX_BY.TIME_ZONES")
		List<OffsetDateTime> moments();
	}

	/** Refused by {@code validate} and by the first call with the same message, the type's name ahead in validate's. */
	private static <T> String refusedAlike(Class<T> type, Consumer<T> firstCall) {
		PlsqlMappingException validated = catchThrowableOfType(PlsqlMappingException.class,
				() -> PlsqlPackages.validate(PlsqlPackages.create(type, DATA_SOURCE)));
		PlsqlMappingException called = catchThrowableOfType(PlsqlMappingException.class,
				() -> firstCall.accept(PlsqlPackages.create(type, DATA_SOURCE)));
		assertThat(validated).as("validate").isNotNull();
		assertThat(called).as("the first call").isNotNull();
		assertThat(validated.getMessage()).isEqualTo(type.getName() + "." + called.getMessage());
		return called.getMessage();
	}

	@Test
	@DisplayName("an INDEX BY parameter is refused, by validate and before the first call, rather than sent from index 0")
	void sent_refused() {
		assertThat(refusedAlike(Sent.class, s -> s.weightedSum(List.of(BigDecimal.ONE, BigDecimal.TEN))))
				.startsWith("weightedSum(List): parameter numbers: ")
				.endsWith(REFUSED);
	}

	@Test
	@DisplayName("null and an empty list are refused too: the type is what cannot be sent")
	void null_and_empty_refused() {
		Sent sent = PlsqlPackages.create(Sent.class, DATA_SOURCE);
		assertThatThrownBy(() -> sent.weightedSum(null)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(REFUSED);
		assertThatThrownBy(() -> sent.weightedSum(List.of())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(REFUSED);
	}

	@Test
	@DisplayName("an INDEX BY of OBJECTs is refused as well")
	void objects_refused() {
		assertThat(refusedAlike(SentObjects.class, s -> s.count(List.of(new Address("a", 1)))))
				.contains("FIXTURE_INDEX_BY.ADDRESSES is INDEX BY, and the driver would write it starting at index 0");
	}

	@Test
	@DisplayName("a RECORD with an INDEX BY field is sent, the field from index 1, as a routine's is (#227)")
	void in_record_sent() {
		assumePackageTypesBound();
		SentInRecord sent = PlsqlPackages.create(SentInRecord.class, DATA_SOURCE);
		assertThat(sent.count(new WithNumbers(List.of(BigDecimal.ONE, BigDecimal.TEN)))).isEqualTo(2);
	}

	@Test
	@DisplayName("the way out the message points to: a TABLE OF copied in the block, from index 1")
	void way_out() {
		WayOut wayOut = PlsqlPackages.create(WayOut.class, DATA_SOURCE);
		assertThat(wayOut.weightedSum(List.of(BigDecimal.ONE, BigDecimal.TEN))).isEqualByComparingTo("21");
		assertThat(wayOut.weightedSum(List.of())).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 read into :result is refused, as a routine's is: JDBC does not carry its keys")
	void text_keys_result_refused() {
		assertThat(refusedAlike(TextKeysResult.class, TextKeysResult::keys))
				.contains("BY_TEXT is INDEX BY VARCHAR2(10), and JDBC does not carry the keys");
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 read into a PlsqlOut is refused the same way")
	void text_keys_out_refused() {
		assertThat(refusedAlike(TextKeysOut.class, t -> t.keys(new PlsqlOut<>())))
				.contains("BY_TEXT is INDEX BY VARCHAR2(10), and JDBC does not carry the keys");
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 sent is refused for its keys, before its index")
	void text_keys_sent_refused() {
		assertThat(refusedAlike(TextKeysSent.class, t -> t.count(List.of("v"))))
				.contains("BY_TEXT is INDEX BY VARCHAR2(10), and JDBC does not carry the keys");
	}

	@Test
	@DisplayName("an INDEX BY read into List<ZonedDateTime> is refused, as a routine's is: the driver would give nulls")
	void zoned_refused() {
		assertThat(refusedAlike(ZonedResult.class, ZonedResult::moments))
				.contains("in an INDEX BY, the driver does not return the region of a ZonedDateTime; declare"
						+ " OffsetDateTime or Instant");
		assertThat(refusedAlike(ZonedOut.class, z -> z.moments(new PlsqlOut<>())))
				.contains("declare OffsetDateTime or Instant");
	}

	@Test
	@DisplayName("the same INDEX BY read into List<OffsetDateTime> works")
	void offset_read() {
		assumePackageTypesBound();
		assertThat(PlsqlPackages.create(OffsetResult.class, DATA_SOURCE).moments()).isNotEmpty().doesNotContainNull();
	}

	@Test
	@DisplayName("reading one is unchanged: its values in index order")
	void read() {
		assumePackageTypesBound();
		assertThat(PlsqlPackages.create(Read.class, DATA_SOURCE).numbers())
				.containsExactly(new BigDecimal(7), new BigDecimal(8));
	}
}
