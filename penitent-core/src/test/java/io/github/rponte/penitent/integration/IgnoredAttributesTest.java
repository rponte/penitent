package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Attributes of an OBJECT, a RECORD or a {@code %ROWTYPE} that a class declares it does not map, with
 * {@link PlsqlIgnoreAttributes} (#178): skipped reading, and their types not checked, so that a wide legacy type with
 * an attribute the application does not use, or Penitent does not map, as a {@code REF}, can be used; writing refused,
 * since it would send {@code NULL} in them, unless the class declares {@code writesNull}.
 *
 * <p>{@code IGN_T} has {@code ID}, {@code NAME} and {@code LINK}, a {@code REF}, which Penitent refuses to map
 * (#125); {@code IGN_TAB} has {@code ID}, {@code NAME} and {@code NOTE}; {@code IGN_PKG.REC} has {@code ID},
 * {@code NAME} and {@code NOTE}. The routines that receive one say whether the attribute they did not get is null.
 */
class IgnoredAttributesTest extends OracleIntegrationTest {

	@PlsqlIgnoreAttributes("LINK")
	record Item(BigDecimal id, String name) {
	}

	@PlsqlIgnoreAttributes(value = "LINK", writesNull = true)
	record WritableItem(BigDecimal id, String name) {
	}

	@PlsqlIgnoreAttributes("NOTE")
	record Row(BigDecimal id, String name) {
	}

	@PlsqlIgnoreAttributes(value = "NOTE", writesNull = true)
	record WritableRow(BigDecimal id, String name) {
	}

	/** {@code LINK} is ignored, and so is {@code COLOR}, which {@code IGN_T} does not have. */
	@PlsqlIgnoreAttributes({ "LINK", "COLOR" })
	record Ahead(BigDecimal id, String name) {
	}

	/** {@code NAME} ignored and mapped at once: a contradiction. */
	@PlsqlIgnoreAttributes({ "LINK", "NAME" })
	record Both(BigDecimal id, String name) {
	}

	/** {@code IGN_HOLDER_T} holds an {@code IGN_T}: writing the holder writes the item too. */
	record Holder(BigDecimal id, Item item) {
	}

	@PlsqlPackage("IGN_PKG")
	interface Pkg {
		Item makeItem();

		@PlsqlRoutine("LINK_IS_NULL")
		String sendItem(Item pItem);

		@PlsqlRoutine("LINK_IS_NULL")
		String sendWritableItem(WritableItem pItem);

		@PlsqlRoutine("ECHO_ITEM")
		void echoItem(PlsqlOut<Item> pItem);

		Row makeRow();

		@PlsqlRoutine("SAVE_ROW")
		String saveRow(WritableRow pRow);

		@PlsqlRoutine("SAVE_ROW")
		String saveReadOnlyRow(Row pRow);

		@PlsqlRoutine("MAKE_REC")
		Row makeRec();

		@PlsqlRoutine("MAKE_ITEM")
		Ahead makeAhead();

		@PlsqlRoutine("MAKE_ITEM")
		Both makeBoth();

		@PlsqlRoutine("HOLDER_ID")
		BigDecimal sendHolder(Holder pHolder);
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := ign_pkg.make_item; end;", resultType = "IGN_T")
		Item read();

		@PlsqlBlock("begin :result := ign_pkg.link_is_null(:item); end;")
		String send(@PlsqlType("IGN_T") Item item);
	}

	/** Only the routine that reads: {@code validate} passes it. */
	@PlsqlPackage("IGN_PKG")
	interface Reader {
		Item makeItem();
	}

	/** The routine that sends an {@code Item} without {@code writesNull}: {@code validate} refuses it. */
	@PlsqlPackage("IGN_PKG")
	interface Sender {
		@PlsqlRoutine("LINK_IS_NULL")
		String sendItem(Item pItem);
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				try {
					s.execute(sql);
				} catch (SQLException e) {
					if (!sql.startsWith("DROP")) {
						throw new IllegalStateException(sql, e);
					}
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE ign_target_t AS OBJECT (n NUMBER)",
				"CREATE TYPE ign_t AS OBJECT (id NUMBER, name VARCHAR2(30), link REF ign_target_t)",
				"CREATE TYPE ign_holder_t AS OBJECT (id NUMBER, item ign_t)",
				"CREATE TABLE ign_tab (id NUMBER, name VARCHAR2(30), note VARCHAR2(30))",
				"INSERT INTO ign_tab VALUES (1, 'one', 'kept')",
				"CREATE PACKAGE ign_pkg AS TYPE rec IS RECORD (id NUMBER, name VARCHAR2(30), note VARCHAR2(30));"
						+ " FUNCTION make_item RETURN ign_t;"
						+ " FUNCTION link_is_null(p_item ign_t) RETURN VARCHAR2;"
						+ " PROCEDURE echo_item(p_item IN OUT ign_t);"
						+ " FUNCTION make_row RETURN ign_tab%ROWTYPE;"
						+ " FUNCTION save_row(p_row ign_tab%ROWTYPE) RETURN VARCHAR2;"
						+ " FUNCTION make_rec RETURN rec;"
						+ " FUNCTION holder_id(p_holder ign_holder_t) RETURN NUMBER; END;",
				"CREATE PACKAGE BODY ign_pkg AS"
						+ " FUNCTION make_item RETURN ign_t IS BEGIN RETURN ign_t(1, 'one', NULL); END;"
						+ " FUNCTION link_is_null(p_item ign_t) RETURN VARCHAR2 IS"
						+ " BEGIN RETURN p_item.name || CASE WHEN p_item.link IS NULL THEN ' without link' END; END;"
						+ " PROCEDURE echo_item(p_item IN OUT ign_t) IS BEGIN NULL; END;"
						+ " FUNCTION make_row RETURN ign_tab%ROWTYPE IS r ign_tab%ROWTYPE;"
						+ " BEGIN SELECT * INTO r FROM ign_tab WHERE id = 1; RETURN r; END;"
						+ " FUNCTION save_row(p_row ign_tab%ROWTYPE) RETURN VARCHAR2 IS n VARCHAR2(30); BEGIN"
						+ " UPDATE ign_tab SET ROW = p_row WHERE id = p_row.id;"
						+ " SELECT NVL(note, 'NULL') INTO n FROM ign_tab WHERE id = p_row.id;"
						+ " UPDATE ign_tab SET note = 'kept' WHERE id = p_row.id; RETURN n; END;"
						+ " FUNCTION make_rec RETURN rec IS r rec;"
						+ " BEGIN r.id := 1; r.name := 'one'; r.note := 'x'; RETURN r; END;"
						+ " FUNCTION holder_id(p_holder ign_holder_t) RETURN NUMBER IS BEGIN RETURN p_holder.id; END;"
						+ " END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE ign_pkg", "DROP TABLE ign_tab", "DROP TYPE ign_holder_t FORCE", "DROP TYPE ign_t FORCE",
				"DROP TYPE ign_target_t FORCE");
	}

	private static Pkg pkg() {
		return PlsqlPackages.create(Pkg.class, DATA_SOURCE);
	}

	private static final BigDecimal ONE = BigDecimal.ONE;

	@Test
	@DisplayName("an OBJECT read, its REF attribute ignored: read without it, and the REF not refused")
	void object_read() {
		assertThat(pkg().makeItem()).isEqualTo(new Item(ONE, "one"));
	}

	@Test
	@DisplayName("an OBJECT written, without writesNull: refused, saying it would send NULL, and how to allow it")
	void object_written_refused() {
		assertThatThrownBy(() -> pkg().sendItem(new Item(ONE, "one"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Item ignores LINK of").hasMessageContaining("IGN_T")
				.hasMessageContaining("NULL").hasMessageContaining("writesNull = true");
	}

	@Test
	@DisplayName("an OBJECT written, with writesNull: sent, NULL in the attribute ignored")
	void object_written_with_writes_null() {
		assertThat(pkg().sendWritableItem(new WritableItem(ONE, "one"))).isEqualTo("one without link");
	}

	@Test
	@DisplayName("an IN OUT, without writesNull: refused, since it is written too")
	void in_out_refused() {
		assertThatThrownBy(() -> pkg().echoItem(PlsqlOut.of(new Item(ONE, "one"))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Item ignores LINK of");
	}

	@Test
	@DisplayName("a nested OBJECT written, without writesNull: refused, the holder writing it")
	void nested_written_refused() {
		assertThatThrownBy(() -> pkg().sendHolder(new Holder(ONE, new Item(ONE, "one"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("Item ignores LINK of");
	}

	@Test
	@DisplayName("a %ROWTYPE read, a column ignored: read without it")
	void rowtype_read() {
		assertThat(pkg().makeRow()).isEqualTo(new Row(ONE, "one"));
	}

	@Test
	@DisplayName("a %ROWTYPE written with writesNull, through UPDATE ... SET ROW: the column ignored is emptied")
	void rowtype_written_empties_the_column() {
		assertThat(pkg().saveRow(new WritableRow(ONE, "one"))).isEqualTo("NULL");
	}

	@Test
	@DisplayName("a %ROWTYPE written without writesNull: refused, the column kept")
	void rowtype_written_refused() {
		assertThatThrownBy(() -> pkg().saveReadOnlyRow(new Row(ONE, "one"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Row ignores NOTE of");
	}

	@Test
	@DisplayName("a package RECORD read, a field ignored: read without it")
	void record_read() {
		assertThat(pkg().makeRec()).isEqualTo(new Row(ONE, "one"));
	}

	@Test
	@DisplayName("a name the type does not have: tolerated, and logged once as a warning")
	void name_the_type_does_not_have() {
		Logger logger = (Logger) LoggerFactory.getLogger("io.github.rponte.penitent.call");
		ListAppender<ILoggingEvent> events = new ListAppender<>();
		events.start();
		logger.addAppender(events);
		try {
			assertThat(pkg().makeAhead()).isEqualTo(new Ahead(ONE, "one"));
			assertThat(pkg().makeAhead()).isEqualTo(new Ahead(ONE, "one"));
			assertThat(PlsqlPackages.create(Pkg.class, DATA_SOURCE).makeAhead()).isEqualTo(new Ahead(ONE, "one"));
		} finally {
			logger.detachAppender(events);
		}
		List<String> warnings = events.list.stream().filter(e -> e.getLevel() == Level.WARN)
				.map(ILoggingEvent::getFormattedMessage).filter(m -> m.contains("COLOR")).toList();
		assertThat(warnings).hasSize(1);
		assertThat(warnings.get(0)).contains("Ahead ignores COLOR, which").contains("IGN_T does not have");
	}

	@Test
	@DisplayName("an attribute ignored and mapped by a property: refused, one of the two is a mistake")
	void ignored_and_mapped() {
		assertThatThrownBy(() -> pkg().makeBoth()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Both ignores NAME").hasMessageContaining("Both.name");
	}

	@Test
	@DisplayName("validate: passes a method that only reads, refuses one that sends without writesNull")
	void validate() {
		PlsqlPackages.validate(PlsqlPackages.create(Reader.class, DATA_SOURCE));
		assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(Sender.class, DATA_SOURCE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("Item ignores LINK of");
	}

	@Test
	@DisplayName("a block: reads an Item, and refuses to send one without writesNull")
	void block() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.read()).isEqualTo(new Item(ONE, "one"));
		assertThatThrownBy(() -> blocks.send(new Item(ONE, "one"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Item ignores LINK of");
	}
}
