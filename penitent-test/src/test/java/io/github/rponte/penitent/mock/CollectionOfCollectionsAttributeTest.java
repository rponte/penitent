package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A collection of collections as an attribute (#612), which a stub returns and sets as an {@code OUT}, and which a
 * stub matches and verify counts by value, level by level: of an object type, of a package RECORD, and one whose
 * innermost elements are object types; and one whose innermost elements are a package RECORD or a {@code %ROWTYPE},
 * returned, matched and held by a RECORD. The real routines fail, so a test passes only through the mock.
 */
class CollectionOfCollectionsAttributeTest {

	/** FREIGHT_GRID_T. */
	record Grid(Long id, List<List<String>> cells) {
	}

	/** FREIGHT_GRIDS.REPORT_T. */
	record Report(String title, List<List<String>> cells) {
	}

	/** FREIGHT_ITEM_T. */
	record Item(Long id, String uf) {
	}

	/** FREIGHT_LOT_T. */
	record Lot(Long id, List<List<Item>> items) {
	}

	@PlsqlPackage("FREIGHT_GRIDS")
	interface Grids {
		Grid gridOf(BigDecimal pId);

		void loadGrid(BigDecimal pId, PlsqlOut<Grid> pGrid);

		Report reportOf(BigDecimal pId);

		Lot lotOf(BigDecimal pId);

		BigDecimal takesGrid(Grid pGrid);

		BigDecimal takesReport(Report pReport);
	}

	/** FREIGHT_REC_GRIDS.REC_T, and FREIGHT_ITEM%ROWTYPE. */
	record Rec(Long id, String uf) {
	}

	/** FREIGHT_REC_GRIDS.HOLDER_T. */
	record Holder(String title, List<List<Rec>> recs, List<List<Rec>> itemRows) {
	}

	@PlsqlPackage("FREIGHT_REC_GRIDS")
	interface RecGrids {
		List<List<Rec>> recGridOf(BigDecimal pId);

		List<List<Rec>> rowGridOf(BigDecimal pId);

		Holder holderOf(BigDecimal pId);

		BigDecimal takesRecGrid(List<List<Rec>> pGrid);

		BigDecimal takesRowGrid(List<List<Rec>> pGrid);
	}

	private static final Grid GRID = new Grid(1L, Arrays.asList(List.of("a", "b"), List.of(), null,
			Arrays.asList("c", null)));

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Grids grids;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		grids = PlsqlPackages.create(Grids.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns an object type holding one, an inner one empty and one NULL, and sets it as an OUT")
	void returned_and_out() {
		Grids mock = mocks.mock(Grids.class);
		when(mock.gridOf(BigDecimal.ONE)).thenReturn(GRID);
		when(mock.gridOf(BigDecimal.TEN)).thenReturn(new Grid(10L, null));
		doNothing().when(mock).loadGrid(eq(new BigDecimal("2")), out(new Grid(2L, List.of(List.of("x")))));

		assertThat(grids.gridOf(BigDecimal.ONE)).isEqualTo(GRID);
		assertThat(grids.gridOf(BigDecimal.TEN)).isEqualTo(new Grid(10L, null));
		PlsqlOut<Grid> grid = new PlsqlOut<>();
		grids.loadGrid(new BigDecimal("2"), grid);
		assertThat(grid.get()).isEqualTo(new Grid(2L, List.of(List.of("x"))));
	}

	@Test
	@DisplayName("a stub returns a package RECORD holding one, and an object type holding one of object types")
	void record_and_object_elements() {
		Grids mock = mocks.mock(Grids.class);
		Report report = new Report("r", List.of(List.of("a"), List.of("b", "c")));
		Lot lot = new Lot(1L, Arrays.asList(List.of(new Item(1L, "SP")), Arrays.asList(new Item(2L, "CE"), null),
				List.of()));
		when(mock.reportOf(BigDecimal.ONE)).thenReturn(report);
		when(mock.lotOf(BigDecimal.ONE)).thenReturn(lot);

		assertThat(grids.reportOf(BigDecimal.ONE)).isEqualTo(report);
		assertThat(grids.lotOf(BigDecimal.ONE)).isEqualTo(lot);
	}

	@Test
	@DisplayName("a stub matches it by value, each inner one in order, and verify counts it")
	void matched_by_value() {
		Grids mock = mocks.mock(Grids.class);
		when(mock.takesGrid(GRID)).thenReturn(BigDecimal.ONE);
		Report report = new Report("r", List.of(List.of("a", "b")));
		when(mock.takesReport(report)).thenReturn(BigDecimal.TEN);

		assertThat(grids.takesGrid(GRID)).isEqualByComparingTo("1");
		assertThat(grids.takesReport(report)).isEqualByComparingTo("10");
		for (Grid other : new Grid[] { new Grid(1L, List.of(List.of("a", "b"))),
				new Grid(1L, Arrays.asList(List.of("b", "a"), List.of(), null, Arrays.asList("c", null))),
				new Grid(1L, Arrays.asList(List.of("a", "b"), null, List.of(), Arrays.asList("c", null))),
				new Grid(1L, null) }) {
			assertThatThrownBy(() -> grids.takesGrid(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		assertThatThrownBy(() -> grids.takesReport(new Report("r", List.of(List.of("a"), List.of("b")))))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		verify(mock).takesGrid(GRID);
		verify(mock).takesReport(report);
	}

	@Test
	@DisplayName("of a package RECORD and of a %ROWTYPE: returned, held by a RECORD, and matched by value")
	void of_records_and_rows() {
		RecGrids mock = mocks.mock(RecGrids.class);
		List<List<Rec>> grid = List.of(List.of(new Rec(1L, "SP")), List.of(new Rec(2L, null), new Rec(null, "CE")),
				List.of());
		Holder holder = new Holder("h", grid, List.of(List.of(new Rec(3L, "RJ"))));
		when(mock.recGridOf(BigDecimal.ONE)).thenReturn(grid);
		when(mock.rowGridOf(BigDecimal.ONE)).thenReturn(grid);
		when(mock.holderOf(BigDecimal.ONE)).thenReturn(holder);
		when(mock.takesRecGrid(grid)).thenReturn(BigDecimal.ONE);
		when(mock.takesRowGrid(grid)).thenReturn(BigDecimal.TEN);

		RecGrids grids = PlsqlPackages.create(RecGrids.class, dataSource);
		assertThat(grids.recGridOf(BigDecimal.ONE)).isEqualTo(grid);
		assertThat(grids.rowGridOf(BigDecimal.ONE)).isEqualTo(grid);
		assertThat(grids.holderOf(BigDecimal.ONE)).isEqualTo(holder);
		assertThat(grids.takesRecGrid(grid)).isEqualByComparingTo("1");
		assertThat(grids.takesRowGrid(grid)).isEqualByComparingTo("10");
		List<List<Rec>> other = List.of(List.of(new Rec(1L, "SP")), List.of(new Rec(null, "CE"), new Rec(2L, null)),
				List.of());
		assertThatThrownBy(() -> grids.takesRecGrid(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
		assertThatThrownBy(() -> grids.takesRowGrid(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
		verify(mock).takesRecGrid(grid);
		verify(mock).takesRowGrid(grid);
	}
}
