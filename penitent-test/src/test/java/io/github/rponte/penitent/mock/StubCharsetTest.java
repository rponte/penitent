package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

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
 * A stub's text with a character the database's character set cannot hold (#460), returned or matched, is refused
 * with the core's message, where the set is not Unicode: a routine could not return it, nor a call send it. In a
 * Unicode database it is returned whole; in the national character set, everywhere.
 */
class StubCharsetTest {

	@PlsqlPackage("FREIGHT_RECORDS")
	interface Records {
		/** describe(p_uf VARCHAR2, p_id NUMBER) RETURN VARCHAR2. */
		String describe(String pUf, BigDecimal pId);
	}

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		/** tags_of(p_uf VARCHAR2) RETURN FREIGHT_TAGS_T, a TABLE OF VARCHAR2(20). */
		List<String> tagsOf(String pUf);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		/** FREIGHT_NAMES_T: TABLE OF NVARCHAR2(20). */
		BigDecimal takesNames(List<String> pNames);
	}

	private static final String EURO = "€";

	private static final String EMOJI = "😀";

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

	private static boolean unicode() {
		try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT value FROM nls_database_parameters"
						+ " WHERE parameter = 'NLS_CHARACTERSET'")) {
			rs.next();
			return rs.getString(1).equals("AL32UTF8") || rs.getString(1).equals("UTF8");
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("a stub's text the set holds, accented, is returned as it is")
	void held() {
		when(mocks.mock(Records.class).describe("SP", BigDecimal.ONE)).thenReturn("ação");

		assertThat(PlsqlPackages.create(Records.class, dataSource).describe("SP", BigDecimal.ONE))
				.isEqualTo("ação");
	}

	@Test
	@DisplayName("a stub's text the set cannot hold, returned or matched: refused where the set is not Unicode")
	void not_held() {
		Records records = mocks.mock(Records.class);
		Freights freights = mocks.mock(Freights.class);
		if (unicode()) {
			when(records.describe("SP", BigDecimal.ONE)).thenReturn(EURO);
			when(freights.tagsOf("SP")).thenReturn(List.of(EMOJI));
			assertThat(PlsqlPackages.create(Records.class, dataSource).describe("SP", BigDecimal.ONE)).isEqualTo(EURO);
			assertThat(PlsqlPackages.create(Freights.class, dataSource).tagsOf("SP")).containsExactly(EMOJI);
			return;
		}
		assertThatThrownBy(() -> when(records.describe("SP", BigDecimal.ONE)).thenReturn(EURO))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of ").hasMessageContaining("FREIGHT_RECORDS.DESCRIBE is a VARCHAR2")
				.hasMessageContaining("has no '€' (U+20AC)");
		assertThatThrownBy(() -> when(records.describe(EURO, BigDecimal.ONE)).thenReturn("x"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P_UF of ")
				.hasMessageContaining("has no '€'");
		assertThatThrownBy(() -> when(freights.tagsOf("SP")).thenReturn(List.of("a", EMOJI)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("element 2 of ")
				.hasMessageContaining("FREIGHT_TAGS_T").hasMessageContaining("(U+1F600)");
	}

	@Test
	@DisplayName("a stub's NVARCHAR2 element, in the national character set, takes any character, everywhere")
	void national() {
		when(mocks.mock(Args.class).takesNames(List.of(EURO + EMOJI))).thenReturn(BigDecimal.TEN);

		assertThat(PlsqlPackages.create(Args.class, dataSource).takesNames(List.of(EURO + EMOJI)))
				.isEqualTo(BigDecimal.TEN);
	}
}
