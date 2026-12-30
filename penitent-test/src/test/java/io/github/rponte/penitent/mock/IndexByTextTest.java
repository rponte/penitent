package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * An {@code INDEX BY VARCHAR2} of a scalar (#227, phase 3a), which a stub returns and sets as an {@code OUT}, a
 * {@code Map<String, V>} with its keys, and which a stub matches, and verify counts, by its keys and values, as an
 * {@code IN} and an {@code IN OUT}; each kind of scalar. One of a RECORD stays refused, as a call refuses it. The real
 * routines fail, so a test passes only through the mock.
 */
class IndexByTextTest {

	/** FREIGHT_INDEX_BY_TEXT.STOP_T. */
	record Stop(Long id, String uf) {
	}

	@PlsqlPackage("FREIGHT_INDEX_BY_TEXT")
	interface Freights {
		Map<String, BigDecimal> qtyOf(BigDecimal pId);

		void loadQty(BigDecimal pId, PlsqlOut<Map<String, BigDecimal>> pQty);

		BigDecimal takesQty(Map<String, BigDecimal> pQty);

		void addQty(PlsqlOut<Map<String, BigDecimal>> pQty);

		Map<String, String> namesOf(BigDecimal pId);

		BigDecimal takesNames(Map<String, String> pNames);

		Map<String, String> nationalOf(BigDecimal pId);

		Map<String, byte[]> rawsOf(BigDecimal pId);

		Map<String, Timestamp> datesOf(BigDecimal pId);

		Map<String, Timestamp> stampsOf(BigDecimal pId);

		BigDecimal takesStamps(Map<String, Timestamp> pStamps);

		Map<String, Boolean> flagsOf(BigDecimal pId);

		BigDecimal takesFlags(Map<String, Boolean> pFlags);

		Map<String, String> notesOf(BigDecimal pId);

		void loadNotes(BigDecimal pId, PlsqlOut<Map<Integer, String>> pNotes);

		Map<String, Stop> stopsOf(BigDecimal pId);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Freights freights;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	/** The database's major version: 12 for 12.2. */
	private static int major() {
		try (java.sql.Connection connection = dataSource.getConnection()) {
			return connection.getMetaData().getDatabaseMajorVersion();
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		freights = PlsqlPackages.create(Freights.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** Keys in an order that is not Oracle's, a NULL value, and one with a quote. */
	private static Map<String, BigDecimal> byUf() {
		Map<String, BigDecimal> map = new LinkedHashMap<>();
		map.put("SP", BigDecimal.valueOf(9));
		map.put("AC", BigDecimal.valueOf(3));
		map.put("d'Oeste", null);
		return map;
	}

	/** {@link #byUf()} in Oracle's order of its keys. */
	private static Map<String, BigDecimal> byUfInOrder() {
		Map<String, BigDecimal> map = new LinkedHashMap<>();
		map.put("AC", BigDecimal.valueOf(3));
		map.put("SP", BigDecimal.valueOf(9));
		map.put("d'Oeste", null);
		return map;
	}

	@Test
	@DisplayName("a stub returns a Map with its keys, read in Oracle's order, and an empty one")
	void returned() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.qtyOf(BigDecimal.ONE)).thenReturn(byUf());
		when(mock.qtyOf(BigDecimal.TEN)).thenReturn(Map.of());

		assertThat(freights.qtyOf(BigDecimal.ONE)).containsExactlyEntriesOf(byUfInOrder());
		assertThat(freights.qtyOf(BigDecimal.TEN)).isEmpty();
	}

	@Test
	@DisplayName("a stub sets one as an OUT, and an IN OUT to what comes out, whatever went in")
	void out_and_in_out() {
		Freights mock = mocks.mock(Freights.class);
		doNothing().when(mock).loadQty(eq(BigDecimal.ONE), out(byUf()));
		doNothing().when(mock).addQty(out(Map.of("new", BigDecimal.TEN)));

		PlsqlOut<Map<String, BigDecimal>> qty = new PlsqlOut<>();
		freights.loadQty(BigDecimal.ONE, qty);
		assertThat(qty.get()).containsExactlyEntriesOf(byUfInOrder());
		PlsqlOut<Map<String, BigDecimal>> inOut = PlsqlOut.of(byUf());
		freights.addQty(inOut);
		assertThat(inOut.get()).containsExactlyEntriesOf(Map.of("new", BigDecimal.TEN));
	}

	@Test
	@DisplayName("a stub matches one by its keys and values, whatever their order in Java, and verify counts it")
	void matched() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.takesQty(byUf())).thenReturn(BigDecimal.ONE);
		when(mock.takesNames(Map.of("SP", "São Paulo"))).thenReturn(BigDecimal.TEN);

		assertThat(freights.takesQty(byUfInOrder())).isEqualByComparingTo("1");
		assertThat(freights.takesNames(Map.of("SP", "São Paulo"))).isEqualByComparingTo("10");
		Map<String, BigDecimal> otherKey = new LinkedHashMap<>(byUf());
		otherKey.remove("SP");
		otherKey.put("sp", BigDecimal.valueOf(9));
		for (Map<String, BigDecimal> other : List.of(otherKey, Map.of("SP", BigDecimal.ONE),
				Map.<String, BigDecimal>of())) {
			assertThatThrownBy(() -> freights.takesQty(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		verify(mock).takesQty(byUf());
		verify(mock).takesNames(Map.of("SP", "São Paulo"));
	}

	@Test
	@DisplayName("each kind of scalar returned: a text with a quote, a national text, bytes, a date, nanoseconds,"
			+ " a BOOLEAN; a CLOB beyond 32 KB from 18c on")
	void scalars() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.namesOf(BigDecimal.ONE)).thenReturn(Map.of("SP", "São Paulo d'Oeste"));
		when(mock.nationalOf(BigDecimal.ONE)).thenReturn(Map.of("CN", "中文"));
		when(mock.rawsOf(BigDecimal.ONE)).thenReturn(Map.of("SP", new byte[] { 1, 2, (byte) 255 }));
		Timestamp date = Timestamp.valueOf("2026-12-27 10:30:15");
		when(mock.datesOf(BigDecimal.ONE)).thenReturn(Map.of("SP", date));
		Timestamp stamp = Timestamp.valueOf("2026-12-27 10:30:15.123456789");
		when(mock.stampsOf(BigDecimal.ONE)).thenReturn(Map.of("SP", stamp));
		Map<String, Boolean> flags = new LinkedHashMap<>();
		flags.put("AC", true);
		flags.put("RJ", null);
		flags.put("SP", false);
		when(mock.flagsOf(BigDecimal.ONE)).thenReturn(flags);

		assertThat(freights.namesOf(BigDecimal.ONE)).containsExactlyEntriesOf(Map.of("SP", "São Paulo d'Oeste"));
		assertThat(freights.nationalOf(BigDecimal.ONE)).containsExactlyEntriesOf(Map.of("CN", "中文"));
		assertThat(freights.rawsOf(BigDecimal.ONE).get("SP")).containsExactly(1, 2, 255);
		assertThat(freights.datesOf(BigDecimal.ONE)).containsExactlyEntriesOf(Map.of("SP", date));
		assertThat(freights.stampsOf(BigDecimal.ONE)).containsExactlyEntriesOf(Map.of("SP", stamp));
		assertThat(freights.flagsOf(BigDecimal.ONE)).containsExactlyEntriesOf(flags);
	}

	@Test
	@DisplayName("a CLOB beyond 32 KB returned from 18c on; refused as it is stubbed below, where Oracle frees the LOB"
			+ " the stub makes as it hands the INDEX BY back, and now and then kills the session doing it (#678)")
	void a_lob() {
		Freights mock = mocks.mock(Freights.class);
		String note = "x".repeat(32000) + "y".repeat(8000);
		if (major() >= 18) {
			when(mock.notesOf(BigDecimal.ONE)).thenReturn(Map.of("SP", note));
			assertThat(freights.notesOf(BigDecimal.ONE)).containsExactlyEntriesOf(Map.of("SP", note));
		} else {
			assertThatThrownBy(() -> when(mock.notesOf(BigDecimal.ONE)).thenReturn(Map.of("SP", note)))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("the return value of PENITENT_IT_MOCKS.FREIGHT_INDEX_BY_TEXT.NOTES_OF")
					.hasMessageContaining("Oracle before 18c frees a LOB an INDEX BY holds");
		}
		// a null one makes no LOB, and goes on any version but Oracle 11.2, where the core refuses the call: no list of
		// Oracle's holds a CLOB (#452)
		Map<String, String> none = new LinkedHashMap<>();
		none.put("SP", null);
		when(mock.notesOf(BigDecimal.TEN)).thenReturn(none);
		if (major() < 12) {
			assertThatThrownBy(() -> freights.notesOf(BigDecimal.TEN)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("CLOB, which no list holds");
			return;
		}
		assertThat(freights.notesOf(BigDecimal.TEN)).containsExactlyEntriesOf(none);
	}

	@Test
	@DisplayName("an INDEX BY PLS_INTEGER of CLOB set as an OUT: whole from 18c on, refused as it is stubbed below (#678)")
	void a_lob_by_integer_out() {
		Freights mock = mocks.mock(Freights.class);
		String note = "x".repeat(32000) + "y".repeat(8000);
		if (major() >= 18) {
			doNothing().when(mock).loadNotes(eq(BigDecimal.ONE), out(Map.of(-5, note)));
			PlsqlOut<Map<Integer, String>> notes = new PlsqlOut<>();
			freights.loadNotes(BigDecimal.ONE, notes);
			assertThat(notes.get()).containsExactlyEntriesOf(Map.of(-5, note));
		} else {
			assertThatThrownBy(() -> doNothing().when(mock).loadNotes(eq(BigDecimal.ONE), out(Map.of(-5, note))))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_NOTES of PENITENT_IT_MOCKS.FREIGHT_INDEX_BY_TEXT.LOAD_NOTES")
					.hasMessageContaining("Oracle before 18c frees a LOB an INDEX BY holds");
		}
	}

	@Test
	@DisplayName("a stub matches by a TIMESTAMP's nanoseconds and by a BOOLEAN's value, which the dictionary names"
			+ " PL/SQL BOOLEAN before 23ai (#649)")
	void matched_scalars() {
		Freights mock = mocks.mock(Freights.class);
		Timestamp stamp = Timestamp.valueOf("2026-12-27 10:30:15.123456789");
		when(mock.takesStamps(Map.of("SP", stamp))).thenReturn(BigDecimal.ONE);

		assertThat(freights.takesStamps(Map.of("SP", stamp))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> freights.takesStamps(Map.of("SP", Timestamp.valueOf("2026-12-27 10:30:15.123456788"))))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		when(mock.takesFlags(Map.of("SP", false))).thenReturn(BigDecimal.TEN);
		assertThat(freights.takesFlags(Map.of("SP", false))).isEqualByComparingTo("10");
		assertThatThrownBy(() -> freights.takesFlags(Map.of("SP", true)))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
	}

	@Test
	@DisplayName("one of a RECORD stays refused, by the core, as a call would be")
	void of_a_record_refused() {
		Freights mock = mocks.mock(Freights.class);

		assertThatThrownBy(() -> when(mock.stopsOf(BigDecimal.ONE)).thenReturn(Map.of("SP", new Stop(1L, "SP"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("STOPS_BY_UF")
				.hasMessageContaining("only of a scalar");
	}
}
