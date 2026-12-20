package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A {@code TIMESTAMP WITH TIME ZONE} of offset zero (#501): an {@code Instant}, or an {@code OffsetDateTime} at
 * {@code Z}, reaches the routine at the offset {@code +00:00}, its region {@code UNKNOWN}, with every driver. Driver
 * 19 stored it in the region {@code UTC}, and drivers 21 and 23 at {@code +00:00}: the same instant, but
 * {@code TO_CHAR(p, 'TZR')} and {@code EXTRACT(TIMEZONE_REGION FROM p)} told another, and so did the text of an
 * implicit conversion.
 */
class UtcOffsetTest extends OracleIntegrationTest {

	static final Instant INSTANT = Instant.parse("2026-12-12T13:30:15Z");

	/** What the routine sees: the zone, its region, and the instant in UTC. */
	static final String AT_OFFSET_ZERO = "+00:00 UNKNOWN 2026-12-12T13:30:15";

	record ObjI(Instant t) {
	}

	record ObjO(OffsetDateTime t) {
	}

	@PlsqlPackage("FIXTURE_UTC_OFFSET")
	interface Instants {
		String seen(Instant p);

		void inout(PlsqlOut<Instant> p, PlsqlOut<String> s);

		@PlsqlRoutine("SEEN_OBJ")
		String seenObj(ObjI o);

		@PlsqlRoutine("SEEN_LIST")
		String seenList(List<Instant> c);

		@PlsqlRoutine("SEEN_REC")
		String seenRec(ObjI r);

		@PlsqlRoutine("SEEN_LOCAL")
		String seenLocal(Instant p);
	}

	@PlsqlPackage("FIXTURE_UTC_OFFSET")
	interface Offsets {
		String seen(OffsetDateTime p);

		void inout(PlsqlOut<OffsetDateTime> p, PlsqlOut<String> s);

		@PlsqlRoutine("SEEN_OBJ")
		String seenObj(ObjO o);

		@PlsqlRoutine("SEEN_LIST")
		String seenList(List<OffsetDateTime> c);

		@PlsqlRoutine("SEEN_REC")
		String seenRec(ObjO r);

		@PlsqlRoutine("SEEN_LOCAL")
		String seenLocal(OffsetDateTime p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := fixture_utc_offset.seen(:p); end;")
		String instant(Instant p);

		@PlsqlBlock("begin :result := fixture_utc_offset.seen(:p); end;")
		String offset(OffsetDateTime p);
	}

	@Test
	@DisplayName("an Instant reaches the routine at the offset +00:00, in every path, with every driver")
	void instant() {
		Instants routines = pkg(Instants.class);
		SoftAssertions softly = new SoftAssertions();
		softly.assertThat(routines.seen(INSTANT)).as("a parameter").isEqualTo(AT_OFFSET_ZERO);
		PlsqlOut<Instant> value = PlsqlOut.of(INSTANT);
		PlsqlOut<String> seen = new PlsqlOut<>();
		routines.inout(value, seen);
		softly.assertThat(seen.get()).as("an IN OUT").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(value.get()).as("an IN OUT, read back").isEqualTo(INSTANT);
		softly.assertThat(routines.seenObj(new ObjI(INSTANT))).as("an attribute").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenList(List.of(INSTANT))).as("an element").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenRec(new ObjI(INSTANT))).as("a RECORD's field").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(pkg(Blocks.class).instant(INSTANT)).as("a block's bind").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenLocal(INSTANT)).as("a WITH LOCAL TIME ZONE").isEqualTo("2026-12-12T13:30:15");
		softly.assertAll();
	}

	@Test
	@DisplayName("an OffsetDateTime at Z reaches the routine at the offset +00:00, in every path, with every driver")
	void offset_zero() {
		OffsetDateTime z = INSTANT.atOffset(ZoneOffset.UTC);
		Offsets routines = pkg(Offsets.class);
		SoftAssertions softly = new SoftAssertions();
		softly.assertThat(routines.seen(z)).as("a parameter").isEqualTo(AT_OFFSET_ZERO);
		PlsqlOut<OffsetDateTime> value = PlsqlOut.of(z);
		PlsqlOut<String> seen = new PlsqlOut<>();
		routines.inout(value, seen);
		softly.assertThat(seen.get()).as("an IN OUT").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(value.get()).as("an IN OUT, read back").isEqualTo(z);
		softly.assertThat(routines.seenObj(new ObjO(z))).as("an attribute").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenList(List.of(z))).as("an element").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenRec(new ObjO(z))).as("a RECORD's field").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(pkg(Blocks.class).offset(z)).as("a block's bind").isEqualTo(AT_OFFSET_ZERO);
		softly.assertThat(routines.seenLocal(z)).as("a WITH LOCAL TIME ZONE").isEqualTo("2026-12-12T13:30:15");
		softly.assertAll();
	}

	@Test
	@DisplayName("other offsets and regions reach the routine as they are")
	void others_unchanged() {
		Offsets offsets = pkg(Offsets.class);
		assertThat(offsets.seen(INSTANT.atOffset(ZoneOffset.ofHours(-3))))
				.isEqualTo("-03:00 UNKNOWN 2026-12-12T13:30:15");
		assertThat(offsets.seen(INSTANT.atOffset(ZoneOffset.ofHours(-3)).withOffsetSameInstant(ZoneOffset.ofHours(1))))
				.isEqualTo("+01:00 UNKNOWN 2026-12-12T13:30:15");
		ZonedDateTime lisbon = INSTANT.atZone(ZoneId.of("Europe/Lisbon"));
		assertThat(offsets.seen(lisbon.toOffsetDateTime())).isEqualTo("+00:00 UNKNOWN 2026-12-12T13:30:15");
	}
}
