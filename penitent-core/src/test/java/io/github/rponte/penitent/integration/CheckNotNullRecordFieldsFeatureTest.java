package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.integration.NotNullFieldTest.Blocks;
import io.github.rponte.penitent.integration.NotNullFieldTest.Inner;
import io.github.rponte.penitent.integration.NotNullFieldTest.Kinds;
import io.github.rponte.penitent.integration.NotNullFieldTest.KindsWithoutText;
import io.github.rponte.penitent.integration.NotNullFieldTest.NotNulls;
import io.github.rponte.penitent.integration.NotNullFieldTest.Outer;
import io.github.rponte.penitent.integration.NotNullFieldTest.WithoutText;
import io.github.rponte.penitent.internal.metadata.NotNullFields;

/**
 * {@link PlsqlFeature#CHECK_NOT_NULL_RECORD_FIELDS} off (#483): Penitent neither asks which fields of a RECORD are
 * {@code NOT NULL} nor refuses a {@code NULL} in one, and sends what PL/SQL itself would, at the risk the feature's
 * documentation measures. Every place {@link NotNullFieldTest} refuses, here the call goes through, and the routine
 * reads the field as {@code NULL}: these routines are compiled at the default level, where 21c and later read it so.
 */
class CheckNotNullRecordFieldsFeatureTest extends OracleIntegrationTest {

	private static final PlsqlSettings OFF = PlsqlSettings.defaults()
			.withFeature(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS, false);

	private static <T> T unchecked(Class<T> type) {
		return PlsqlPackages.create(type, DATA_SOURCE, OFF);
	}

	@Test
	@DisplayName("on by default")
	void on_by_default() {
		assertThat(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS.enabledByDefault()).isTrue();
		assertThat(PlsqlSettings.defaults().isEnabled(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS)).isTrue();
	}

	@Test
	@DisplayName("off: a null in a NOT NULL field goes in, as a parameter, an IN OUT, an element and a block's value")
	void a_field() {
		assumePackageTypesBound();
		NotNulls notNulls = unchecked(NotNulls.class);

		assertThat(notNulls.seen(Kinds.filled().withWritten(null))).isEqualTo("/-/t");
		// sent, and the routine's own p.written := p.written + 1 assigns NULL to the NOT NULL field at run time, which
		// PL/SQL refuses with VALUE_ERROR: the compiler catches only a NULL written there
		assertThatThrownBy(() -> notNulls.addOne(PlsqlOut.of(Kinds.filled().withWritten(null))))
				.isInstanceOf(PlsqlRoutineRaisedException.class).hasMessageContaining("ORA-06502");
		assertThat(notNulls.countOf(List.of(Kinds.filled(), Kinds.filled().withWritten(null)))).isEqualByComparingTo("2");
		assertThat(unchecked(Blocks.class).seen(Kinds.filled().withWritten(null))).isEqualTo("/-/t");
		assertThat(notNulls.seenOuter(new Outer("a", new Inner(null, "y")))).isEqualTo("a/");
	}

	@Test
	@DisplayName("off: a null record goes in as PL/SQL's NULL record, its fields NULL: a parameter, an IN OUT, an"
			+ " element, a field and a block's value")
	void a_whole_record() {
		assumePackageTypesBound();
		NotNulls notNulls = unchecked(NotNulls.class);

		assertThat(notNulls.seen(null)).isEqualTo("/-/");
		assertThatThrownBy(() -> notNulls.addOne(new PlsqlOut<>()))
				.isInstanceOf(PlsqlRoutineRaisedException.class).hasMessageContaining("ORA-06502");
		assertThat(notNulls.countOf(Arrays.asList(Kinds.filled(), null))).isEqualByComparingTo("2");
		assertThat(notNulls.seenOuter(new Outer("a", null))).isEqualTo("a/");
		assertThat(unchecked(Blocks.class).seen(null)).isEqualTo("/-/");
	}

	@Test
	@DisplayName("off: a NOT NULL field ignored with writesNull passes validate, and is sent NULL")
	void ignored_with_writes_null() {
		assumePackageTypesBound();
		WithoutText withoutText = unchecked(WithoutText.class);

		PlsqlPackages.validate(withoutText);

		assertThat(withoutText.seen(new KindsWithoutText(BigDecimal.ONE, null, 0, BigDecimal.ONE, BigDecimal.ONE,
				LocalDate.of(2026, 1, 2)))).isEqualTo("1/-/");
	}

	@Test
	@DisplayName("off: nothing is asked of the database, neither by validate nor by a first call")
	void nothing_asked() {
		long blocks = NotNullFields.blocksCompiled();
		long rounds = NotNullFields.roundTrips();
		NotNulls notNulls = unchecked(NotNulls.class);

		PlsqlPackages.validate(notNulls);
		notNulls.seen(Kinds.filled());
		notNulls.seenOuter(new Outer("a", new Inner(BigDecimal.ONE, null)));

		assertThat(NotNullFields.blocksCompiled() - blocks).as("blocks compiled").isZero();
		assertThat(NotNullFields.roundTrips() - rounds).as("round trips").isZero();
	}
}
