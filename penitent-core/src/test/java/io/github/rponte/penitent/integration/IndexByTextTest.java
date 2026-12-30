package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An {@code INDEX BY VARCHAR2} of a scalar as a {@code Map<String, V>} (#227, phase 3a), which no driver binds: the
 * call goes in an anonymous block, the keys in a {@code DBMS_SQL.VARCHAR2A} and the values in the {@code DBMS_SQL}
 * table of their family, which the block puts at their keys, and walks back with {@code FIRST} and {@code NEXT}.
 * Every scalar family, sent and read; a parameter, a return value, an {@code OUT} and an {@code IN OUT}; Oracle's
 * order kept. Refused before the call: a {@code null} key, one longer than declared or that the database's character
 * set cannot hold, and keys a linguistic session makes one; an {@code INDEX BY VARCHAR2} as a {@code List}, of a
 * composite or a collection, which phase 3b is for.
 */
class IndexByTextTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface Texts {
		Map<String, BigDecimal> echoNumbers(Map<String, BigDecimal> value);

		String seenNumbers(Map<String, BigDecimal> value);

		Map<String, Integer> echoIntegers(Map<String, Integer> value);

		Map<String, String> echoTexts(Map<String, String> value);

		String seenTexts(Map<String, String> value);

		Map<String, String> echoBigTexts(Map<String, String> value);

		String seenBigTexts(Map<String, String> value);

		Map<String, String> echoChars(Map<String, String> value);

		String seenChars(Map<String, String> value);

		Map<String, String> echoNationalTexts(Map<String, String> value);

		String seenNationalTexts(Map<String, String> value);

		Map<String, byte[]> echoRaws(Map<String, byte[]> value);

		String seenRaws(Map<String, byte[]> value);

		Map<String, Timestamp> echoDates(Map<String, Timestamp> value);

		String seenDates(Map<String, LocalDateTime> value);

		Map<String, Timestamp> echoStamps(Map<String, Timestamp> value);

		String seenStamps(Map<String, LocalDateTime> value);

		Map<String, OffsetDateTime> echoZoned(Map<String, OffsetDateTime> value);

		String seenZoned(Map<String, ZonedDateTime> value);

		Map<String, Instant> echoInstants(Map<String, Instant> value);

		String seenInstants(Map<String, Instant> value);

		Map<String, Duration> echoDaySpans(Map<String, Duration> value);

		String seenDaySpans(Map<String, Duration> value);

		Map<String, Period> echoMonthSpans(Map<String, Period> value);

		String seenMonthSpans(Map<String, Period> value);

		Map<String, String> echoClobs(Map<String, String> value);

		Map<String, String> clobsMade();

		String seenClobs(Map<String, String> value);

		Map<String, byte[]> echoBlobs(Map<String, byte[]> value);

		String seenBlobs(Map<String, byte[]> value);

		Map<String, Double> echoDoubles(Map<String, Double> value);

		String seenDoubles(Map<String, Double> value);

		Map<String, Float> echoFloats(Map<String, Float> value);

		String seenFloats(Map<String, Float> value);

		Map<String, Boolean> echoFlags(Map<String, Boolean> value);

		String seenFlags(Map<String, Boolean> value);

		Map<String, BigDecimal> letters();

		@PlsqlRoutine("LETTERS")
		SortedMap<String, BigDecimal> sortedLetters();

		@PlsqlRoutine("LETTERS")
		TreeMap<String, BigDecimal> treeLetters();

		void numbersOut(PlsqlOut<Map<String, BigDecimal>> value);

		void addOne(PlsqlOut<Map<String, BigDecimal>> value);

		String seenTwo(Map<String, BigDecimal> first, Boolean flag, Map<String, String> second);
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface AsList {
		@PlsqlRoutine("LETTERS")
		List<BigDecimal> letters();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface ListSent {
		String seenNumbers(List<BigDecimal> value);
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface IntegerKeys {
		String seenNumbers(Map<Integer, BigDecimal> value);
	}

	record Rec(BigDecimal id, String name) {
	}

	record Doc(String v) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface RecordsRead {
		Map<String, Rec> recsOf();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface RecordsSent {
		BigDecimal seenRecs(Map<String, Rec> value);
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface Objects {
		Map<String, Doc> objectsOf();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface RowTypes {
		Map<String, Rec> rowTypesOf();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface Lists {
		Map<String, List<BigDecimal>> listsOf();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT")
	interface NotCarried {
		Map<String, String> nationalClobsOf();

		Map<String, byte[]> longRawsOf();

		Map<String, String> longNationalTextsOf();

		Map<String, byte[]> echoWidestRaws(Map<String, byte[]> value);
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_TEXT_JSON")
	interface Json {
		Map<String, String> docsOf();

		void docOf(Map<String, BigDecimal> value, PlsqlOut<String> doc);

		void wrap(Map<String, BigDecimal> value, PlsqlOut<String> doc);

		String counted(Map<String, BigDecimal> value);
	}

	private final Texts texts = pkg(Texts.class);

	/** Keys in the order Java gives them, which is not Oracle's: Oracle walks them by its own order. */
	private static <V> Map<String, V> keyed(String k1, V v1, String k2, V v2) {
		Map<String, V> map = new LinkedHashMap<>();
		map.put(k1, v1);
		map.put(k2, v2);
		return map;
	}

	/** {@code sent}, read back from the routine, in Oracle's order of the keys: {@code A} before {@code b}. */
	private static <V> void echoed(Map<String, V> read, V a, V b) {
		assertThat(read).isInstanceOf(LinkedHashMap.class);
		assertThat(read.keySet()).containsExactly("A", "b");
		assertThat(read.get("A")).isEqualTo(a);
		assertThat(read.get("b")).isEqualTo(b);
	}

	@Test
	@DisplayName("numbers sent and read with their keys, in Oracle's order, a NULL value: NUMBER and PLS_INTEGER")
	void numbers() {
		BigDecimal big = new BigDecimal("12345678901234567890.123456789");
		assertThat(texts.seenNumbers(keyed("b", big, "A", null))).isEqualTo("2: A=- b=12345678901234567890.123456789 ");
		echoed(texts.echoNumbers(keyed("b", big, "A", null)), null, big);
		echoed(texts.echoIntegers(keyed("b", -7, "A", Integer.MAX_VALUE)), Integer.MAX_VALUE, -7);
	}

	@Test
	@DisplayName("texts sent and read: VARCHAR2 beyond Latin-1, of 32,767 characters, CHAR with its blanks, NVARCHAR2")
	void texts() {
		assumePackageTypesBound();
		String big = "x".repeat(32767);
		assertThat(texts.seenTexts(keyed("b", "çé", "A", null))).isEqualTo("2: A=- b=çé#2 ");
		echoed(texts.echoTexts(keyed("b", "çé", "A", "")), null, "çé");
		assertThat(texts.seenBigTexts(keyed("b", big, "A", "y"))).isEqualTo("2: A=1 b=32767 ");
		echoed(texts.echoBigTexts(keyed("b", big, "A", "y")), "y", big);
		assertThat(texts.seenChars(keyed("b", "ab", "A", null))).isEqualTo("2: A=- b=[ab ] ");
		echoed(texts.echoChars(keyed("b", "ab", "A", null)), null, "ab ");
		assertThat(texts.seenNationalTexts(keyed("b", "中文é", "A", null))).isEqualTo("2: A=- b=\\4E2D\\6587\\00E9 ");
		echoed(texts.echoNationalTexts(keyed("b", "中文é", "A", null)), null, "中文é");
	}

	@Test
	@DisplayName("RAW, BLOB and CLOB sent and read: a CLOB beyond 32 KB, on every version; one the routine makes,"
			+ " from 18c on")
	void binaries_and_lobs() {
		assumePackageTypesBound();
		assertThat(texts.seenRaws(keyed("b", new byte[] { 1, 2, (byte) 255 }, "A", null))).isEqualTo("2: A=- b=0102FF ");
		Map<String, byte[]> raws = texts.echoRaws(keyed("b", new byte[] { 1, 2, (byte) 255 }, "A", new byte[0]));
		assertThat(raws.keySet()).containsExactly("A", "b");
		assertThat(raws.get("A")).isNull();
		assertThat(raws.get("b")).containsExactly(1, 2, 255);
		assertThat(texts.seenBlobs(keyed("b", new byte[] { 1, 2, (byte) 255 }, "A", null))).isEqualTo("2: A=- b=0102FF ");
		Map<String, byte[]> blobs = texts.echoBlobs(keyed("b", new byte[] { 1, 2, (byte) 255 }, "A", null));
		assertThat(blobs.keySet()).containsExactly("A", "b");
		assertThat(blobs.get("b")).containsExactly(1, 2, 255);
		String long_ = "x".repeat(32000) + "y".repeat(8000);
		assertThat(texts.seenClobs(keyed("b", long_, "A", null))).isEqualTo("2: A=- b=40000 ");
		echoed(texts.echoClobs(keyed("b", long_, "A", null)), null, long_);
		// one the routine makes: Oracle before 18c frees it as it hands the INDEX BY back, as an INDEX BY PLS_INTEGER's
		// (#643)
		if (DATABASE_MAJOR_VERSION >= 18) {
			echoed(texts.clobsMade(), null, long_);
		} else {
			assertThatThrownBy(texts::clobsMade).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("the return value of ")
					.hasMessageContaining("Oracle before 18c frees a LOB an INDEX BY holds");
		}
	}

	@Test
	@DisplayName("dates and times sent and read: a wall time a zone skipped, nanoseconds, a region, an instant")
	void dates_and_times() {
		assertThat(texts.seenDates(keyed("b", LocalDateTime.parse("2018-11-04T00:30:00"), "A", null)))
				.isEqualTo("2: A=- b=2018-11-04 00:30:00 ");
		Timestamp date = Timestamp.valueOf("2026-12-27 10:30:15");
		echoed(texts.echoDates(keyed("b", date, "A", null)), null, date);
		assertThat(texts.seenStamps(keyed("b", LocalDateTime.parse("2026-12-27T10:30:15.123456789"), "A", null)))
				.isEqualTo("2: A=- b=2026-12-27 10:30:15.123456789 ");
		Timestamp stamp = Timestamp.valueOf("2026-12-27 10:30:15.123456789");
		echoed(texts.echoStamps(keyed("b", stamp, "A", null)), null, stamp);
		// in July, which every time zone file of Oracle's has at -03:00 in Sao Paulo; 12.2's has a summer time in
		// December, which Brazil no longer has (#500)
		assertThat(texts.seenZoned(keyed("b", ZonedDateTime.of(2026, 7, 27, 10, 30, 15, 500_000_000,
				ZoneId.of("America/Sao_Paulo")), "A", null)))
				.isEqualTo("2: A=- b=2026-07-27 10:30:15.500 AMERICA/SAO_PAULO ");
		OffsetDateTime offset = OffsetDateTime.of(2026, 12, 27, 10, 30, 15, 500_000_000, ZoneOffset.ofHours(-3));
		echoed(texts.echoZoned(keyed("b", offset, "A", null)), null, offset);
		Instant instant = Instant.parse("2026-12-27T10:30:15Z");
		assertThat(texts.seenInstants(keyed("b", instant, "A", null))).isEqualTo("2: A=- b=2026-12-27 10:30:15 ");
		echoed(texts.echoInstants(keyed("b", instant, "A", null)), null, instant);
	}

	@Test
	@DisplayName("intervals, binary floating point with NaN and infinity, and BOOLEAN, on every driver")
	void intervals_floats_and_flags() {
		Duration span = Duration.parse("P1DT2H3M4.5S");
		assertThat(texts.seenDaySpans(keyed("b", span, "A", null))).isEqualTo("2: A=- b=+000000001 02:03:04.500000000 ");
		echoed(texts.echoDaySpans(keyed("b", span, "A", null)), null, span);
		assertThat(texts.seenMonthSpans(keyed("b", Period.of(1, 2, 0), "A", null))).isEqualTo("2: A=- b=+000000001-02 ");
		echoed(texts.echoMonthSpans(keyed("b", Period.of(1, 2, 0), "A", null)), null, Period.of(1, 2, 0));
		assertThat(texts.seenDoubles(keyed("b", Double.NaN, "A", null))).isEqualTo("2: A=- b=Nan ");
		echoed(texts.echoDoubles(keyed("b", Double.NaN, "A", -0.5)), -0.5, Double.NaN);
		assertThat(texts.seenFloats(keyed("b", Float.POSITIVE_INFINITY, "A", null))).isEqualTo("2: A=- b=Inf ");
		echoed(texts.echoFloats(keyed("b", Float.POSITIVE_INFINITY, "A", 1.5f)), 1.5f, Float.POSITIVE_INFINITY);
		assertThat(texts.seenFlags(keyed("b", false, "A", true))).isEqualTo("2: A=TRUE b=FALSE ");
		assertThat(texts.seenFlags(keyed("b", null, "A", true))).isEqualTo("2: A=TRUE b=- ");
		echoed(texts.echoFlags(keyed("b", false, "A", null)), null, false);
	}

	@Test
	@DisplayName("read in Oracle's order into a Map, or sorted into a SortedMap and a TreeMap; a key at its declared"
			+ " length")
	void read_order() {
		Map<String, BigDecimal> letters = texts.letters();
		assertThat(letters).isInstanceOf(LinkedHashMap.class);
		assertThat(letters.keySet()).containsExactly("0123456789", "A", "a", "b");
		assertThat(letters.get("0123456789")).isNull();
		assertThat(letters.get("b")).isEqualByComparingTo("2");
		assertThat(texts.sortedLetters()).isInstanceOf(TreeMap.class).containsOnlyKeys("0123456789", "A", "a", "b");
		assertThat(texts.treeLetters().firstKey()).isEqualTo("0123456789");
	}

	@Test
	@DisplayName("an OUT, an IN OUT the routine adds to, and two of them in one call beside a BOOLEAN")
	void out_and_in_out() {
		PlsqlOut<Map<String, BigDecimal>> out = new PlsqlOut<>();
		texts.numbersOut(out);
		assertThat(out.get().keySet()).containsExactly("0123456789", "A", "a", "b");
		PlsqlOut<Map<String, BigDecimal>> inOut = PlsqlOut.of(keyed("b", BigDecimal.ONE, "A", BigDecimal.TEN));
		texts.addOne(inOut);
		assertThat(inOut.get().keySet()).containsExactly("A", "b", "new");
		assertThat(inOut.get().get("new")).isEqualByComparingTo("2");
		assertThat(texts.seenTwo(keyed("b", BigDecimal.ONE, "A", null), true, keyed("z", "w", "y", null)))
				.isEqualTo("2: A=- b=1 | TRUE | 2: y=- z=w#1 ");
	}

	@Test
	@DisplayName("null sent as an empty one, which is what NULL is for an INDEX BY; an empty one; a HashMap")
	void null_and_empty() {
		assertThat(texts.seenNumbers(null)).isEqualTo("0: ");
		assertThat(texts.seenNumbers(Map.of())).isEqualTo("0: ");
		assertThat(texts.echoNumbers(Map.of())).isEmpty();
		Map<String, BigDecimal> hash = new HashMap<>(Map.of("k", BigDecimal.ONE));
		assertThat(texts.seenNumbers(hash)).isEqualTo("1: k=1 ");
	}

	@Test
	@DisplayName("a null key, and one longer than the INDEX BY declares, refused before the call")
	void keys_refused() {
		Map<String, BigDecimal> nullKey = new HashMap<>();
		nullKey.put(null, BigDecimal.ONE);
		assertThatThrownBy(() -> texts.seenNumbers(nullKey)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of ").hasMessageContaining("FIXTURE_INDEX_BY_TEXT.SEEN_NUMBERS")
				.hasMessageContaining("a null key");
		assertThatThrownBy(() -> texts.seenNumbers(Map.of("01234567890", BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P_VALUE of ")
				.hasMessageContaining("INDEX BY VARCHAR2(10)").hasMessageContaining("01234567890");
		// 12 bytes in AL32UTF8, which a VARCHAR2(10) of bytes does not hold; 6 in a character set of one byte each
		if (unicode()) {
			assertThatThrownBy(() -> texts.seenNumbers(Map.of("ç".repeat(6), BigDecimal.ONE)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("INDEX BY VARCHAR2(10)")
					.hasMessageContaining("çççççç");
		} else {
			assertThat(texts.seenNumbers(Map.of("ç".repeat(6), BigDecimal.ONE))).isEqualTo("1: çççççç=1 ");
		}
	}

	@Test
	@DisplayName("a key the database's character set cannot hold: refused before the call, not sent as '¿'")
	void key_beyond_the_character_set() {
		if (unicode()) {
			assertThat(texts.seenNumbers(Map.of("中", BigDecimal.ONE))).isEqualTo("1: 中=1 ");
			return;
		}
		assertThatThrownBy(() -> texts.seenNumbers(Map.of("中", BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P_VALUE of ")
				.hasMessageContaining("character set");
	}

	@Test
	@DisplayName("keys a linguistic, case-insensitive session makes one: refused, not one of them lost")
	void keys_that_collide() {
		try (com.zaxxer.hikari.HikariDataSource linguistic = newPool()) {
			linguistic.setConnectionInitSql("BEGIN EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_COMP = LINGUISTIC';"
					+ " EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_SORT = BINARY_CI'; END;");
			Map<String, BigDecimal> keys = new LinkedHashMap<>();
			keys.put("a", BigDecimal.ONE);
			keys.put("A", BigDecimal.TEN);
			assertThatThrownBy(() -> PlsqlPackages.create(Texts.class, linguistic).seenNumbers(keys))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P_VALUE of ")
					.hasMessageContaining("2 keys sent, 1 kept").hasMessageContaining("NLS_COMP");
		}
	}

	@Test
	@DisplayName("as a List, read or sent, refused: its keys are its data; a Map of Integer keys refused")
	void as_list_refused() {
		assertThatThrownBy(() -> pkg(AsList.class).letters()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FIXTURE_INDEX_BY_TEXT.NUMBERS").hasMessageContaining("INDEX BY VARCHAR2")
				.hasMessageContaining("Map<String, ");
		assertThatThrownBy(() -> pkg(ListSent.class).seenNumbers(List.of(BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("Map<String, ");
		assertThatThrownBy(() -> pkg(IntegerKeys.class).seenNumbers(Map.of(1, BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("whose keys are String, not Integer");
	}

	@Test
	@DisplayName("of a RECORD, an OBJECT, a %ROWTYPE and a collection, read or sent: still refused, before the call")
	void composites_refused() {
		assertThatThrownBy(() -> pkg(RecordsRead.class).recsOf()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FIXTURE_INDEX_BY_TEXT.RECS").hasMessageContaining("INDEX BY VARCHAR2")
				.hasMessageContaining("only of a scalar");
		assertThatThrownBy(() -> pkg(RecordsSent.class).seenRecs(Map.of("a", new Rec(BigDecimal.ONE, "n"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("only of a scalar");
		assertThatThrownBy(() -> pkg(Objects.class).objectsOf()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("only of a scalar");
		assertThatThrownBy(() -> pkg(RowTypes.class).rowTypesOf()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("only of a scalar");
		assertThatThrownBy(() -> pkg(Lists.class).listsOf()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("only of a scalar");
	}

	@Test
	@DisplayName("of a scalar no DBMS_SQL table carries refused: NCLOB, JSON, a RAW beyond 16,383 bytes, a national text"
			+ " beyond 5,461 characters; the widest RAW carried")
	void scalars_not_carried() {
		assumePackageTypesBound();
		NotCarried notCarried = pkg(NotCarried.class);
		assertThatThrownBy(notCarried::nationalClobsOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FIXTURE_INDEX_BY_TEXT.NATIONAL_CLOBS")
				.hasMessageContaining("which no DBMS_SQL table carries without a loss");
		assertThatThrownBy(notCarried::longRawsOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("a RAW longer than 16383 bytes");
		assertThatThrownBy(notCarried::longNationalTextsOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("a national text longer than 5461 characters");
		byte[] widest = new byte[16383];
		widest[16382] = (byte) 255;
		Map<String, byte[]> read = notCarried.echoWidestRaws(Map.of("k", widest));
		assertThat(read.get("k")).isEqualTo(widest);
		if (DATABASE_MAJOR_VERSION >= 21) {
			assertThatThrownBy(() -> pkg(Json.class).docsOf()).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("FIXTURE_INDEX_BY_TEXT_JSON.DOCS")
					.hasMessageContaining("which no DBMS_SQL table carries without a loss");
		}
	}

	@Test
	@DisplayName("sent beside a JSON OUT, IN OUT and return value, from 21c on: the block's check of the keys before the"
			+ " call is a branch, after which 21c and 23ai failed a JSON output bind with ORA-00600 (#315)")
	void beside_json_outputs() {
		if (DATABASE_MAJOR_VERSION < 21) {
			return;
		}
		Json json = pkg(Json.class);
		PlsqlOut<String> doc = new PlsqlOut<>();
		json.docOf(keyed("b", BigDecimal.ONE, "A", null), doc);
		assertThat(doc.get().replace(" ", "")).isEqualTo("{\"count\":2,\"first\":\"A\"}");
		PlsqlOut<String> wrapped = PlsqlOut.of("{\"in\":1}");
		json.wrap(keyed("b", BigDecimal.ONE, "A", null), wrapped);
		assertThat(wrapped.get().replace(" ", "")).isEqualTo("{\"count\":2,\"was\":{\"in\":1}}");
		assertThat(json.counted(keyed("b", BigDecimal.ONE, "A", null)).replace(" ", "")).isEqualTo("{\"count\":2}");
		// and the block's refusal, the branch taken, before the routine runs
		assertThatThrownBy(() -> json.docOf(Map.of("01234567890", BigDecimal.ONE), new PlsqlOut<>()))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("INDEX BY VARCHAR2(10)")
				.hasMessageContaining("01234567890");
	}

	/** The database's character set holds every character: AL32UTF8 or UTF8. */
	private static boolean unicode() {
		try (Connection connection = DATA_SOURCE.getConnection(); Statement statement = connection.createStatement();
				ResultSet rs = statement.executeQuery("SELECT value FROM nls_database_parameters"
						+ " WHERE parameter = 'NLS_CHARACTERSET'")) {
			rs.next();
			return rs.getString(1).equals("AL32UTF8") || rs.getString(1).equals("UTF8");
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}
}
