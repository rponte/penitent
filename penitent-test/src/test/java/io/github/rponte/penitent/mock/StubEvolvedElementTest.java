package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A collection declared in a package of an OBJECT type evolved by {@code ALTER TYPE}, which the Oracle driver cannot
 * describe (#653): a stub that returns one is refused as it is written, and a call to a mocked routine that takes one
 * is refused before it runs, each naming the collection, as a call is. The real routines fail, so nothing reaches
 * them.
 */
class StubEvolvedElementTest {

	/** FREIGHT_EVOLVED_AGENT_T, evolved with ADDRESS. */
	record Agent(String name, String address) {
	}

	@PlsqlPackage("FREIGHT_EVOLVED")
	interface Agents {
		Map<Integer, Agent> agentsOf(BigDecimal pId);

		BigDecimal takesAgents(Map<Integer, Agent> pAgents);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub that returns one is refused, naming the return value and ORA-01427; on Oracle 11.2, carried"
			+ " through Oracle's lists (#679)")
	void returned() {
		Agents mock = mocks.mock(Agents.class);
		if (TestDatabase.oracle().majorVersion() < 12) {
			// Oracle 11.2's core sends and reads it through Oracle's lists, which take no type (#679)
			when(mock.agentsOf(BigDecimal.ONE)).thenReturn(Map.of(1, new Agent("A", "x")));
			assertThat(PlsqlPackages.create(Agents.class, dataSource).agentsOf(BigDecimal.ONE))
					.isEqualTo(Map.of(1, new Agent("A", "x")));
			return;
		}

		assertThatThrownBy(() -> when(mock.agentsOf(BigDecimal.ONE)).thenReturn(Map.of(1, new Agent("A", "x"))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of")
				.hasMessageContaining("FREIGHT_EVOLVED.AGENTS_OF")
				.hasMessageContaining("ORA-01427")
				.hasMessageContaining("ALTER TYPE");
	}

	@Test
	@DisplayName("a call to a mocked routine that takes one is refused before it runs; on Oracle 11.2, carried through"
			+ " Oracle's lists (#679)")
	void taken() {
		Agents mock = mocks.mock(Agents.class);
		when(mock.takesAgents(any())).thenReturn(BigDecimal.ONE);
		Agents agents = PlsqlPackages.create(Agents.class, dataSource);
		if (TestDatabase.oracle().majorVersion() < 12) {
			// Oracle 11.2's core sends it through Oracle's lists, which take no type (#679)
			assertThat(agents.takesAgents(Map.of(1, new Agent("A", "x")))).isEqualByComparingTo("1");
			return;
		}

		assertThatThrownBy(() -> agents.takesAgents(Map.of())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_AGENTS of")
				.hasMessageContaining("FREIGHT_EVOLVED.AGENTS_T, a collection declared in a package, of ")
				.hasMessageContaining("FREIGHT_EVOLVED_AGENT_T")
				.hasMessageContaining("ORA-01427");
	}
}
