package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A {@code TIMESTAMP WITH LOCAL TIME ZONE} {@code IN OUT} takes each Java type the type does, and gives the instant
 * back, on a session in UTC and on one in Tokyo (#510): it was bound as a {@code TIMESTAMP WITH TIME ZONE} and
 * registered as the local one, and the driver failed with {@code ORA-17012}, before the call.
 */
class LocalTimeZoneInOutTest extends OracleIntegrationTest {

	static final Instant AT = Instant.parse("2026-12-20T16:30:00.123Z");

	@PlsqlPackage("FIXTURE_LTZ_IN_OUT")
	interface Ltz {
		@PlsqlRoutine("SHIFT")
		void offset(PlsqlOut<OffsetDateTime> p, PlsqlOut<String> s);

		@PlsqlRoutine("SHIFT")
		void zoned(PlsqlOut<ZonedDateTime> p, PlsqlOut<String> s);

		@PlsqlRoutine("SHIFT")
		void instant(PlsqlOut<Instant> p, PlsqlOut<String> s);
	}

	private static HikariDataSource session(String zone) {
		HikariConfig config = new HikariConfig();
		try (HikariDataSource template = newPool()) {
			config.setJdbcUrl(template.getJdbcUrl());
			config.setUsername(template.getUsername());
			config.setPassword(template.getPassword());
		}
		config.setMaximumPoolSize(1);
		config.setConnectionInitSql("ALTER SESSION SET TIME_ZONE = '" + zone + "'");
		return new HikariDataSource(config);
	}

	@Test
	@DisplayName("an OffsetDateTime, a ZonedDateTime and an Instant, sent and read back, on sessions in UTC and Tokyo")
	void each_type_on_each_session() {
		for (String zone : new String[] { "UTC", "Asia/Tokyo" }) {
			try (HikariDataSource ds = session(zone)) {
				Ltz ltz = PlsqlPackages.create(Ltz.class, ds);

				PlsqlOut<OffsetDateTime> offset = PlsqlOut.of(AT.atOffset(java.time.ZoneOffset.ofHours(-3)));
				PlsqlOut<String> seen = new PlsqlOut<>();
				ltz.offset(offset, seen);
				assertThat(seen.get()).as(zone).isEqualTo("2026-12-20T16:30:00.123");
				assertThat(offset.get().toInstant()).as(zone).isEqualTo(AT.plusSeconds(3600));

				PlsqlOut<ZonedDateTime> zoned = PlsqlOut.of(AT.atZone(java.time.ZoneId.of("America/Sao_Paulo")));
				ltz.zoned(zoned, seen);
				assertThat(seen.get()).as(zone).isEqualTo("2026-12-20T16:30:00.123");
				assertThat(zoned.get().toInstant()).as(zone).isEqualTo(AT.plusSeconds(3600));

				PlsqlOut<Instant> instant = PlsqlOut.of(AT);
				ltz.instant(instant, seen);
				assertThat(seen.get()).as(zone).isEqualTo("2026-12-20T16:30:00.123");
				assertThat(instant.get()).as(zone).isEqualTo(AT.plusSeconds(3600));

				PlsqlOut<Instant> none = new PlsqlOut<>();
				ltz.instant(none, seen);
				assertThat(seen.get()).as(zone).isEqualTo("NULL");
				assertThat(none.get()).as(zone).isNull();
			}
		}
	}
}
