package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A stub's collection, {@code null} and empty, as a call reads it (#213): {@code null} is {@code NULL}, read back as
 * {@code null}, and an empty list an empty collection, read back as an empty list; {@code Optional.empty()} is
 * {@code NULL}. PL/SQL calling the stub sees the same. The real routines fail.
 */
class StubNullCollectionTest {

	@PlsqlPackage("SNC_PKG")
	interface Tags {
		@PlsqlRoutine("TAGS_OF") List<String> tagsOf(BigDecimal pId);

		@PlsqlRoutine("TAGS_OF") Optional<List<String>> optionalTagsOf(BigDecimal pId);

		@PlsqlRoutine("TAGS_OUT") void tagsOut(BigDecimal pId, PlsqlOut<List<String>> pTags);
	}

	interface FromPlsql {
		@io.github.rponte.penitent.PlsqlBlock("DECLARE t snc_list_t := snc_pkg.tags_of(:id); BEGIN"
				+ " :result := CASE WHEN t IS NULL THEN 'NULL' ELSE 'COUNT=' || t.COUNT END; END;")
		String seen(BigDecimal id);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Tags tags;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(), "CREATE OR REPLACE TYPE snc_list_t AS TABLE OF VARCHAR2(30)",
				"CREATE OR REPLACE PACKAGE snc_pkg AS FUNCTION tags_of(p_id NUMBER) RETURN snc_list_t;"
						+ " PROCEDURE tags_out(p_id NUMBER, p_tags OUT snc_list_t); END;",
				"CREATE OR REPLACE PACKAGE BODY snc_pkg AS"
						+ " FUNCTION tags_of(p_id NUMBER) RETURN snc_list_t IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE tags_out(p_id NUMBER, p_tags OUT snc_list_t) IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		tags = PlsqlPackages.create(Tags.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns null and an empty list: read back as null and as an empty list, and so seen by PL/SQL")
	void return_value() {
		Tags mock = mocks.mock(Tags.class);
		when(mock.tagsOf(BigDecimal.ONE)).thenReturn(null);
		when(mock.tagsOf(BigDecimal.TEN)).thenReturn(List.of());

		assertThat(tags.tagsOf(BigDecimal.ONE)).isNull();
		assertThat(tags.tagsOf(BigDecimal.TEN)).isEmpty();
		FromPlsql fromPlsql = PlsqlPackages.create(FromPlsql.class, dataSource);
		assertThat(fromPlsql.seen(BigDecimal.ONE)).isEqualTo("NULL");
		assertThat(fromPlsql.seen(BigDecimal.TEN)).isEqualTo("COUNT=0");
	}

	@Test
	@DisplayName("a stub returns Optional.empty() and an Optional of an empty list")
	void optional() {
		Tags mock = mocks.mock(Tags.class);
		when(mock.optionalTagsOf(BigDecimal.ONE)).thenReturn(Optional.empty());
		when(mock.optionalTagsOf(BigDecimal.TEN)).thenReturn(Optional.of(List.of()));

		assertThat(tags.optionalTagsOf(BigDecimal.ONE)).isEmpty();
		assertThat(tags.optionalTagsOf(BigDecimal.TEN)).contains(List.of());
	}

	@Test
	@DisplayName("a stub sets an OUT collection to null and to an empty list")
	void out_parameter() {
		Tags mock = mocks.mock(Tags.class);
		doNothing().when(mock).tagsOut(eq(BigDecimal.ONE), out(null));
		doNothing().when(mock).tagsOut(eq(BigDecimal.TEN), out(List.of()));

		PlsqlOut<List<String>> list = new PlsqlOut<>();
		tags.tagsOut(BigDecimal.ONE, list);
		assertThat(list.get()).isNull();
		tags.tagsOut(BigDecimal.TEN, list);
		assertThat(list.get()).isEmpty();
	}
}
