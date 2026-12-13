package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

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
 * A stub's composite with a text longer than its attribute or field declares, returned or matched, is refused with
 * the core's message (#431): the core refuses such a value before a call, and a routine could not hand one back.
 */
class StubDeclaredLengthTest {

	/** FREIGHT_LABEL_T: an NVARCHAR2(20), an NCHAR(4) and an NCLOB. */
	record Label(Long id, String name, String code, String note) {
	}

	/** FREIGHT_LABELS.LABEL_REC: an NVARCHAR2(20) and an NCHAR(4). */
	record LabelRecord(Long id, String name, String code) {
	}

	@PlsqlPackage("FREIGHT_LABELS")
	interface Labels {
		BigDecimal objectId(Label pLabel);

		Label objectOf(BigDecimal pId);

		LabelRecord recordOf(BigDecimal pId);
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
	@DisplayName("a stub's composite within the declared lengths is returned")
	void within() {
		when(mocks.mock(Labels.class).objectOf(BigDecimal.ONE)).thenReturn(new Label(1L, "x".repeat(20), "abcd", "n"));

		assertThat(PlsqlPackages.create(Labels.class, dataSource).objectOf(BigDecimal.ONE).code()).isEqualTo("abcd");
	}

	@Test
	@DisplayName("a stub's composite longer than declared, returned or matched, is refused with the core's message")
	void longer() {
		Labels mock = mocks.mock(Labels.class);
		assertThatThrownBy(() -> when(mock.objectOf(BigDecimal.ONE)).thenReturn(new Label(1L, "a", "abcde", "n")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CODE of ").hasMessageContaining("FREIGHT_LABEL_T is an NCHAR(4), and the value has 5"
						+ " characters, more than it holds");
		assertThatThrownBy(() -> when(mock.recordOf(BigDecimal.ONE)).thenReturn(new LabelRecord(1L, "x".repeat(21), "a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is an NVARCHAR2(20), and the value has 21 characters, more than it holds");
		assertThatThrownBy(() -> when(mock.objectId(new Label(1L, "a", "abcde", "n"))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is an NCHAR(4), and the value has 5 characters");
	}
}
