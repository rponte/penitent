package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A collection declared in a package, of an OBJECT type evolved by {@code ALTER TYPE} (#653), which the Oracle
 * driver cannot describe: the database's {@code DBMS_PICKLER}, which it describes a type through, fails with
 * {@code ORA-01427}, finding a row for each of the element's versions. Refused before the call, clearly, wherever the
 * call would build or read one: a parameter, empty too, a nested table, the return value, an {@code OUT}, and a
 * RECORD's field, sent or read; and a package collection of a schema collection, evolved with its element by
 * {@code CASCADE}. The element alone, a schema collection of it and a field the record's Java type ignores still work.
 * A type evolved after the first call is explained when the driver fails to describe it.
 */
class EvolvedElementTest extends OracleIntegrationTest {

	record Agent(String name, String address) {
	}

	record Props(String label, Map<Integer, Agent> members) {
	}

	@PlsqlIgnoreAttributes(value = "MEMBERS", writesNull = true)
	record Label(String label) {
	}

	@PlsqlPackage("FIXTURE_EVOLVED")
	interface Evolved {
		String seenAgent(Agent value);

		String seenSchema(List<Agent> value);

		String seen(Map<Integer, Agent> value);

		@PlsqlRoutine("SEEN")
		String seenList(List<Agent> value);

		String seenTable(List<Agent> value);

		Map<Integer, Agent> agentsOf();

		void agentsOut(PlsqlOut<Map<Integer, Agent>> value);

		String seenProps(Props value);

		Props propsOf(int count);

		@PlsqlRoutine("SEEN_PROPS")
		String seenLabel(Label value);

		@PlsqlRoutine("PROPS_OF")
		Label labelOf(int count);

		String seenLists(Map<Integer, List<Agent>> value);
	}

	@PlsqlPackage("FIXTURE_EVOLVED")
	interface Sender {
		String seen(Map<Integer, Agent> value);
	}

	private final Evolved evolved = pkg(Evolved.class);

	private static final String ELEMENT = "PENITENT_IT_CORE.FIXTURE_EVOLVED_AGENT";

	private static final String AGENTS = "PENITENT_IT_CORE.FIXTURE_EVOLVED.AGENTS";

	private static void refused(ThrowingCallable call, String what, String collection) {
		assertThatThrownBy(call).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(what + ": " + collection)
				.hasMessageContaining(collection + ", a collection declared in a package, of " + ELEMENT)
				.hasMessageContaining("ORA-01427")
				.hasMessageContaining("ALTER TYPE");
	}

	@Test
	@DisplayName("the element alone and a schema collection of it work")
	void element_and_schema_collection() {
		Agent agent = new Agent("A", "here");

		assertThat(evolved.seenAgent(agent)).isEqualTo("A@here");
		assertThat(evolved.seenSchema(List.of(agent))).isEqualTo("1: A@here");
	}

	@Test
	@DisplayName("an INDEX BY and a nested table of it, sent, empty too, refused before the call")
	void sent() {
		assumePackageTypesBound();
		Agent agent = new Agent("A", "here");

		refused(() -> evolved.seen(Map.of(1, agent)), "P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN", AGENTS);
		refused(() -> evolved.seen(Map.of()), "P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN", AGENTS);
		refused(() -> evolved.seenList(List.of(agent)), "P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN", AGENTS);
		refused(() -> evolved.seenTable(List.of(agent)), "P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN_TABLE",
				"PENITENT_IT_CORE.FIXTURE_EVOLVED.AGENT_TABLE");
	}

	@Test
	@DisplayName("on Oracle 11.2, through lists the driver binds, which no description of the type takes: it works")
	void through_lists_on_11g() {
		org.junit.jupiter.api.Assumptions.assumeFalse(packageTypesBound(), "the driver binds the type itself");
		Agent agent = new Agent("A", "here");

		assertThat(evolved.seen(java.util.Map.of(7, agent))).isEqualTo("1: 7=A");
		assertThat(evolved.seenList(List.of(agent, agent))).isEqualTo("2: 1=A 2=A");
		assertThat(evolved.agentsOf()).isEqualTo(java.util.Map.of(1, agent));
	}

	@Test
	@DisplayName("read, as the return value and an OUT, refused before the call")
	void read() {
		assumePackageTypesBound();
		refused(evolved::agentsOf, "the return value of PENITENT_IT_CORE.FIXTURE_EVOLVED.AGENTS_OF", AGENTS);
		refused(() -> evolved.agentsOut(PlsqlOut.of(null)), "P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.AGENTS_OUT",
				AGENTS);
	}

	@Test
	@DisplayName("a RECORD's field, sent and read, empty and NULL too, refused before the call; ignored, it works")
	void field() {
		assumePackageTypesBound();
		String field = "MEMBERS of PENITENT_IT_CORE.FIXTURE_EVOLVED.PROPS";

		refused(() -> evolved.seenProps(new Props("L", Map.of(1, new Agent("A", null)))), field, AGENTS);
		refused(() -> evolved.seenProps(new Props("L", null)), field, AGENTS);
		refused(() -> evolved.propsOf(1), field, AGENTS);
		refused(() -> evolved.propsOf(0), field, AGENTS);
		assertThatThrownBy(() -> evolved.propsOf(0)).hasMessageContaining("@PlsqlIgnoreAttributes");

		assertThat(evolved.seenLabel(new Label("L"))).isEqualTo("L");
		assertThat(evolved.labelOf(1)).isEqualTo(new Label("L"));
	}

	@Test
	@DisplayName("refused by validate(), before any call")
	void validated() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Sender.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN: " + AGENTS
						+ ", a collection declared in a package, of " + ELEMENT);
	}

	@Test
	@DisplayName("of a schema collection that ALTER TYPE ... CASCADE evolved with its element, refused")
	void of_an_evolved_collection() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> evolved.seenLists(Map.of(1, List.of()))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.FIXTURE_EVOLVED.SEEN_LISTS: "
						+ "PENITENT_IT_CORE.FIXTURE_EVOLVED.AGENT_LISTS, a collection declared in a package, of "
						+ "PENITENT_IT_CORE.FIXTURE_EVOLVED_AGENTS")
				.hasMessageContaining("ORA-01427");
	}

	record LateAgent(String name) {
	}

	@PlsqlPackage("FIXTURE_LATE")
	interface Late {
		String seen(Map<Integer, LateAgent> value);
	}

	@Test
	@DisplayName("evolved after the first call, explained when the driver fails to describe it")
	void evolved_after_the_first_call() throws SQLException {
		assumePackageTypesBound();
		String[] drop = { "DROP PACKAGE FIXTURE_LATE", "DROP TYPE FIXTURE_LATE_AGENT FORCE" };
		try (HikariDataSource pool = newPool()) {
			try {
				execute(drop, true);
				execute(new String[] { "CREATE TYPE FIXTURE_LATE_AGENT AS OBJECT (name VARCHAR2(30))",
						"CREATE PACKAGE FIXTURE_LATE AS TYPE agents IS TABLE OF FIXTURE_LATE_AGENT INDEX BY PLS_INTEGER;"
								+ " FUNCTION seen(p_value agents) RETURN VARCHAR2; END;",
						"CREATE PACKAGE BODY FIXTURE_LATE AS FUNCTION seen(p_value agents) RETURN VARCHAR2 IS BEGIN"
								+ " RETURN p_value.COUNT || ':'; END; END;" }, false);
				Late late = PlsqlPackages.create(Late.class, pool);
				assertThat(late.seen(Map.of())).isEqualTo("0:");

				execute(new String[] { "ALTER TYPE FIXTURE_LATE_AGENT ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE",
						"ALTER PACKAGE FIXTURE_LATE COMPILE" }, false);
				// connections the driver has not described the collection on
				pool.getHikariPoolMXBean().softEvictConnections();

				assertThatThrownBy(() -> late.seen(Map.of())).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.FIXTURE_LATE.SEEN: the Oracle driver could not"
								+ " describe a collection it holds")
						.hasMessageContaining("ORA-01427")
						.hasMessageContaining("ALTER TYPE");
			} finally {
				execute(drop, true);
			}
		}
	}

	private static void execute(String[] statements, boolean ignoringFailures) throws SQLException {
		try (Connection connection = DATA_SOURCE.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				try {
					statement.execute(sql);
				} catch (SQLException e) {
					if (!ignoringFailures) {
						throw e;
					}
				}
			}
		}
	}
}
