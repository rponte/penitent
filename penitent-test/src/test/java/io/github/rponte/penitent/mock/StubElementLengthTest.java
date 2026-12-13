package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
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
 * A stub's collection with an element longer than its type declares, returned or matched, is refused with the core's
 * message (#458): the core refuses such an element before a call, and a routine could not hand one back.
 */
class StubElementLengthTest {

	@PlsqlPackage("FREIGHT_COMPOSITES")
	interface Composites {
		/** ufs_t: a package's TABLE OF VARCHAR2(2). */
		List<String> ufsOf(BigDecimal pId);

		/** FREIGHT_DIGESTS_T: TABLE OF RAW(16). */
		List<byte[]> digestsOf(BigDecimal pId);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		/** FREIGHT_TAGS_T: TABLE OF VARCHAR2(20). */
		BigDecimal takesTags(List<String> pTags);

		/** FREIGHT_NAMES_T: TABLE OF NVARCHAR2(20). */
		BigDecimal takesNames(List<String> pNames);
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
	@DisplayName("a stub's collection within the declared lengths is returned")
	void within() {
		when(mocks.mock(Composites.class).ufsOf(BigDecimal.ONE)).thenReturn(List.of("SP", "RJ"));

		assertThat(PlsqlPackages.create(Composites.class, dataSource).ufsOf(BigDecimal.ONE)).containsExactly("SP", "RJ");
	}

	@Test
	@DisplayName("a stub's element longer than declared, returned or matched, is refused with the core's message")
	void longer() {
		Composites composites = mocks.mock(Composites.class);
		assertThatThrownBy(() -> when(composites.ufsOf(BigDecimal.ONE)).thenReturn(List.of("SP", "RJX")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("element 2 of ").hasMessageContaining("UFS_T is a VARCHAR2(2")
				.hasMessageContaining("and the value has 3");
		assertThatThrownBy(() -> when(composites.digestsOf(BigDecimal.ONE)).thenReturn(List.of(new byte[17])))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FREIGHT_DIGESTS_T is a RAW(16), and the value has 17 bytes, more than it holds");

		Args args = mocks.mock(Args.class);
		assertThatThrownBy(() -> when(args.takesTags(List.of("x".repeat(21)))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FREIGHT_TAGS_T is a VARCHAR2(20").hasMessageContaining("and the value has 21");
		assertThatThrownBy(() -> when(args.takesNames(List.of("x".repeat(21)))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FREIGHT_NAMES_T is an NVARCHAR2(20), and the value has 21 characters");
	}
}
