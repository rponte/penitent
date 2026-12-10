package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A stub of routines whose types are another schema's, named through synonyms, public and private, as PL/SQL code
 * usually names them (#287): it returns them and sets them as an {@code OUT}, and PL/SQL calling the stub reads
 * what it returns. A RECORD is matched with {@code any()}, as the mocks match one so far (#259).
 */
class StubTypesThroughSynonymsTest {

	record Entry(Long id, String name) {
	}

	record Address(String street, Long num) {
	}

	@PlsqlPackage("STS_PKG")
	interface Synonyms {
		Entry publicEntry(Entry pIn);

		Entry privateEntry(Entry pIn);

		void addressOut(Long pId, PlsqlOut<Address> pAddress);
	}

	/** PL/SQL calling the stubbed function, reading a field of the record it returns. */
	interface FromPlsql {
		@PlsqlBlock("DECLARE l pub_sts_types.entry_t; BEGIN l.id := :id; l := sts_pkg.public_entry(l);"
				+ " :result := l.name; END;")
		String nameFromPlsql(Long id);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Synonyms synonyms;

	@BeforeAll
	static void startDatabase() {
		DataSource pool = TestDatabase.pool();
		String registry = TestDatabase.REGISTRY;
		TestDatabase.oracle().executeAsAdmin(
				"CREATE OR REPLACE PACKAGE " + registry + ".STS_TYPES AS"
						+ " TYPE entry_t IS RECORD (id NUMBER, name VARCHAR2(30)); END;",
				"CREATE OR REPLACE TYPE " + registry + ".STS_ADDRESS_T AS OBJECT (street VARCHAR2(30), num NUMBER)",
				"GRANT EXECUTE ON " + registry + ".STS_TYPES TO " + OracleUnderTest.USER,
				"GRANT EXECUTE ON " + registry + ".STS_ADDRESS_T TO " + OracleUnderTest.USER,
				"CREATE OR REPLACE PUBLIC SYNONYM PUB_STS_TYPES FOR " + registry + ".STS_TYPES");
		TestDatabase.execute(pool,
				"CREATE OR REPLACE SYNONYM priv_sts_types FOR " + registry + ".STS_TYPES",
				"CREATE OR REPLACE SYNONYM priv_sts_address FOR " + registry + ".STS_ADDRESS_T",
				"CREATE OR REPLACE PACKAGE sts_pkg AS"
						+ " FUNCTION public_entry(p_in pub_sts_types.entry_t) RETURN pub_sts_types.entry_t;"
						+ " FUNCTION private_entry(p_in priv_sts_types.entry_t) RETURN priv_sts_types.entry_t;"
						+ " PROCEDURE address_out(p_id NUMBER, p_address OUT priv_sts_address); END;",
				"CREATE OR REPLACE PACKAGE BODY sts_pkg AS"
						+ " FUNCTION public_entry(p_in pub_sts_types.entry_t) RETURN pub_sts_types.entry_t IS"
						+ " BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION private_entry(p_in priv_sts_types.entry_t) RETURN priv_sts_types.entry_t IS"
						+ " BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE address_out(p_id NUMBER, p_address OUT priv_sts_address) IS"
						+ " BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(pool);
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		synonyms = PlsqlPackages.create(Synonyms.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/**
	 * The registry's objects and the public synonym dropped, which other tests do not expect: {@code PlsqlMocksTest}
	 * counts the registry's packages (#405).
	 */
	@AfterAll
	static void dropTypes() {
		String registry = TestDatabase.REGISTRY;
		TestDatabase.oracle().executeAsAdmin("DROP PUBLIC SYNONYM PUB_STS_TYPES",
				"DROP PACKAGE " + registry + ".STS_TYPES", "DROP TYPE " + registry + ".STS_ADDRESS_T FORCE");
	}

	@Test
	@DisplayName("a RECORD through a public and a private synonym: returned and verified")
	void records() {
		Synonyms mock = mocks.mock(Synonyms.class);
		when(mock.publicEntry(any())).thenReturn(new Entry(1L, "public"));
		when(mock.privateEntry(any())).thenReturn(new Entry(2L, "private"));

		assertThat(synonyms.publicEntry(new Entry(1L, null))).isEqualTo(new Entry(1L, "public"));
		assertThat(synonyms.privateEntry(new Entry(2L, null))).isEqualTo(new Entry(2L, "private"));
		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).nameFromPlsql(1L)).isEqualTo("public");
		verify(mock).privateEntry(any());
	}

	@Test
	@DisplayName("an OBJECT through a private synonym, set as an OUT")
	void object_out() {
		Synonyms mock = mocks.mock(Synonyms.class);
		doNothing().when(mock).addressOut(eq(7L), out(new Address("Street A", 1L)));

		PlsqlOut<Address> address = new PlsqlOut<>();
		synonyms.addressOut(7L, address);
		assertThat(address.get()).isEqualTo(new Address("Street A", 1L));
	}
}
