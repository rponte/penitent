package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * A region whose rules changed after the database's time zone file (#500). Brazil abolished daylight saving time in
 * 2019. Oracle 12.2's file, version 26, 11.2's, version 14, and that of 19c on premises in Penitent's image, version
 * 32, still have it (#677); 21c's, 35, and later ones do not.
 * PL/SQL works out a region's wall time with the database's file, and Java with the JVM's, so where they differ the
 * instant is kept and the wall time PL/SQL sees is not. An offset is not affected, and neither is a date when both
 * files agree.
 */
class TimeZoneFileTest extends OracleIntegrationTest {

	private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	/** The last version measured with Brazil's daylight saving time after 2019, the file of 19c on premises (#677). */
	private static final int LAST_WITH_OLD_RULES = 32;

	/** The first version measured without it, 21c's file. */
	private static final int FIRST_WITH_NEW_RULES = 35;

	private static int version;

	@PlsqlPackage("FIXTURE_TZ_FILE")
	interface TimeZoneFile {
		String wallTime(ZonedDateTime p);

		String wallTime(OffsetDateTime p);

		ZonedDateTime echo(ZonedDateTime p);

		ZonedDateTime saoPauloAt(LocalDateTime pUtc);
	}

	@BeforeAll
	static void readTheVersion() throws SQLException {
		try (Connection connection = adminConnection();
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT version FROM v$timezone_file")) {
			result.next();
			version = result.getInt(1);
		}
	}

	private static TimeZoneFile routines() {
		return pkg(TimeZoneFile.class);
	}

	@Test
	@DisplayName("a region after its rules changed: PL/SQL sees the wall time of the database's file, an hour later before"
			+ " version 35")
	void region_after_the_change() {
		ZonedDateTime sent = ZonedDateTime.of(2026, 12, 12, 10, 30, 15, 0, SAO_PAULO);

		String seen = routines().wallTime(sent);

		if (version <= LAST_WITH_OLD_RULES) {
			assertThat(seen).isEqualTo("2026-12-12 11:30:15 AMERICA/SAO_PAULO");
		} else if (version >= FIRST_WITH_NEW_RULES) {
			assertThat(seen).isEqualTo("2026-12-12 10:30:15 AMERICA/SAO_PAULO");
		} else {
			fail("time zone file version " + version + " is not measured: PL/SQL saw " + seen);
		}
	}

	@Test
	@DisplayName("the instant is kept both ways, whatever the database's file")
	void instant_kept() {
		ZonedDateTime sent = ZonedDateTime.of(2026, 12, 12, 10, 30, 15, 0, SAO_PAULO);

		assertThat(routines().echo(sent)).isEqualTo(sent);
		// PL/SQL's wall time in Sao Paulo, read back as the instant it is, in the JVM's rules
		assertThat(routines().saoPauloAt(LocalDateTime.of(2026, 12, 12, 13, 30, 15)))
				.isEqualTo(ZonedDateTime.of(2026, 12, 12, 10, 30, 15, 0, SAO_PAULO));
	}

	@Test
	@DisplayName("a date both files agree on, in the daylight saving time of 2018, and an offset: the same wall time")
	void agreed_date_and_offset() {
		assertThat(routines().wallTime(ZonedDateTime.of(2018, 1, 12, 10, 30, 15, 0, SAO_PAULO)))
				.isEqualTo("2018-01-12 10:30:15 AMERICA/SAO_PAULO");
		assertThat(routines().wallTime(OffsetDateTime.parse("2026-12-12T10:30:15-03:00")))
				.isEqualTo("2026-12-12 10:30:15 -03:00");
	}
}
