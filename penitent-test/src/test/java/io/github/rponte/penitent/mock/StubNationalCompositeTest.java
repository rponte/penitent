package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * National text, of an {@code NVARCHAR2}, an {@code NCHAR} or an {@code NCLOB}, inside each composite a stub writes:
 * an object type, a nested table, a RECORD, an {@code INDEX BY} and a {@code %ROWTYPE}, matched by value, returned
 * and verified (#397). Written as a plain literal, it went through the database's character set first, which, if not
 * Unicode, turned what it cannot hold into a replacement character: in WE8DEC, {@code '日本😀'} became
 * {@code '¿¿¿'}, so that no stub matched it and a stub returned it altered. Each value holds CJK and an emoji, which
 * no single-byte character set holds, and an {@code 'ã'}, which WE8DEC does. The real routines fail, so a test passes
 * only through the stub.
 */
class StubNationalCompositeTest {

	/** FREIGHT_LABEL_T: an NVARCHAR2, an NCHAR(4) and an NCLOB. */
	record Label(Long id, String name, String code, String note) {
	}

	/** FREIGHT_LABELS.LABEL_REC: an NVARCHAR2 and an NCHAR(4). */
	record LabelRecord(Long id, String name, String code) {
	}

	/** FREIGHT_LABEL%ROWTYPE: an NVARCHAR2 column. */
	record LabelRow(Long id, String name) {
	}

	@PlsqlPackage("FREIGHT_LABELS")
	interface Labels {
		BigDecimal objectId(Label pLabel);

		Label objectOf(BigDecimal pId);

		BigDecimal listCount(List<String> pNames);

		List<String> listOf(BigDecimal pId);

		BigDecimal recordId(LabelRecord pLabel);

		LabelRecord recordOf(BigDecimal pId);

		List<String> mapOf(BigDecimal pId);

		BigDecimal rowId(LabelRow pLabel);

		LabelRow rowOf(BigDecimal pId);
	}

	private static final String NAME = "ação 日本😀";
	private static final String OTHER_NAME = "ação 日本😁";
	private static final String CODE = "日本中文";
	private static final String NOTE = "nota 中文 😀";

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Labels labels;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		labels = PlsqlPackages.create(Labels.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("an object type's NVARCHAR2, NCHAR and NCLOB attributes: matched, returned and verified by value")
	void object_type() {
		assertNational(Labels::objectId, Labels::objectOf, new Label(1L, NAME, CODE, NOTE),
				new Label(1L, OTHER_NAME, CODE, NOTE));
	}

	@Test
	@DisplayName("a nested table of NVARCHAR2: matched, returned and verified by value")
	void nested_table() {
		assertNational(Labels::listCount, Labels::listOf, List.of("ação", NAME), List.of("ação", OTHER_NAME));
	}

	@Test
	@DisplayName("a RECORD's NVARCHAR2 and NCHAR fields: matched, returned and verified by value")
	void record() {
		assertNational(Labels::recordId, Labels::recordOf, new LabelRecord(1L, NAME, CODE),
				new LabelRecord(1L, OTHER_NAME, CODE));
	}

	@Test
	@DisplayName("an INDEX BY of NVARCHAR2: returned, as the core sends none IN")
	void index_by() {
		Labels mock = mocks.mock(Labels.class);
		when(mock.mapOf(BigDecimal.ONE)).thenReturn(List.of("ação", NAME));

		assertThat(labels.mapOf(BigDecimal.ONE)).containsExactly("ação", NAME);
	}

	@Test
	@DisplayName("a %ROWTYPE's NVARCHAR2 column: matched, returned and verified by value")
	void rowtype() {
		assertNational(Labels::rowId, Labels::rowOf, new LabelRow(1L, NAME), new LabelRow(1L, OTHER_NAME));
	}

	/**
	 * Stubs {@code taking} for {@code value} and {@code returning} to return it; calls both, and {@code taking} with
	 * {@code other}, which differs from {@code value} only in a character outside a single-byte character set, and
	 * which no stub matches; and verifies {@code value} once and {@code other} never matched.
	 */
	private <T> void assertNational(BiFunction<Labels, T, BigDecimal> taking, BiFunction<Labels, BigDecimal, T> returning,
			T value, T other) {
		Labels mock = mocks.mock(Labels.class);
		when(taking.apply(mock, value)).thenReturn(BigDecimal.ONE);
		when(returning.apply(mock, BigDecimal.ONE)).thenReturn(value);

		assertThat(taking.apply(labels, value)).isEqualByComparingTo("1");
		assertThatThrownBy(() -> taking.apply(labels, other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
		assertThat(returning.apply(labels, BigDecimal.ONE)).isEqualTo(value);

		// once each: had the two been taken as one, each would count two calls
		taking.apply(verify(mock), value);
		taking.apply(verify(mock), other);
		assertThatThrownBy(() -> taking.apply(verify(mock, never()), value)).isInstanceOf(AssertionError.class);
	}
}
