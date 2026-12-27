package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An {@code INDEX BY} of {@code DATE} or {@code TIMESTAMP}, whose elements the driver gives as {@code null} through its
 * own types, which a {@code LocalDate}, a {@code LocalDateTime}, a {@code String} and a {@code java.sql.Date} are read
 * from; a {@code String} and a {@code java.sql.Date} then went through the JVM's time zone (#639). Refused before the
 * call, on every path that reads one, as a {@code ZonedDateTime} is; a {@code java.sql.Timestamp} still reads it.
 */
class IndexByDatesTest extends OracleIntegrationTest {

	private static final String REFUSAL = "in an INDEX BY of DATE or TIMESTAMP, the driver gives a LocalDateTime";

	record WithDates(List<LocalDateTime> v) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_DATES")
	interface Dates {
		@PlsqlRoutine("DATES_OF")
		List<LocalDateTime> asLocalDateTime();

		@PlsqlRoutine("DATES_OF")
		List<LocalDate> asLocalDate();

		@PlsqlRoutine("DATES_OF")
		List<String> asString();

		@PlsqlRoutine("DATES_OF")
		List<java.sql.Date> asSqlDate();

		@PlsqlRoutine("DATES_OF")
		List<Timestamp> asTimestamp();

		@PlsqlRoutine("STAMPS_OF")
		List<LocalDateTime> stampsAsLocalDateTime();

		@PlsqlRoutine("STAMPS_OF")
		List<Timestamp> stampsAsTimestamp();

		@PlsqlRoutine("LOCAL_STAMPS_OF")
		List<Instant> localStamps();

		@PlsqlRoutine("LOCAL_STAMPS_OF")
		List<OffsetDateTime> localStampsAsOffset();

		void datesOut(PlsqlOut<List<LocalDateTime>> value);

		WithDates withDatesOf();
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := fixture_index_by_dates.dates_of; end;",
				resultType = "FIXTURE_INDEX_BY_DATES.DATES")
		List<LocalDateTime> dates();
	}

	private final Dates dates = pkg(Dates.class);

	@Test
	@DisplayName("a return value of DATE into LocalDateTime, LocalDate, String or java.sql.Date: refused before the call")
	void return_value_refused() {
		for (Runnable call : List.<Runnable>of(dates::asLocalDateTime, dates::asLocalDate, dates::asString,
				dates::asSqlDate, dates::stampsAsLocalDateTime)) {
			assertThatThrownBy(call::run).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("the return value of ")
					.hasMessageContaining(REFUSAL)
					.hasMessageContaining("declare java.sql.Timestamp");
		}
	}

	@Test
	@DisplayName("an OUT, a RECORD's field and a block's :result, refused the same way")
	void other_paths_refused() {
		assertThatThrownBy(() -> dates.datesOut(new PlsqlOut<>())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of ").hasMessageContaining(REFUSAL);
		assertThatThrownBy(dates::withDatesOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("V of ").hasMessageContaining(REFUSAL);
		assertThatThrownBy(() -> PlsqlPackages.create(Blocks.class, DATA_SOURCE).dates())
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining(REFUSAL);
	}

	@Test
	@DisplayName("a java.sql.Timestamp reads it, and an INDEX BY of TIMESTAMP WITH LOCAL TIME ZONE as an instant")
	void still_read() {
		assertThat(dates.asTimestamp()).containsExactly(Timestamp.valueOf("2026-12-27 10:30:15"));
		assertThat(dates.stampsAsTimestamp()).containsExactly(Timestamp.valueOf("2026-12-27 10:30:15.123456"));
		assertThat(dates.localStamps()).containsExactly(Instant.parse("2026-12-27T10:30:15Z"));
		assertThat(dates.localStampsAsOffset()).extracting(OffsetDateTime::toInstant)
				.containsExactly(Instant.parse("2026-12-27T10:30:15Z"));
	}
}
