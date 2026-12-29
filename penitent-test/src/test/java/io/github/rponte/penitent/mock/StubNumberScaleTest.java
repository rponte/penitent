package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Period;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.mock.MatchCompositeAttributesTest.Args;
import io.github.rponte.penitent.mock.MatchCompositeAttributesTest.Measure;

/**
 * A stub matched by a composite with a number beyond its attribute's {@code NUMBER(10,2)} is refused with the core's
 * message (#659): the core refuses such a value before a call, so no call could match it.
 */
class StubNumberScaleTest {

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

	private static Measure measure(String amount) {
		return new Measure(1L, new BigDecimal(amount), Duration.ofDays(1), Period.ofMonths(1), 1.5, 0.25f, "ABC", "n",
				"note");
	}

	@Test
	@DisplayName("a stub matched by a number within NUMBER(10,2), trailing zeros included, matches the call")
	void within() {
		when(mocks.mock(Args.class).takesMeasure(measure("5.550"))).thenReturn(BigDecimal.TEN);

		assertThat(PlsqlPackages.create(Args.class, dataSource).takesMeasure(measure("5.55")))
				.isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("a stub matched by a number beyond NUMBER(10,2), its scale or its precision, is refused with the core's"
			+ " message")
	void beyond() {
		Args mock = mocks.mock(Args.class);
		assertThatThrownBy(() -> when(mock.takesMeasure(measure("5.555"))).thenReturn(BigDecimal.TEN))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("AMOUNT of ").hasMessageContaining("is a NUMBER(10,2), and 5.555 needs a scale of 3");
		assertThatThrownBy(() -> when(mock.takesMeasure(measure("123456789"))).thenReturn(BigDecimal.TEN))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a NUMBER(10,2), and 123456789 has 9 digits before the point, more than the 8");
	}
}
